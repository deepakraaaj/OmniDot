//! Reaching the phone without a shared network. The phone connects to a Bluetooth service on this computer; from there
//! on it is the same encrypted conversation as over Wi-Fi.

use std::{
    future::poll_fn,
    net::TcpStream,
    sync::{Arc, Mutex},
    task::{Poll, Waker},
};

/// Asks whether the phone shows the same number.
#[derive(Clone, Default)]
pub struct Question {
    pub number: u32,
    answer: Arc<Mutex<(Option<bool>, Option<Waker>)>>,
}

impl Question {
    pub fn new(number: u32) -> Self {
        Self { number, ..Default::default() }
    }

    pub fn answer(&self, yes: bool) {
        let mut answer = self.answer.lock().unwrap();
        answer.0.get_or_insert(yes);
        if let Some(waker) = answer.1.take() {
            waker.wake();
        }
    }

    #[cfg_attr(not(target_os = "linux"), allow(dead_code))]
    async fn answered(&self) -> bool {
        poll_fn(|cx| {
            let mut answer = self.answer.lock().unwrap();
            match answer.0 {
                Some(yes) => Poll::Ready(yes),
                None => {
                    answer.1 = Some(cx.waker().clone());
                    Poll::Pending
                }
            }
        })
        .await
    }
}

pub type Ask = Box<dyn Fn(Option<Question>) + Send + Sync>;
pub type Connected = Box<dyn Fn(TcpStream, String) + Send + Sync>;

/// What the listener needs from Bluetooth; tests put their own in place.
#[derive(Clone, Copy)]
pub struct Radio {
    /// This computer's address, when it has Bluetooth.
    pub address: fn() -> Option<String>,
    /// Lets a phone find this computer and pair for two minutes. False when Bluetooth is off.
    pub let_phone_pair: fn(Ask) -> bool,
    /// Calls the phone, which makes Android start OmniDot there. True when the phone was in reach.
    pub knock: fn(&str) -> bool,
    /// Runs the function with every connection and the phone's address.
    pub listen: fn(Connected),
}

#[cfg(not(target_os = "linux"))]
pub const RADIO: Radio = Radio { address: || None, let_phone_pair: |_| false, knock: |_| false, listen: |_| {} };

#[cfg(target_os = "linux")]
pub const RADIO: Radio =
    Radio { address: linux::address, let_phone_pair: linux::let_phone_pair, knock: linux::knock, listen: linux::listen };

#[cfg(target_os = "linux")]
mod linux {
    use std::{
        collections::HashMap,
        io,
        mem::size_of,
        os::fd::{AsRawFd, FromRawFd, OwnedFd},
        thread,
        time::{Duration, Instant},
    };

    use zbus::{
        blocking::{fdo, Connection, Proxy},
        fdo::Error,
        interface,
        zvariant::{self, ObjectPath, OwnedObjectPath, OwnedValue, Value},
    };

    use super::*;

    /// `Nearby.kt` looks for the same one.
    const SERVICE: &str = "73d82825-186f-472c-8b26-e5efdcc6a102";
    const CHANNEL: u16 = 22;
    const PAIRING: Duration = Duration::from_secs(120);
    const CALL_SECONDS: i64 = 12;

    fn bluez<'a>(bus: &Connection, path: &'a str, interface: &'a str) -> zbus::Result<Proxy<'a>> {
        Proxy::new(bus, "org.bluez", path, interface)
    }

