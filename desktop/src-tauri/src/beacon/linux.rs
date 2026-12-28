//! BlueZ over D-Bus. BlueZ calls back into the objects served here, and forgets all of them when
//! the connection closes, so every broadcast has its own connection.

use std::{collections::HashMap, path::Path, sync::Arc};

use futures_util::{StreamExt, stream::select_all};
use tokio::{
    select,
    sync::{Notify, watch},
    time::sleep,
};
use uuid::Uuid;
use zbus::{
    Connection, MatchRule, Message, MessageStream, connection,
    fdo::{self, DBusProxy, ManagedObjects, ObjectManager, ObjectManagerProxy},
    interface,
    zvariant::{ObjectPath, OwnedObjectPath, OwnedValue, Value},
};

use super::{HEARTBEAT_INTERVAL, HEARTBEAT_UUID, NAME_UUID, service_uuid};
use crate::status::{Reason, Status};

const BLUEZ: &str = "org.bluez";
const ADAPTER: &str = "org.bluez.Adapter1";
const ADVERTISING_MANAGER: &str = "org.bluez.LEAdvertisingManager1";
const GATT_MANAGER: &str = "org.bluez.GattManager1";

const ADVERTISEMENT_PATH: &str = "/in/mihirj/deskmate/advertisement";
const APPLICATION_PATH: &str = "/in/mihirj/deskmate/gatt";
const SERVICE_PATH: &str = "/in/mihirj/deskmate/gatt/service";
const HEARTBEAT_PATH: &str = "/in/mihirj/deskmate/gatt/service/heartbeat";
const NAME_PATH: &str = "/in/mihirj/deskmate/gatt/service/name";

pub async fn broadcast(
    enabled: &mut watch::Receiver<bool>,
    report: &impl Fn(Status),
) -> Option<Status> {
    let bus = match connect().await {
        Ok(bus) => bus,
        Err(error) => return Some(failure(error)),
    };
    let result = broadcast_on(&bus, enabled, report).await;
    let _ = bus.close().await;
    result.unwrap_or_else(|error| Some(failure(error)))
}

/// Serves the first object before connecting. Otherwise zbus starts listening for calls some time
/// after the first `object_server()`, and can miss BlueZ's.
async fn connect() -> zbus::Result<Connection> {
    connection::Builder::system()?
        .serve_at(APPLICATION_PATH, ObjectManager)?
        .build()
        .await
}

async fn broadcast_on(
    bus: &Connection,
    enabled: &mut watch::Receiver<bool>,
    report: &impl Fn(Status),
) -> zbus::Result<Option<Status>> {
    // Listen before looking, so no change falls in between.
    let mut changes = adapter_changes(bus).await?;

    if !DBusProxy::new(bus)
        .await?
        .name_has_owner(BLUEZ.try_into()?)
        .await?
    {
        return Ok(Some(Status::CantBroadcast(without_bluez())));
    }
    let objects = ObjectManagerProxy::new(bus, BLUEZ, "/").await?;
    let adapter = match pick_adapter(objects.get_managed_objects().await?) {
        Ok(adapter) => adapter,
        Err(status) => return Ok(Some(status)),
    };
    if !*enabled.borrow_and_update() {
        return Ok(Some(Status::Paused));
    }

    let released = Arc::new(Notify::new());
    register(bus, &adapter, released.clone()).await?;
    report(Status::Broadcasting);

    let heartbeat = bus
        .object_server()
        .interface::<_, Heartbeat>(HEARTBEAT_PATH)
        .await?;
    loop {
        select! {
            _ = changes.next() => return Ok(None),
            _ = released.notified() => return Ok(None),
            _ = enabled.changed() => return Ok(None),
            _ = sleep(HEARTBEAT_INTERVAL) => {
                let mut state = heartbeat.get_mut().await;
                if state.subscribed {
                    state.count = state.count.wrapping_add(1);
                    state.value_changed(heartbeat.signal_emitter()).await?;
                }
            }
        }
    }
}

