//! The Windows Runtime's GATT server. `BluetoothLEAdvertisementPublisher` refuses service UUIDs, but
//! Windows itself advertises the UUID of a discoverable GATT service.

use std::sync::Arc;

use tokio::{select, sync::Notify, sync::watch, time::sleep};
use windows::{
    Devices::{
        Bluetooth::{
            BluetoothAdapter, BluetoothError,
            GenericAttributeProfile::{
                GattCharacteristicProperties, GattLocalCharacteristic,
                GattLocalCharacteristicParameters, GattLocalService, GattServiceProvider,
                GattServiceProviderAdvertisementStatus as AdvertisementStatus,
                GattServiceProviderAdvertisingParameters,
            },
        },
        Radios::{Radio, RadioKind, RadioState},
    },
    Foundation::TypedEventHandler,
    Storage::Streams::{DataWriter, IBuffer},
    Win32::{
        Foundation::E_ACCESSDENIED,
        System::SystemInformation::{ComputerNamePhysicalDnsHostname, GetComputerNameExW},
    },
    core::{Error, GUID, PWSTR, Result},
};

use super::{HEARTBEAT_INTERVAL, HEARTBEAT_UUID, NAME_UUID, service_uuid};
use crate::status::{Reason, Status};

pub async fn broadcast(
    enabled: &mut watch::Receiver<bool>,
    report: &impl Fn(Status),
) -> Option<Status> {
    try_broadcast(enabled, report)
        .await
        .unwrap_or_else(|error| {
            eprintln!("Bluetooth: {error}");
            Some(match error.code() {
                E_ACCESSDENIED => Status::NotAllowed,
                _ => Status::CantBroadcast(Reason::Refused),
            })
        })
}

async fn try_broadcast(
    enabled: &mut watch::Receiver<bool>,
    report: &impl Fn(Status),
) -> Result<Option<Status>> {
    let radios = Radio::GetRadiosAsync()?.await?;
    let bluetooth = |radio: &Radio| radio.Kind() == Ok(RadioKind::Bluetooth);
    let Some(radio) = radios.into_iter().find(bluetooth) else {
        return Ok(Some(Status::CantBroadcast(Reason::NoAdapter)));
    };
    if radio.State()? != RadioState::On {
        return Ok(Some(Status::BluetoothOff));
    }
    let adapter = BluetoothAdapter::GetDefaultAsync()?.await?;
    if !adapter.IsPeripheralRoleSupported()? {
        return Ok(Some(Status::CantBroadcast(Reason::NoPeripheralRole)));
    }
    if !*enabled.borrow_and_update() {
        return Ok(Some(Status::Paused));
    }

    let uuid = GUID::from_u128(service_uuid(adapter.BluetoothAddress()?));
    let created = GattServiceProvider::CreateAsync(uuid)?.await?;
    if let Some(status) = refusal(created.Error()?) {
        return Ok(Some(status));
    }
    let provider = Provider(created.ServiceProvider()?);
    let service = provider.0.Service()?;

    let parameters = GattLocalCharacteristicParameters::new()?;
    parameters.SetCharacteristicProperties(GattCharacteristicProperties::Read)?;
    parameters.SetStaticValue(&buffer(computer_name()?.as_bytes())?)?;
    add_characteristic(&service, NAME_UUID, &parameters).await?;

    let parameters = GattLocalCharacteristicParameters::new()?;
    parameters.SetCharacteristicProperties(GattCharacteristicProperties::Notify)?;
    let heartbeat = add_characteristic(&service, HEARTBEAT_UUID, &parameters).await?;

    let changed = Arc::new(Notify::new());
    let on_change = changed.clone();
    provider
        .0
        .AdvertisementStatusChanged(&TypedEventHandler::new(move |_, _| {
            on_change.notify_one();
            Ok(())
        }))?;

    let parameters = GattServiceProviderAdvertisingParameters::new()?;
    parameters.SetIsDiscoverable(true)?;
    parameters.SetIsConnectable(true)?;
    provider.0.StartAdvertisingWithParameters(&parameters)?;

    let mut count = 0u8;
    loop {
        if radio.State()? != RadioState::On {
            return Ok(None);
        }
        match provider.0.AdvertisementStatus()? {
            AdvertisementStatus::Created => {}
            AdvertisementStatus::Started => report(Status::Broadcasting),
            // Stopped, aborted, or on the air without the UUID, which is all that phones look for.
            status => {
                eprintln!("Bluetooth: advertisement status {}", status.0);
                return Ok(Some(Status::CantBroadcast(Reason::Refused)));
            }
        }
        select! {
            _ = enabled.changed() => return Ok(None),
            _ = changed.notified() => {}
            _ = sleep(HEARTBEAT_INTERVAL) => {
                if heartbeat.SubscribedClients()?.Size()? > 0 {
                    count = count.wrapping_add(1);
                    // A phone that just left isn't a reason to stop broadcasting.
                    let _ = heartbeat.NotifyValueAsync(&buffer(&[count])?);
                }
            }
        }
    }
}

/// Stops advertising when dropped.
struct Provider(GattServiceProvider);

impl Drop for Provider {
    fn drop(&mut self) {
        let _ = self.0.StopAdvertising();
    }
}

fn refusal(error: BluetoothError) -> Option<Status> {
    match error {
        BluetoothError::Success => None,
        BluetoothError::RadioNotAvailable => Some(Status::BluetoothOff),
        BluetoothError::NotSupported => Some(Status::CantBroadcast(Reason::NoPeripheralRole)),
        BluetoothError::DisabledByPolicy
        | BluetoothError::DisabledByUser
        | BluetoothError::ConsentRequired => Some(Status::NotAllowed),
        _ => Some(Status::CantBroadcast(Reason::Refused)),
    }
}

async fn add_characteristic(
    service: &GattLocalService,
    uuid: u128,
    parameters: &GattLocalCharacteristicParameters,
) -> Result<GattLocalCharacteristic> {
    service
        .CreateCharacteristicAsync(GUID::from_u128(uuid), parameters)?
        .await?
        .Characteristic()
}

fn buffer(bytes: &[u8]) -> Result<IBuffer> {
    let writer = DataWriter::new()?;
    writer.WriteBytes(bytes)?;
    writer.DetachBuffer()
}

fn computer_name() -> Result<String> {
    // Windows allows 63 characters.
    let mut name = [0u16; 64];
    let mut length = name.len() as u32;
    unsafe {
        GetComputerNameExW(
            ComputerNamePhysicalDnsHostname,
            Some(PWSTR(name.as_mut_ptr())),
            &mut length,
        )?;
    }
    String::from_utf16(&name[..length as usize]).map_err(Error::from)
}
