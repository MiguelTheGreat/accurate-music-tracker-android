mod protocol;
#[cfg(windows)]
mod win_smtc;

use protocol::{emit_event, BridgeEvent, PROTOCOL_VERSION};
use std::io;
use std::sync::{Arc, Mutex};

fn main() {
    let stdout = Arc::new(Mutex::new(io::stdout()));

    {
        if let Ok(mut guard) = stdout.lock() {
            let ready = BridgeEvent::Ready {
                protocol_version: PROTOCOL_VERSION,
                platform: std::env::consts::OS.to_string(),
            };
            if emit_event(&mut *guard, &ready).is_err() {
                return;
            }
        }
    }

    #[cfg(windows)]
    {
        if let Err(err) = win_smtc::run(Arc::clone(&stdout)) {
            if let Ok(mut guard) = stdout.lock() {
                let _ = emit_event(
                    &mut *guard,
                    &BridgeEvent::Error {
                        message: format!("Windows GSMTC bridge terminated: {err}"),
                        recoverable: false,
                    },
                );
            }
            std::process::exit(1);
        }
    }

    #[cfg(not(windows))]
    {
        if let Ok(mut guard) = stdout.lock() {
            let _ = emit_event(
                &mut *guard,
                &BridgeEvent::Error {
                    message: "Windows GSMTC bridge requires Windows 10/11".to_string(),
                    recoverable: false,
                },
            );
        };
    }
}
