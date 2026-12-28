//! What the beacon is doing, and how the app says it.

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Status {
    Starting,
    Broadcasting,
    Paused,
    BluetoothOff,
    NotAllowed,
    CantBroadcast(Reason),
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Reason {
    NoAdapter,
    /// Linux has an adapter, but bluetoothd isn't running.
    #[cfg_attr(windows, expect(dead_code))]
    NoService,
    /// The adapter or its driver can't be a Bluetooth LE peripheral.
    NoPeripheralRole,
    /// The system returned an error; the log has it.
    Refused,
}

pub struct Description {
    /// A stable name the frontend can style by.
    pub id: &'static str,
    /// The window's headline.
    pub title: &'static str,
    /// What the window says when it is not on or off.
    pub detail: &'static str,
    /// The first line of the tray menu.
    pub menu: &'static str,
}

impl Status {
    pub fn describe(self) -> Description {
        let (id, title, detail, menu) = match self {
            Status::Starting => (
                "starting",
                "Waiting",
                "Bluetooth is starting up.",
                "Deskmate is waiting",
            ),
            Status::Broadcasting => (
                "broadcasting",
                "On",
                "Your phone locks its apps near this computer. You can close this window.",
                "Deskmate is on",
            ),
            Status::Paused => (
                "paused",
                "Off",
                "Your phone stays open near this computer.",
                "Deskmate is off",
            ),
            Status::BluetoothOff => (
                "bluetooth-off",
                "Waiting",
                "Bluetooth is off on this computer. Turn it on to lock your phone.",
                "Deskmate is waiting",
            ),
            Status::NotAllowed => (
                "not-allowed",
                "Waiting",
                if cfg!(windows) {
                    "Windows blocks Deskmate from using Bluetooth. Allow Bluetooth for Deskmate in Settings, Privacy & security."
                } else {
                    "Your account isn’t allowed to use Bluetooth. Add it to the “bluetooth” group and log in again."
                },
                "Deskmate is waiting",
            ),
            Status::CantBroadcast(reason) => (
                "cant-broadcast",
                "Waiting",
                match reason {
                    Reason::NoAdapter => {
                        "Deskmate found no Bluetooth adapter. Plug one in to lock your phone."
                    }
                    Reason::NoService => {
                        "The Bluetooth service isn’t running. Start it with “systemctl start bluetooth”."
                    }
                    Reason::NoPeripheralRole => {
                        "This computer’s Bluetooth adapter doesn’t support broadcasting. Update the driver or plug in another."
                    }
                    Reason::Refused => {
                        "Bluetooth refused the broadcast. If this stays, turn Bluetooth off and on."
                    }
                },
                "Deskmate is waiting",
            ),
        };
        Description {
            id,
            title,
            detail,
            menu,
        }
    }
}