fn failure(error: zbus::Error) -> Status {
    eprintln!("Bluetooth: {error}");
    // The policy of the system bus decides who may talk to BlueZ.
    let denied = match &error {
        zbus::Error::MethodError(name, ..) => *name == "org.freedesktop.DBus.Error.AccessDenied",
        zbus::Error::FDO(error) => matches!(**error, fdo::Error::AccessDenied(_)),
        _ => false,
    };
    if denied {
        Status::NotAllowed
    } else {
        Status::CantBroadcast(Reason::Refused)
    }
}

/// systemd doesn't start bluetoothd on a computer without an adapter.
fn without_bluez() -> Reason {
    let has_adapter = Path::new("/sys/class/bluetooth")
        .read_dir()
        .is_ok_and(|mut adapters| adapters.next().is_some());
    if has_adapter {
        Reason::NoService
    } else {
        Reason::NoAdapter
    }
}

#[derive(Debug, PartialEq)]
struct Adapter {
    path: OwnedObjectPath,
    address: u64,
    /// The name phones see in their Bluetooth settings. BlueZ uses the computer's name by default.
    name: String,
}

/// Picks the first adapter that can broadcast, or says why none can.
fn pick_adapter(objects: ManagedObjects) -> Result<Adapter, Status> {
    let mut adapters: Vec<_> = objects
        .into_iter()
        .filter(|(_, interfaces)| interfaces.contains_key(ADAPTER))
        .collect();
    if adapters.is_empty() {
        return Err(Status::CantBroadcast(Reason::NoAdapter));
    }
    adapters.retain(|(_, interfaces)| {
        interfaces.contains_key(ADVERTISING_MANAGER) && interfaces.contains_key(GATT_MANAGER)
    });
    if adapters.is_empty() {
        return Err(Status::CantBroadcast(Reason::NoPeripheralRole));
    }
    adapters.sort_by(|(a, _), (b, _)| a.cmp(b));
    adapters
        .into_iter()
        .find_map(|(path, interfaces)| {
            let properties = &interfaces[ADAPTER];
            let powered = bool::try_from(properties.get("Powered")?).ok()?;
            let address = <&str>::try_from(properties.get("Address")?).ok()?;
            let name = <&str>::try_from(properties.get("Alias")?).ok()?.to_owned();
            let address = u64::from_str_radix(&address.replace(':', ""), 16).ok()?;
            powered.then_some(Adapter {
                path,
                address,
                name,
            })
        })
        .ok_or(Status::BluetoothOff)
}

/// A stream of everything that can end a broadcast: bluetoothd stopping or starting, and adapters
/// coming, going, turning on or off, or being renamed.
async fn adapter_changes(
    bus: &Connection,
) -> zbus::Result<impl futures_util::Stream<Item = ()> + Unpin> {
    let signal = || MatchRule::builder().msg_type(zbus::message::Type::Signal);
    let rules = [
        signal()
            .sender("org.freedesktop.DBus")?
            .member("NameOwnerChanged")?
            .arg(0, BLUEZ)?
            .build(),
        signal()
            .sender(BLUEZ)?
            .interface("org.freedesktop.DBus.ObjectManager")?
            .build(),
        signal()
            .sender(BLUEZ)?
            .interface("org.freedesktop.DBus.Properties")?
            .arg(0, ADAPTER)?
            .build(),
    ];
    let mut streams = Vec::new();
    for rule in rules {
        streams.push(MessageStream::for_match_rule(rule, bus, None).await?);
    }
    Ok(select_all(streams).filter_map(|message| {
        std::future::ready(message.ok().filter(concerns_adapter).map(|_| ()))
    }))
}