    fn adapter(bus: &Connection) -> zbus::Result<Proxy<'static>> {
        let objects = fdo::ObjectManagerProxy::builder(bus).destination("org.bluez")?.path("/")?.build()?.get_managed_objects()?;
        let mut paths: Vec<OwnedObjectPath> =
            objects.into_iter().filter(|(_, i)| i.keys().any(|k| k.as_str() == "org.bluez.Adapter1")).map(|(path, _)| path).collect();
        paths.sort_by(|a, b| a.as_str().cmp(b.as_str()));
        let path = paths.into_iter().next().ok_or(zbus::Error::InterfaceNotFound)?;
        Proxy::new(bus, "org.bluez", path, "org.bluez.Adapter1")
    }

    pub fn address() -> Option<String> {
        adapter(&Connection::system().ok()?).ok()?.get_property("Address").ok()
    }

    /// "/org/bluez/hci0/dev_AA_BB_CC_DD_EE_FF" to "AA:BB:CC:DD:EE:FF".
    pub fn address_in(path: &str) -> Option<String> {
        Some(path.rsplit_once("/dev_")?.1.replace('_', ":")).filter(|a| parse(a).is_some())
    }

    fn parse(address: &str) -> Option<[u8; 6]> {
        let bytes: Vec<u8> = address.split(':').map(|p| u8::from_str_radix(p, 16)).collect::<Result<_, _>>().ok()?;
        bytes.try_into().ok()
    }

    struct Profile(Connected);

    #[interface(name = "org.bluez.Profile1")]
    impl Profile {
        fn new_connection(&self, device: ObjectPath<'_>, fd: zvariant::OwnedFd, _properties: HashMap<String, OwnedValue>) {
            // Reading, writing, time limits and closing are the same calls for every kind of stream socket.
            let stream = TcpStream::from(OwnedFd::from(fd));
            if let (Some(address), Ok(())) = (address_in(&device), stream.set_nonblocking(false)) {
                (self.0)(stream, address);
            }
        }
        fn request_disconnection(&self, _device: ObjectPath<'_>) {}
        fn release(&self) {}
    }

    pub fn listen(connected: Connected) {
        thread::spawn(move || {
            const PATH: &str = "/com/omnidot/profile";
            let Ok(bus) = Connection::system() else { return };
            if bus.object_server().at(PATH, Profile(connected)).is_err() {
                return;
            }
            let mut registered_with = None;
            loop {
                // The Bluetooth service forgets this after a restart.
                let service = fdo::DBusProxy::new(&bus).and_then(|p| Ok(p.get_name_owner("org.bluez".try_into()?)?)).ok();
                if service != registered_with {
                    let options = HashMap::from([
                        ("Name", Value::from("OmniDot")),
                        ("Role", Value::from("server")),
                        ("Channel", Value::from(CHANNEL)),
                        ("RequireAuthentication", Value::from(true)),
                        // Only a paired phone gets here, and it must still know the key from the QR code.
                        ("RequireAuthorization", Value::from(false)),
                    ]);
                    let path = ObjectPath::try_from(PATH).expect("a valid path");
                    let done = bluez(&bus, "/org/bluez", "org.bluez.ProfileManager1")
                        .and_then(|m| m.call::<_, _, ()>("RegisterProfile", &(path, SERVICE, options)));
                    match done {
                        Ok(()) => registered_with = service,
                        Err(e) if service.is_some() => eprintln!("omnidot-desktop: Bluetooth: {e}"),
                        Err(_) => {}
                    }
                }
                thread::sleep(Duration::from_secs(30));
            }
        });
    }

    /// Answers the pairing questions of the Bluetooth service.
    struct Agent {
        ask: Ask,
        open: Mutex<Option<Question>>,
    }

    impl Agent {
        fn close(&self) {
            if let Some(question) = self.open.lock().unwrap().take() {
                question.answer(false);
                (self.ask)(None);
            }
        }
    }

    #[interface(name = "org.bluez.Agent1")]
    impl Agent {
        async fn request_confirmation(&self, _device: ObjectPath<'_>, number: u32) -> Result<(), Error> {
            self.close();
            let question = Question::new(number);
            *self.open.lock().unwrap() = Some(question.clone());
            (self.ask)(Some(question.clone()));
            let yes = question.answered().await;
            self.close();
            if yes { Ok(()) } else { Err(Error::AuthFailed("refused".into())) }
        }
        /// Pairing without a number to compare.
        fn request_authorization(&self, _device: ObjectPath<'_>) -> Result<(), Error> {
            Err(Error::AuthFailed("refused".into()))
        }
        /// Calls, music and everything else a phone offers to a computer it has just met.
        fn authorize_service(&self, _device: ObjectPath<'_>, _service: &str) -> Result<(), Error> {
            Err(Error::AccessDenied("refused".into()))
        }
        fn cancel(&self) {
            self.close();
        }
        fn release(&self) {}
    }

    pub fn let_phone_pair(ask: Ask) -> bool {
        /// When pairing ends, while it is allowed.
        static OPEN: Mutex<Option<Instant>> = Mutex::new(None);
        const PATH: &str = "/com/omnidot/agent";
        let start = || -> zbus::Result<(Connection, Proxy<'static>, [bool; 2])> {
            let bus = Connection::system()?;
            let adapter = adapter(&bus)?;
            if !adapter.get_property::<bool>("Powered")? {
                return Err(zbus::Error::Failure("Bluetooth is off".into()));
            }
            bus.object_server().at(PATH, Agent { ask, open: Mutex::default() })?;
            let path = ObjectPath::try_from(PATH)?;
            let manager = bluez(&bus, "/org/bluez", "org.bluez.AgentManager1")?;
            manager.call::<_, _, ()>("RegisterAgent", &(&path, "DisplayYesNo"))?;
            manager.call::<_, _, ()>("RequestDefaultAgent", &(&path,))?;
            let before = [adapter.get_property("Discoverable")?, adapter.get_property("Pairable")?];
            adapter.set_property("Pairable", true)?;
            adapter.set_property("Discoverable", true)?;
            Ok((bus, adapter, before))
        };
        // A new try gets the full time again. Switched off and on, because the Bluetooth service ends this by itself too.
        let extend = || -> zbus::Result<bool> {
            let adapter = adapter(&Connection::system()?)?;
            if !adapter.get_property::<bool>("Powered")? {
                return Ok(false);
            }
            adapter.set_property("Pairable", true)?;
            adapter.set_property("Discoverable", false)?;
            adapter.set_property("Discoverable", true)?;
            Ok(true)
        };
        let mut open = OPEN.lock().unwrap();
        if open.is_some() {
            let ready = extend().unwrap_or(false);
            if ready {
                *open = Some(Instant::now() + PAIRING);
            }
            return ready;
        }
        match start() {
            Ok((bus, adapter, [discoverable, pairable])) => {
                *open = Some(Instant::now() + PAIRING);
                thread::spawn(move || {
                    let mut open = OPEN.lock().unwrap();
                    while let Some(left) = open.and_then(|end| end.checked_duration_since(Instant::now())) {
                        drop(open);
                        thread::sleep(left);
                        open = OPEN.lock().unwrap();
                    }
                    let _ = adapter.set_property("Discoverable", discoverable);
                    let _ = adapter.set_property("Pairable", pairable);
                    if let Ok(agent) = bus.object_server().interface::<_, Agent>(PATH) {
                        agent.get().close();
                    }
                    // Closing the connection also removes the agent.
                    let _ = bus.close();
                    *open = None;
                });
                true
            }
            Err(e) => {
                eprintln!("omnidot-desktop: Bluetooth: {e}");
                false
            }
        }
    }

    /// `sockaddr_l2` from the kernel's `bluetooth/l2cap.h`.
    #[repr(C)]
    struct Address {
        family: libc::sa_family_t,
        port: u16,
        /// Last byte first.
        address: [u8; 6],
        channel: u16,
        kind: u8,
    }

    /// Opens the phone's service list and closes it at once: the phone needs it free to look for this computer's service.
    pub fn knock(address: &str) -> bool {
        const SERVICE_LIST: u16 = 1;
        const L2CAP: libc::c_int = 0;
        let Some(mut bytes) = parse(address) else { return false };
        bytes.reverse();
        let to = Address { family: libc::AF_BLUETOOTH as _, port: SERVICE_LIST.to_le(), address: bytes, channel: 0, kind: 0 };
        let limit = libc::timeval { tv_sec: CALL_SECONDS, tv_usec: 0 };
        // SAFETY: plain system calls; every pointer is to a live local of the size given with it.
        unsafe {
            let fd = libc::socket(libc::AF_BLUETOOTH, libc::SOCK_SEQPACKET | libc::SOCK_CLOEXEC, L2CAP);
            if fd < 0 {
                return false;
            }
            let socket = OwnedFd::from_raw_fd(fd);
            let fd = socket.as_raw_fd();
            libc::setsockopt(fd, libc::SOL_SOCKET, libc::SO_SNDTIMEO, (&raw const limit).cast(), size_of::<libc::timeval>() as _);
            let reached = libc::connect(fd, (&raw const to).cast(), size_of::<Address>() as _) == 0;
            // The phone refusing this service still means that the call got through.
            reached || io::Error::last_os_error().kind() == io::ErrorKind::ConnectionRefused
        }
    }

    #[cfg(test)]
    mod tests {
        use super::*;

        #[test]
        fn addresses() {
            assert_eq!(address_in("/org/bluez/hci0/dev_0A_1B_2C_3D_4E_5F").as_deref(), Some("0A:1B:2C:3D:4E:5F"));
            assert_eq!(address_in("/org/bluez/hci0"), None);
            assert_eq!(address_in("/org/bluez/hci0/dev_0A_1B"), None);
            assert_eq!(size_of::<Address>(), 14, "as in C");
        }
    }
}
