//! Broadcasts this computer's Bluetooth address over Bluetooth LE, so a phone can recognize the
//! computer and read how strong its signal is. `docs/protocol.md` is the contract with the phone.

#[cfg_attr(target_os = "linux", path = "linux.rs")]
#[cfg_attr(windows, path = "windows.rs")]
mod platform;

use std::time::Duration;

use tokio::{select, sync::watch, time::sleep};

use crate::status::Status;

/// How often subscribed phones are notified.
const HEARTBEAT_INTERVAL: Duration = Duration::from_secs(2);
/// How long to wait before looking again for a Bluetooth adapter that can broadcast.
const RETRY_INTERVAL: Duration = Duration::from_secs(5);

const HEARTBEAT_UUID: u128 = 0xDE5C3A7E_6B1D_4F0B_9C27_000000000000;
const NAME_UUID: u128 = 0xDE5C3A7E_6B1D_4F0C_9C27_000000000000;

/// The advertised UUID: 10 fixed bytes that mean "Deskmate", then the 6 bytes of the address, most
/// significant first.
fn service_uuid(address: u64) -> u128 {
    0xDE5C3A7E_6B1D_4F0A_9C27_000000000000 | u128::from(address)
}

/// Broadcasts whenever `enabled` is true and Bluetooth allows it. Never returns.
///
/// Each platform has a `broadcast` function that reports `Broadcasting` once it is on the air and
/// stays there until something changes. It returns why this computer isn't broadcasting, or `None`
/// to look again at once.
pub async fn run(mut enabled: watch::Receiver<bool>, report: impl Fn(Status)) {
    loop {
        if let Some(status) = platform::broadcast(&mut enabled, &report).await {
            report(status);
            select! {
                _ = sleep(RETRY_INTERVAL) => {}
                _ = enabled.changed() => {}
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn service_uuid_ends_in_the_address() {
        // 5C:9B:A6:00:11:22, the example in docs/protocol.md.
        assert_eq!(
            service_uuid(0x5C9B_A600_1122),
            0xDE5C3A7E_6B1D_4F0A_9C27_5C9BA6001122
        );
    }
}
