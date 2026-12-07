use crate::sync::models::{DiscoveredSyncPeer, PROTOCOL_VERSION};
use mdns_sd::{ServiceDaemon, ServiceEvent, ServiceInfo};
use std::collections::HashMap;
use std::net::IpAddr;
use std::time::{Duration, Instant};

pub const MDNS_SERVICE_TYPE: &str = "_collecto._tcp.local.";
pub const DEFAULT_SYNC_PORT: u16 = 8765;

/// Best-effort mDNS service advertiser for `_collecto._tcp.local.`.
/// In restricted/containerized environments where multicast UDP is unavailable,
/// registration degrades gracefully without failing server startup.
pub struct MdnsAdvertiser {
    daemon: Option<ServiceDaemon>,
    service_fullname: Option<String>,
}

impl MdnsAdvertiser {
    pub fn start(device_id: &str, device_name: &str, host_ip: &str, port: u16) -> Self {
        let Ok(daemon) = ServiceDaemon::new() else {
            return Self {
                daemon: None,
                service_fullname: None,
            };
        };

        let instance_name = format!("collecto-{device_id}");
        let host_name = format!("{instance_name}.local.");
        let mut properties = HashMap::new();
        properties.insert("deviceId".to_string(), device_id.to_string());
        properties.insert("name".to_string(), device_name.to_string());
        properties.insert("v".to_string(), PROTOCOL_VERSION.to_string());

        let service_info = match ServiceInfo::new(
            MDNS_SERVICE_TYPE,
            &instance_name,
            &host_name,
            host_ip,
            port,
            Some(properties),
        ) {
            Ok(info) => info,
            Err(_) => {
                let _ = daemon.shutdown();
                return Self {
                    daemon: None,
                    service_fullname: None,
                };
            }
        };

        let fullname = service_info.get_fullname().to_string();
        if daemon.register(service_info).is_err() {
            let _ = daemon.shutdown();
            return Self {
                daemon: None,
                service_fullname: None,
            };
        }

        Self {
            daemon: Some(daemon),
            service_fullname: Some(fullname),
        }
    }

    pub fn is_active(&self) -> bool {
        self.daemon.is_some()
    }

    pub fn stop(&mut self) {
        if let Some(daemon) = self.daemon.take() {
            if let Some(fullname) = self.service_fullname.take() {
                let _ = daemon.unregister(&fullname);
            }
            let _ = daemon.shutdown();
        }
    }
}

impl Drop for MdnsAdvertiser {
    fn drop(&mut self) {
        self.stop();
    }
}

/// Discovers Collecto LAN sync peers advertising `_collecto._tcp.local.` within `timeout`.
/// Prefers IPv4 addresses, ignores blank `deviceId` or port 0, and returns an empty list
/// gracefully if mDNS is unavailable.
pub fn discover_peers(timeout: Duration, local_device_id: Option<&str>) -> Vec<DiscoveredSyncPeer> {
    let Ok(daemon) = ServiceDaemon::new() else {
        return Vec::new();
    };
    let Ok(receiver) = daemon.browse(MDNS_SERVICE_TYPE) else {
        let _ = daemon.shutdown();
        return Vec::new();
    };

    let deadline = Instant::now() + timeout;
    let mut discovered: HashMap<String, DiscoveredSyncPeer> = HashMap::new();

    while Instant::now() < deadline {
        let remaining = deadline.saturating_duration_since(Instant::now());
        let wait = remaining.min(Duration::from_millis(150));
        match receiver.recv_timeout(wait) {
            Ok(ServiceEvent::ServiceResolved(info)) => {
                let port = info.get_port();
                if port == 0 {
                    continue;
                }
                let device_id = info
                    .get_property_val_str("deviceId")
                    .unwrap_or("")
                    .trim()
                    .to_string();
                if device_id.is_empty() {
                    continue;
                }
                if local_device_id.is_some_and(|local| local == device_id) {
                    continue;
                }
                let device_name = info
                    .get_property_val_str("name")
                    .filter(|s| !s.trim().is_empty())
                    .unwrap_or(&device_id)
                    .to_string();
                let protocol_version = info
                    .get_property_val_str("v")
                    .and_then(|s| s.parse::<i32>().ok())
                    .unwrap_or(PROTOCOL_VERSION);

                // Prefer IPv4 address over IPv6, matching Kotlin LanSyncClient.kt
                let addrs = info.get_addresses();
                let preferred_ip: Option<IpAddr> = addrs
                    .iter()
                    .find(|ip| ip.is_ipv4() && !ip.is_loopback())
                    .or_else(|| addrs.iter().find(|ip| ip.is_ipv4()))
                    .or_else(|| addrs.iter().next())
                    .copied();

                if let Some(ip) = preferred_ip {
                    discovered.insert(
                        device_id.clone(),
                        DiscoveredSyncPeer {
                            device_id,
                            device_name,
                            host: ip.to_string(),
                            port,
                            protocol_version,
                        },
                    );
                }
            }
            Ok(_) => {}
            Err(_) => {
                if Instant::now() >= deadline {
                    break;
                }
            }
        }
    }

    let _ = daemon.stop_browse(MDNS_SERVICE_TYPE);
    let _ = daemon.shutdown();
    discovered.into_values().collect()
}

/// Best-effort local non-loopback IPv4 detection (falls back to `127.0.0.1`).
pub fn detect_local_ipv4() -> String {
    if let Ok(socket) = std::net::UdpSocket::bind("0.0.0.0:0") {
        if socket.connect("8.8.8.8:80").is_ok() {
            if let Ok(addr) = socket.local_addr() {
                if addr.ip().is_ipv4() && !addr.ip().is_loopback() {
                    return addr.ip().to_string();
                }
            }
        }
    }
    "127.0.0.1".to_string()
}