/// BlueZ sends the same signals for nearby devices, and for adapter properties that don't matter.
fn concerns_adapter(message: &Message) -> bool {
    let body = message.body();
    match message.header().member().map(|member| member.as_str()) {
        Some("InterfacesAdded") => body
            .deserialize::<(ObjectPath, HashMap<&str, HashMap<&str, Value>>)>()
            .is_ok_and(|(_, interfaces)| interfaces.contains_key(ADAPTER)),
        Some("InterfacesRemoved") => body
            .deserialize::<(ObjectPath, Vec<&str>)>()
            .is_ok_and(|(_, interfaces)| interfaces.contains(&ADAPTER)),
        Some("PropertiesChanged") => body
            .deserialize::<(&str, HashMap<&str, Value>, Vec<&str>)>()
            .is_ok_and(|(_, changed, _)| {
                ["Powered", "Address", "Alias"]
                    .iter()
                    .any(|name| changed.contains_key(name))
            }),
        _ => true,
    }
}

async fn register(bus: &Connection, adapter: &Adapter, released: Arc<Notify>) -> zbus::Result<()> {
    let uuid = Uuid::from_u128(service_uuid(adapter.address)).to_string();
    let name = adapter.name.clone().into_bytes();

    let server = bus.object_server();
    server
        .at(SERVICE_PATH, Service { uuid: uuid.clone() })
        .await?;
    server.at(HEARTBEAT_PATH, Heartbeat::default()).await?;
    server.at(NAME_PATH, Name(name)).await?;
    server
        .at(ADVERTISEMENT_PATH, Advertisement { uuid, released })
        .await?;

    for (interface, method, path) in [
        (GATT_MANAGER, "RegisterApplication", APPLICATION_PATH),
        (
            ADVERTISING_MANAGER,
            "RegisterAdvertisement",
            ADVERTISEMENT_PATH,
        ),
    ] {
        let options = HashMap::<&str, Value>::new();
        let arguments = (ObjectPath::try_from(path)?, options);
        bus.call_method(
            Some(BLUEZ),
            &adapter.path,
            Some(interface),
            method,
            &arguments,
        )
        .await?;
    }
    Ok(())
}

struct Advertisement {
    uuid: String,
    released: Arc<Notify>,
}

#[interface(name = "org.bluez.LEAdvertisement1")]
impl Advertisement {
    /// Connectable.
    #[zbus(property)]
    fn type_(&self) -> &str {
        "peripheral"
    }

    #[zbus(property, name = "ServiceUUIDs")]
    fn service_uuids(&self) -> Vec<&str> {
        vec![&self.uuid]
    }

    /// Phones may ignore an advertisement without this flag.
    #[zbus(property)]
    fn discoverable(&self) -> bool {
        true
    }

    /// In milliseconds. The default, 1.28 seconds, gives the phone too few readings.
    #[zbus(property)]
    fn min_interval(&self) -> u32 {
        100
    }

    #[zbus(property)]
    fn max_interval(&self) -> u32 {
        150
    }

    /// BlueZ dropped the advertisement.
    fn release(&self) {
        self.released.notify_one();
    }
}

struct Service {
    uuid: String,
}

#[interface(name = "org.bluez.GattService1")]
impl Service {
    #[zbus(property, name = "UUID")]
    fn uuid(&self) -> &str {
        &self.uuid
    }

    #[zbus(property)]
    fn primary(&self) -> bool {
        true
    }
}

#[derive(Default)]
struct Heartbeat {
    count: u8,
    subscribed: bool,
}

#[interface(name = "org.bluez.GattCharacteristic1")]
impl Heartbeat {
    #[zbus(property, name = "UUID")]
    fn uuid(&self) -> String {
        Uuid::from_u128(HEARTBEAT_UUID).to_string()
    }

    #[zbus(property)]
    fn service(&self) -> ObjectPath<'_> {
        ObjectPath::from_static_str_unchecked(SERVICE_PATH)
    }

    #[zbus(property)]
    fn flags(&self) -> Vec<&str> {
        vec!["notify"]
    }

    /// BlueZ sends a notification whenever this changes.
    #[zbus(property)]
    fn value(&self) -> Vec<u8> {
        vec![self.count]
    }

    /// Called for the first phone that subscribes.
    fn start_notify(&mut self) {
        self.subscribed = true;
    }

    /// Called after the last phone unsubscribes or disconnects.
    fn stop_notify(&mut self) {
        self.subscribed = false;
    }
}

struct Name(Vec<u8>);

#[interface(name = "org.bluez.GattCharacteristic1")]
impl Name {
    #[zbus(property, name = "UUID")]
    fn uuid(&self) -> String {
        Uuid::from_u128(NAME_UUID).to_string()
    }

    #[zbus(property)]
    fn service(&self) -> ObjectPath<'_> {
        ObjectPath::from_static_str_unchecked(SERVICE_PATH)
    }

    #[zbus(property)]
    fn flags(&self) -> Vec<&str> {
        vec!["read"]
    }

    /// A phone reads a long name in pieces.
    fn read_value(&self, options: HashMap<String, OwnedValue>) -> Vec<u8> {
        let offset = options
            .get("offset")
            .and_then(|offset| u16::try_from(offset).ok())
            .unwrap_or(0);
        self.0.get(offset.into()..).unwrap_or_default().to_vec()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const PERIPHERAL: &[&str] = &[ADAPTER, ADVERTISING_MANAGER, GATT_MANAGER];

    fn objects(adapters: &[(&str, bool, &[&str])]) -> ManagedObjects {
        let properties = |powered: bool| {
            HashMap::from([
                ("Powered".to_owned(), OwnedValue::from(powered)),
                ("Address".to_owned(), string("5C:9B:A6:00:11:22")),
                ("Alias".to_owned(), string("thinkpad")),
            ])
        };
        let interfaces = |names: &[&str], powered| {
            names
                .iter()
                .map(|&name| (name.try_into().unwrap(), properties(powered)))
                .collect()
        };
        adapters
            .iter()
            .map(|&(path, powered, names)| (path.try_into().unwrap(), interfaces(names, powered)))
            .collect()
    }

    fn string(value: &str) -> OwnedValue {
        Value::from(value).try_into().unwrap()
    }

    #[test]
    fn picks_the_first_adapter_that_is_on() {
        let adapter = pick_adapter(objects(&[
            ("/org/bluez/hci2", true, PERIPHERAL),
            ("/org/bluez/hci1", true, PERIPHERAL),
            ("/org/bluez/hci0", false, PERIPHERAL),
        ]))
        .unwrap();
        assert_eq!(adapter.path.as_str(), "/org/bluez/hci1");
        assert_eq!(adapter.address, 0x5C9B_A600_1122);
    }

    #[test]
    fn says_why_no_adapter_can_broadcast() {
        let failure = |adapters| pick_adapter(objects(adapters)).unwrap_err();
        assert_eq!(failure(&[]), Status::CantBroadcast(Reason::NoAdapter));
        assert_eq!(
            failure(&[("/org/bluez/hci0", true, &[ADAPTER])]),
            Status::CantBroadcast(Reason::NoPeripheralRole)
        );
        // Turning on hci0 is what helps here, not replacing hci1.
        assert_eq!(
            failure(&[
                ("/org/bluez/hci0", false, PERIPHERAL),
                ("/org/bluez/hci1", true, &[ADAPTER]),
            ]),
            Status::BluetoothOff
        );
    }

    #[test]
    fn a_long_name_is_read_in_pieces() {
        let read = |offset: u16| {
            Name(b"thinkpad".to_vec()).read_value(HashMap::from([(
                "offset".to_owned(),
                OwnedValue::from(offset),
            )]))
        };
        assert_eq!(read(0), b"thinkpad");
        assert_eq!(read(5), b"pad");
        assert_eq!(read(9), b"");
    }
}
