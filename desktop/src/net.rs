//! The connection to the phone: encrypted messages, the pairing code and the listener. Mirrors `Frames.kt` and
//! `PairCode.kt`.

use std::{
    fs,
    io::{self, Read, Write},
    net::{Ipv4Addr, Shutdown, TcpListener, TcpStream, UdpSocket},
    path::PathBuf,
    sync::{
        atomic::{AtomicUsize, Ordering::SeqCst},
        mpsc, Arc, Condvar, Mutex,
    },
    thread,
    time::{Duration, Instant, SystemTime},
};

use aes_gcm::{
    aead::{Aead, Payload},
    Aes256Gcm, KeyInit, Nonce,
};
use base64::{engine::general_purpose::URL_SAFE_NO_PAD as BASE64, Engine};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};

use crate::{
    bluetooth::{Question, Radio, RADIO},
    store::{self, Store},
    sync::{self, SyncState},
};

pub const FIRST_PORT: u16 = 47816;
const PORTS: u16 = 10;
const VERSION: i64 = 1;
const MAX_FRAME: usize = 4 << 20;
const MAX_CONNECTIONS: usize = 8;
const TO_COMPUTER: u8 = 0;
const TO_PHONE: u8 = 1;

type Key = [u8; 32];
type PairId = [u8; 16];

fn random<const N: usize>() -> [u8; N] {
    let mut bytes = [0; N];
    getrandom::fill(&mut bytes).expect("the system gives random numbers");
    bytes
}

fn associated(id: &PairId, direction: u8) -> Vec<u8> {
    [b"ODOT1", &id[..], &[direction]].concat()
}

/// Pairing id, nonce and encrypted text. On a stream it follows its length in 4 bytes.
fn seal(key: &Key, id: &PairId, direction: u8, nonce: [u8; 12], text: &[u8]) -> Vec<u8> {
    let payload = Payload { msg: text, aad: &associated(id, direction) };
    let sealed = Aes256Gcm::new(key.into()).encrypt(Nonce::from_slice(&nonce), payload).expect("messages are small");
    [&id[..], &nonce, &sealed].concat()
}

fn open(key: &Key, direction: u8, body: &[u8]) -> Option<Vec<u8>> {
    let (id, rest) = body.split_first_chunk::<16>()?;
    let (nonce, sealed) = rest.split_first_chunk::<12>()?;
    let payload = Payload { msg: sealed, aad: &associated(id, direction) };
    Aes256Gcm::new(key.into()).decrypt(Nonce::from_slice(nonce), payload).ok()
}

/// What the QR code holds. The key is made for this pairing only.
#[derive(Clone)]
struct PairCode {
    id: PairId,
    key: Key,
    name: String,
    port: u16,
    addresses: Vec<Ipv4Addr>,
}

impl PairCode {
    fn to_uri(&self) -> String {
        let plain = |b: u8| b.is_ascii_alphanumeric() || b"-._~".contains(&b);
        let name: String =
            self.name.bytes().map(|b| if plain(b) { (b as char).to_string() } else { format!("%{b:02X}") }).collect();
        let addresses: Vec<String> = self.addresses.iter().map(Ipv4Addr::to_string).collect();
        let (id, key) = (BASE64.encode(self.id), BASE64.encode(self.key));
        format!("omnidot-pair://v1?id={id}&k={key}&n={name}&p={}&a={}", self.port, addresses.join(","))
    }
}

/// This computer's addresses on real networks: containers and virtual machines cannot be reached by a phone.
fn addresses() -> Vec<Ipv4Addr> {
    let virtual_names = ["docker", "br-", "veth", "virbr", "vmnet", "vEthernet", "tun", "tap", "wg"];
    let all = if_addrs::get_if_addrs().unwrap_or_default();
    let real = all.iter().filter(|i| !virtual_names.iter().any(|v| i.name.starts_with(v)));
    let v4 = real.filter_map(|i| match i.ip() {
        std::net::IpAddr::V4(ip) => Some(ip),
        _ => None,
    });
    v4.filter(|ip| !ip.is_loopback() && !ip.is_link_local()).collect()
}

fn computer_name() -> String {
    let linux = || fs::read_to_string("/proc/sys/kernel/hostname").ok();
    let name = std::env::var("COMPUTERNAME").ok().or_else(linux).unwrap_or_default();
    if name.trim().is_empty() { "Computer".into() } else { name.trim().into() }
}

/// The paired phone, as saved in a file only this user can read.
#[derive(Clone, Deserialize, Serialize)]
struct Phone {
    id: PairId,
    key: Key,
    name: String,
    /// The phone's own id, so a photo of the code cannot connect a second phone.
    device: String,
    last_sync: Option<i64>,
    /// Where to call it over Bluetooth, once it has connected that way.
    #[serde(default)]
    bluetooth: Option<String>,
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Status {
    pub phone: Option<String>,
    pub last_sync: Option<i64>,
    pub connected: bool,
    /// The phone's app is newer (`true`) or older (`false`) than this one, so they cannot talk.
    pub phone_is_newer: Option<bool>,
    pub listening: bool,
    /// Also syncs over Bluetooth.
    pub nearby: bool,
    /// The number to compare while pairing over Bluetooth.
    pub number: Option<u32>,
}

#[derive(Clone, Copy)]
struct Limits {
    first_message: Duration,
    silence: Duration,
    code: Duration,
}

const LIMITS: Limits =
    Limits { first_message: Duration::from_secs(10), silence: Duration::from_secs(40), code: Duration::from_secs(300) };

#[derive(Default)]
struct NetState {
    phone: Option<Phone>,
    offered: Option<(PairCode, Instant)>,
    live: Vec<Arc<Link>>,
    phone_is_newer: Option<bool>,
    port: Option<u16>,
    question: Option<Question>,
    /// How many changes were made here, and how many of them the phone has confirmed.
    changes: u64,
    confirmed: u64,
}

struct Inner {
    store: Arc<Store>,
    /// Locked while the file is written, so the windows never wait for the disk to read `state`.
    file: Mutex<PathBuf>,
    limits: Limits,
    state: Mutex<NetState>,
    connections: AtomicUsize,
    radio: Radio,
    /// Told of every change made here.
    news: Condvar,
    changed: Box<dyn Fn() + Send + Sync>,
}

pub struct Server {
    inner: Arc<Inner>,
}

/// One open connection. Writing is shared between the reading thread and the one that sends local changes.
struct Link {
    stream: Mutex<TcpStream>,
    id: PairId,
    key: Key,
}

impl Link {
    fn send(&self, message: &Value) -> io::Result<()> {
        let body = seal(&self.key, &self.id, TO_PHONE, random(), message.to_string().as_bytes());
        let frame = [&(body.len() as u32).to_be_bytes()[..], &body].concat();
        self.stream.lock().unwrap().write_all(&frame)
    }

    /// The phone confirms `n`.
    fn send_state(&self, state: &SyncState, n: u64) -> io::Result<()> {
        self.send(&json!({ "type": "state", "state": sync::to_json(state), "n": n }))
    }

    fn close(&self) {
        let _ = self.stream.lock().unwrap().shutdown(Shutdown::Both);
    }
}

fn read_frame(stream: &mut TcpStream) -> io::Result<Vec<u8>> {
    let mut length = [0; 4];
    stream.read_exact(&mut length)?;
    let length = u32::from_be_bytes(length) as usize;
    if !(44..=MAX_FRAME).contains(&length) {
        return Err(io::ErrorKind::InvalidData.into());
    }
    let mut body = Vec::new();
    // Grows as bytes arrive, so a false length costs nothing.
    stream.take(length as u64).read_to_end(&mut body)?;
    if body.len() == length { Ok(body) } else { Err(io::ErrorKind::UnexpectedEof.into()) }
}

fn read_message(key: &Key, body: &[u8]) -> io::Result<Value> {
    let text = open(key, TO_COMPUTER, body).ok_or(io::ErrorKind::InvalidData)?;
    Ok(serde_json::from_slice(&text)?)
}

impl Server {
    /// `changed` runs whenever the goals or `status` may have changed.
    pub fn start(store: Arc<Store>, dir: &std::path::Path, changed: impl Fn() + Send + Sync + 'static) -> Server {
        let server = Self::start_with(store, dir, FIRST_PORT, LIMITS, RADIO, changed);
        let (inner, caller) = (server.inner.clone(), server.inner.clone());
        (RADIO.listen)(Box::new(move |stream, address| inner.clone().welcome(stream, Some(address))));
        thread::spawn(move || caller.call_phone());
        server
    }

    fn start_with(
        store: Arc<Store>,
        dir: &std::path::Path,
        first_port: u16,
        limits: Limits,
        radio: Radio,
        changed: impl Fn() + Send + Sync + 'static,
    ) -> Server {
        let file = dir.join("phone.json");
        let phone = fs::read(&file).ok().and_then(|raw| serde_json::from_slice(&raw).ok());
        let state = Mutex::new(NetState { phone, changes: 1, ..Default::default() });
        let inner = Arc::new(Inner {
            store,
            file: Mutex::new(file),
            limits,
            state,
            connections: AtomicUsize::new(0),
            radio,
            news: Condvar::new(),
            changed: Box::new(changed),
        });

        let sockets = (first_port..first_port + PORTS).find_map(|port| {
            Some((port, TcpListener::bind((Ipv4Addr::UNSPECIFIED, port)).ok()?, UdpSocket::bind((Ipv4Addr::UNSPECIFIED, port)).ok()?))
        });
        if let Some((port, tcp, udp)) = sockets {
            inner.state.lock().unwrap().port = Some(port);
            let (a, b) = (inner.clone(), inner.clone());
            thread::spawn(move || a.accept(tcp));
            thread::spawn(move || b.answer_searches(udp, port));
        }

        let (tx, rx) = mpsc::channel();
        inner.store.on_local_change(move || {
            let _ = tx.send(());
        });
        let sender = inner.clone();
        thread::spawn(move || {
            while rx.recv().is_ok() {
                while rx.try_recv().is_ok() {}
                let (live, n) = {
                    let mut state = sender.state.lock().unwrap();
                    state.changes += 1;
                    (state.live.clone(), state.changes)
                };
                sender.news.notify_all();
                let state = sender.store.sync_state();
                for link in live {
                    if link.send_state(&state, n).is_err() {
                        link.close();
                    }
                }
            }
        });
        Server { inner }
    }

    pub fn status(&self) -> Status {
        let state = self.inner.state.lock().unwrap();
        Status {
            phone: state.phone.as_ref().map(|p| p.name.clone()),
            last_sync: state.phone.as_ref().and_then(|p| p.last_sync),
            connected: !state.live.is_empty(),
            phone_is_newer: state.phone_is_newer,
            listening: state.port.is_some(),
            nearby: state.phone.as_ref().is_some_and(|p| p.bluetooth.is_some()),
            number: state.question.as_ref().map(|q| q.number),
        }
    }

    /// Whether the phone shows the number in `Status`.
    pub fn answer_question(&self, yes: bool) {
        if let Some(question) = self.inner.state.lock().unwrap().question.take() {
            question.answer(yes);
        }
    }

    /// A new pairing code as text, valid for five minutes. `None` when no port is free.
    pub fn new_code(&self) -> Option<String> {
        let mut state = self.inner.state.lock().unwrap();
        let code = PairCode { id: random(), key: random(), name: computer_name(), port: state.port?, addresses: addresses() };
        let uri = code.to_uri();
        state.offered = Some((code, Instant::now()));
        Some(uri)
    }

    pub fn code_is_valid(&self) -> bool {
        let state = self.inner.state.lock().unwrap();
        state.offered.as_ref().is_some_and(|(_, made)| made.elapsed() < self.inner.limits.code)
    }

    /// Ends the phone's access. Goals stay.
    pub fn forget(&self) {
        let live = {
            let mut state = self.inner.state.lock().unwrap();
            state.phone = None;
            state.offered = None;
            state.phone_is_newer = None;
            std::mem::take(&mut state.live)
        };
        let inner = self.inner.clone();
        // Not on the caller's thread: a phone that has gone away can take seconds to fail.
        thread::spawn(move || {
            let _ = inner.save_phone();
            for link in live {
                let _ = link.send(&json!({ "type": "forget" }));
                link.close();
            }
        });
        (self.inner.changed)();
    }
}

impl Inner {
    fn accept(self: Arc<Self>, listener: TcpListener) {
        for stream in listener.incoming().flatten() {
            self.clone().welcome(stream, None);
        }
    }

    /// `bluetooth` is the phone's address when it came that way.
    fn welcome(self: Arc<Self>, stream: TcpStream, bluetooth: Option<String>) {
        if self.connections.fetch_add(1, SeqCst) >= MAX_CONNECTIONS {
            self.connections.fetch_sub(1, SeqCst);
            return;
        }
        thread::spawn(move || {
            let _ = self.talk(stream, bluetooth);
            self.connections.fetch_sub(1, SeqCst);
            (self.changed)();
        });
    }

    /// While the phone has not confirmed the latest change, calls it over Bluetooth, less and less often.
    fn call_phone(&self) {
        const NAP: Duration = Duration::from_secs(30);
        let (mut seen, mut calls, mut next) = (0, 0, Instant::now());
        let mut clock = SystemTime::now();
        let mut state = self.state.lock().unwrap();
        loop {
            // The computer slept: the phone may have come near or made changes meanwhile.
            if clock.elapsed().is_ok_and(|e| e > 2 * NAP) {
                state.changes += 1;
            }
            clock = SystemTime::now();
            if state.changes != seen {
                // An open connection has just been given the change; the phone gets a moment to confirm it.
                next = Instant::now() + if state.live.is_empty() { Duration::ZERO } else { Duration::from_secs(5) };
                (seen, calls) = (state.changes, 0);
            }
            let address = state.phone.as_ref().and_then(|p| p.bluetooth.clone()).filter(|_| state.confirmed < state.changes);
            let wait = next.saturating_duration_since(Instant::now());
            match address {
                Some(address) if wait.is_zero() => {
                    drop(state);
                    let reached = (self.radio.knock)(&address);
                    calls += 1;
                    next = Instant::now() + pause(calls, reached);
                    state = self.state.lock().unwrap();
                }
                Some(_) => state = self.news.wait_timeout(state, wait.min(NAP)).unwrap().0,
                None => state = self.news.wait_timeout(state, NAP).unwrap().0,
            }
        }
    }

    /// The key for a message with this id, and whether it is from a code not used yet.
    fn key_for(&self, id: &PairId) -> Option<(Key, bool)> {
        let state = self.state.lock().unwrap();
        if let Some((code, made)) = &state.offered {
            if code.id == *id && made.elapsed() < self.limits.code {
                return Some((code.key, true));
            }
        }
        state.phone.as_ref().filter(|p| p.id == *id).map(|p| (p.key, false))
    }

    /// Makes the file match the current state. Must be called without holding `state`.
    fn save_phone(&self) -> io::Result<()> {
        let file = self.file.lock().unwrap();
        let phone = self.state.lock().unwrap().phone.clone();
        match phone {
            Some(phone) => store::replace(&file, &serde_json::to_vec(&phone)?),
            None => fs::remove_file(&*file),
        }
    }

    fn talk(self: &Arc<Self>, mut stream: TcpStream, bluetooth: Option<String>) -> io::Result<()> {
        let refused = || io::Error::from(io::ErrorKind::PermissionDenied);
        stream.set_read_timeout(Some(self.limits.first_message))?;
        stream.set_write_timeout(Some(Duration::from_secs(10)))?;
        if bluetooth.is_none() {
            stream.set_nodelay(true)?;
        }

        let body = read_frame(&mut stream)?;
        let id: PairId = body[..16].try_into().expect("a frame is longer than its id");
        let (key, is_new) = self.key_for(&id).ok_or_else(refused)?;
        let hello = read_message(&key, &body)?;
        let (Some("hello"), Some(version), Some(device)) = (hello["type"].as_str(), hello["v"].as_i64(), hello["device"].as_str())
        else {
            return Err(refused());
        };
        let link = Arc::new(Link { stream: Mutex::new(stream.try_clone()?), id, key });
        let mut answer = json!({ "type": "hello", "v": VERSION, "name": computer_name(), "device": "", "confirm": true });
        if let Some(address) = (self.radio.address)() {
            answer["bluetooth"] = address.into();
        }
        if version != VERSION {
            self.state.lock().unwrap().phone_is_newer = Some(version > VERSION);
            return link.send(&answer);
        }
        if is_new {
            // Checked again under the lock: two phones may have sent the same code at once.
            let mut state = self.state.lock().unwrap();
            let code = state.offered.take_if(|(code, _)| code.id == id).ok_or_else(refused)?;
            let name = hello["name"].as_str().unwrap_or("Phone").chars().take(60).collect();
            let phone = Phone { id, key, name, device: device.into(), last_sync: None, bluetooth: None };
            let before = state.phone.replace(phone);
            drop(state);
            let saved = self.save_phone();
            let mut state = self.state.lock().unwrap();
            if saved.is_err() {
                (state.phone, state.offered) = (before, Some(code));
                return saved;
            }
            state.live.drain(..).for_each(|old| old.close());
        } else if self.state.lock().unwrap().phone.as_ref().is_none_or(|p| p.device != device) {
            return Err(refused());
        }
        // Before the link gets changes: the phone expects the greeting first.
        link.send(&answer)?;
        {
            let mut state = self.state.lock().unwrap();
            // Forgotten or replaced meanwhile.
            if state.phone.as_ref().is_none_or(|p| p.id != id) {
                return Err(refused());
            }
            state.phone_is_newer = None;
            if let Some(phone) = state.phone.as_mut().filter(|_| bluetooth.is_some()) {
                phone.bluetooth.clone_from(&bluetooth);
            }
            state.live.push(link.clone());
        }
        let result = self.listen(&mut stream, &link, bluetooth.is_some());
        self.state.lock().unwrap().live.retain(|l| !Arc::ptr_eq(l, &link));
        result
    }

    fn listen(self: &Arc<Self>, stream: &mut TcpStream, link: &Link, bluetooth: bool) -> io::Result<()> {
        // Bluetooth itself notices when the phone is gone, so that connection may stay quiet and save power.
        stream.set_read_timeout(if bluetooth { None } else { Some(self.limits.silence) })?;
        let mut first = true;
        loop {
            let message = read_message(&link.key, &read_frame(stream)?)?;
            match message["type"].as_str() {
                Some("ping") => link.send(&json!({ "type": "ping" }))?,
                Some("state") => {
                    let phone = sync::from_json(&message["state"]).ok_or(io::ErrorKind::InvalidData)?;
                    let merged = self.store.merge_remote(&phone);
                    // The phone always waits for one answer; after that only news is sent.
                    if std::mem::take(&mut first) || *merged != phone {
                        let n = self.state.lock().unwrap().changes;
                        link.send_state(&merged, n)?;
                    }
                    let mut state = self.state.lock().unwrap();
                    if let Some(phone) = state.phone.as_mut().filter(|p| p.id == link.id) {
                        phone.last_sync = Some(chrono::Utc::now().timestamp_millis());
                    }
                    drop(state);
                    self.save_phone()?;
                    (self.changed)();
                }
                Some("got") => {
                    let mut state = self.state.lock().unwrap();
                    state.confirmed = message["n"].as_u64().unwrap_or(0).clamp(state.confirmed, state.changes);
                }
                Some("bluetooth") => {
                    let inner = self.clone();
                    let ready = (self.radio.let_phone_pair)(Box::new(move |question| {
                        inner.state.lock().unwrap().question = question;
                        (inner.changed)();
                    }));
                    link.send(&json!({ "type": "bluetooth", "ready": ready }))?;
                }
                Some("forget") => {
                    let mut state = self.state.lock().unwrap();
                    if state.phone.as_ref().is_some_and(|p| p.id == link.id) {
                        state.phone = None;
                    }
                    drop(state);
                    return self.save_phone();
                }
                _ => return Err(io::ErrorKind::InvalidData.into()),
            }
        }
    }

    /// A phone that lost this computer's address asks the whole network; only the holder of its key can answer.
    fn answer_searches(&self, socket: UdpSocket, port: u16) {
        let mut buffer = [0; 512];
        loop {
            let Ok((length, from)) = socket.recv_from(&mut buffer) else {
                thread::sleep(Duration::from_millis(100));
                continue;
            };
            let body = &buffer[..length];
            let Some(id) = body.first_chunk::<16>() else { continue };
            let Some((key, _)) = self.key_for(id) else { continue };
            if read_message(&key, body).is_ok_and(|m| m["type"] == "where") {
                let answer = json!({ "type": "here", "port": port }).to_string();
                let _ = socket.send_to(&seal(&key, id, TO_PHONE, random(), answer.as_bytes()), from);
            }
        }
    }
}

/// How long to wait after the given number of calls. A phone in reach may need a few before its app starts.
fn pause(calls: u32, reached: bool) -> Duration {
    Duration::from_secs(if reached && calls <= 5 { 6 } else { (10 << calls.min(6)).min(600) })
}

/// "Synced just now", "Synced 5 min ago" and so on.
pub fn synced_text(last_sync: Option<i64>, now: i64) -> String {
    let Some(at) = last_sync else { return "Not synced yet".into() };
    match (now - at) / 60_000 {
        ..1 => "Synced just now".into(),
        m @ 1..60 => format!("Synced {m} min ago"),
        m @ 60..1440 => format!("Synced {} h ago", m / 60),
        m if m < 2880 => "Synced yesterday".into(),
        m => format!("Synced {} days ago", m / 1440),
    }
}

#[cfg(test)]
mod tests {
    use std::sync::atomic::AtomicU16;

    use super::*;
    use crate::goal::{
        self,
        tests::{day, goal},
    };

    fn hex(text: &str) -> Vec<u8> {
        (0..text.len()).step_by(2).map(|i| u8::from_str_radix(&text[i..i + 2], 16).unwrap()).collect()
    }

    #[test]
    fn every_shared_frame_matches() {
        for entry in fs::read_dir(concat!(env!("CARGO_MANIFEST_DIR"), "/../fixtures/frames")).unwrap() {
            let path = entry.unwrap().path();
            let json: Value = serde_json::from_slice(&fs::read(&path).unwrap()).unwrap();
            let bytes = |name: &str| hex(json[name].as_str().unwrap());
            let key: Key = bytes("key").try_into().unwrap();
            let direction = json["direction"].as_u64().unwrap() as u8;
            let text = json["text"].as_str().map(|t| t.as_bytes().to_vec());
            assert_eq!(open(&key, direction, &bytes("body")), text, "{}", path.display());
            if let Some(text) = text {
                let (id, nonce) = (bytes("id").try_into().unwrap(), bytes("nonce").try_into().unwrap());
                assert_eq!(seal(&key, &id, direction, nonce, &text), bytes("body"), "{}", path.display());
            }
        }
    }

    #[test]
    fn pairing_text() {
        let code = PairCode {
            id: [1; 16],
            key: [2; 32],
            name: "Büro & Küche+1".into(),
            port: 47816,
            addresses: vec![Ipv4Addr::new(192, 168, 1, 5), Ipv4Addr::new(10, 0, 0, 2)],
        };
        // `PairCodeTest.kt` reads this same text.
        let expected = "omnidot-pair://v1?id=AQEBAQEBAQEBAQEBAQEBAQ&k=AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI\
            &n=B%C3%BCro%20%26%20K%C3%BCche%2B1&p=47816&a=192.168.1.5,10.0.0.2";
        assert_eq!(code.to_uri(), expected);
    }

    /// A stand-in for the phone.
    struct Phone {
        stream: TcpStream,
        id: PairId,
        key: Key,
    }

    impl Phone {
        fn dial(server: &Server, id: PairId, key: Key) -> Phone {
            let port = server.inner.state.lock().unwrap().port.unwrap();
            let stream = TcpStream::connect((Ipv4Addr::LOCALHOST, port)).unwrap();
            stream.set_read_timeout(Some(Duration::from_secs(3))).unwrap();
            Phone { stream, id, key }
        }

        fn frame(&self, message: Value) -> Vec<u8> {
            let body = seal(&self.key, &self.id, TO_COMPUTER, random(), message.to_string().as_bytes());
            [&(body.len() as u32).to_be_bytes()[..], &body].concat()
        }

        fn send(&mut self, message: Value) {
            let _ = self.stream.write_all(&self.frame(message));
        }

        fn receive(&mut self) -> Option<Value> {
            let body = read_frame(&mut self.stream).ok()?;
            serde_json::from_slice(&open(&self.key, TO_PHONE, &body)?).ok()
        }

        fn hello(mut self, device: &str, version: i64) -> (Phone, Option<Value>) {
            self.send(json!({ "type": "hello", "v": version, "name": "Pixel", "device": device }));
            let answer = self.receive();
            (self, answer)
        }

        fn sync(&mut self, goals: Vec<goal::Goal>) -> SyncState {
            self.send(json!({ "type": "state", "state": sync::to_json(&SyncState { goals, ..Default::default() }) }));
            sync::from_json(&self.receive().unwrap()["state"]).unwrap()
        }
    }

    const NO_RADIO: Radio = Radio { address: || None, let_phone_pair: |_| false, knock: |_| false, listen: |_| {} };

    fn server(limits: Limits) -> (tempfile::TempDir, Server) {
        static NEXT: AtomicU16 = AtomicU16::new(48100);
        let dir = tempfile::tempdir().unwrap();
        let store = Arc::new(Store::open(dir.path()).unwrap());
        store.update(|_| vec![goal("computer")]);
        let server = Server::start_with(store, dir.path(), NEXT.fetch_add(PORTS, SeqCst), limits, NO_RADIO, || {});
        (dir, server)
    }

    fn offer(server: &Server) -> (PairId, Key) {
        server.new_code().unwrap();
        let state = server.inner.state.lock().unwrap();
        let code = &state.offered.as_ref().unwrap().0;
        (code.id, code.key)
    }

    #[test]
    fn pairs_syncs_and_sends_changes_both_ways() {
        let (dir, server) = server(LIMITS);
        let (id, key) = offer(&server);
        let (mut phone, answer) = Phone::dial(&server, id, key).hello("d", 1);
        assert_eq!(answer.unwrap()["type"], "hello");
        let ids = |s: &SyncState| s.goals.iter().map(|g| g.id.clone()).collect::<Vec<_>>();
        assert_eq!(ids(&phone.sync(vec![goal("phone")])), ["phone", "computer"]);
        // The answer comes just before the time is noted.
        phone.send(json!({ "type": "ping" }));
        phone.receive();
        assert_eq!(server.status().phone.as_deref(), Some("Pixel"));
        assert!(server.status().connected && server.status().last_sync.is_some());

        let today = day("2026-10-12");
        server.inner.store.update(|goals| goal::toggle(goals, "phone", today, today, 5));
        let pushed = sync::from_json(&phone.receive().unwrap()["state"]).unwrap();
        assert!(pushed.goals[0].check_ins.contains(&today));
        phone.send(json!({ "type": "ping" }));
        assert_eq!(phone.receive().unwrap()["type"], "ping", "a change is not echoed back");

        // Still paired after a restart, and forgotten for good.
        let saved = Server::start_with(server.inner.store.clone(), dir.path(), 48900, LIMITS, NO_RADIO, || {});
        assert_eq!(saved.status().phone.as_deref(), Some("Pixel"));
        server.forget();
        assert_eq!(phone.receive().unwrap()["type"], "forget");
        assert!(!dir.path().join("phone.json").exists());
        assert!(Phone::dial(&server, id, key).hello("d", 1).1.is_none());
    }

    #[test]
    fn a_change_made_while_connecting_comes_after_the_greeting() {
        let (_dir, server) = server(LIMITS);
        let (id, key) = offer(&server);
        // Pairing waits here for the disk.
        let disk = server.inner.file.lock().unwrap();
        let mut phone = Phone::dial(&server, id, key);
        phone.send(json!({ "type": "hello", "v": 1, "name": "Pixel", "device": "d" }));
        thread::sleep(Duration::from_millis(150));
        server.inner.store.update(|_| vec![goal("new")]);
        thread::sleep(Duration::from_millis(150));
        drop(disk);
        assert_eq!(phone.receive().unwrap()["type"], "hello");
        assert_eq!(phone.sync(vec![]).goals, [goal("new")]);
    }

    #[test]
    fn pairing_that_cannot_be_saved_leaves_nothing_behind() {
        let (dir, server) = server(LIMITS);
        let (id, key) = offer(&server);
        // A folder in the way makes saving fail.
        fs::create_dir_all(dir.path().join("phone.json/x")).unwrap();
        assert!(Phone::dial(&server, id, key).hello("d", 1).1.is_none());
        assert_eq!(server.status(), Status { listening: true, ..Default::default() });
        fs::remove_dir_all(dir.path().join("phone.json")).unwrap();
        assert!(Phone::dial(&server, id, key).hello("d", 1).1.is_some(), "the same code still works");
    }

    #[test]
    fn a_code_works_for_one_phone_only() {
        let (_dir, server) = server(LIMITS);
        let (id, key) = offer(&server);
        assert!(Phone::dial(&server, id, key).hello("first", 1).1.is_some());
        assert!(Phone::dial(&server, id, key).hello("second", 1).1.is_none());
        assert!(Phone::dial(&server, id, key).hello("first", 1).1.is_some(), "the first may come back");
    }

    #[test]
    fn strangers_and_old_codes_get_no_answer() {
        let (_dir, server) = server(Limits { code: Duration::from_millis(50), ..LIMITS });
        let (id, key) = offer(&server);
        assert!(Phone::dial(&server, [9; 16], key).hello("d", 1).1.is_none());
        assert!(Phone::dial(&server, id, [9; 32]).hello("d", 1).1.is_none());
        thread::sleep(Duration::from_millis(60));
        assert!(!server.code_is_valid());
        assert!(Phone::dial(&server, id, key).hello("d", 1).1.is_none());
    }

    #[test]
    fn truncated_frame_changes_nothing() {
        let (_dir, server) = server(LIMITS);
        let (id, key) = offer(&server);
        let (mut phone, _) = Phone::dial(&server, id, key).hello("d", 1);
        let state = sync::to_json(&SyncState { goals: vec![goal("phone")], ..Default::default() });
        let frame = phone.frame(json!({ "type": "state", "state": state }));
        phone.stream.write_all(&frame[..frame.len() / 2]).unwrap();
        phone.stream.shutdown(Shutdown::Write).unwrap();
        assert!(phone.receive().is_none());
        assert_eq!(server.inner.store.goals().len(), 1);
        let (mut phone, _) = Phone::dial(&server, id, key).hello("d", 1);
        assert_eq!(phone.sync(vec![goal("phone")]).goals.len(), 2);
    }

    #[test]
    fn oversized_and_silent_connections_are_closed() {
        let quick = Duration::from_millis(150);
        let (_dir, server) = server(Limits { first_message: quick, silence: quick, ..LIMITS });
        let (id, key) = offer(&server);
        let started = Instant::now();
        let mut huge = Phone::dial(&server, id, key);
        huge.stream.write_all(&u32::MAX.to_be_bytes()).unwrap();
        assert!(huge.receive().is_none());
        assert!(Phone::dial(&server, id, key).receive().is_none(), "says nothing");
        let (mut phone, _) = Phone::dial(&server, id, key).hello("d", 1);
        assert!(phone.receive().is_none(), "goes quiet after pairing");
        assert!(started.elapsed() < Duration::from_secs(2));
    }

    #[test]
    fn a_newer_phone_is_told_and_not_paired() {
        let (_dir, server) = server(LIMITS);
        let (id, key) = offer(&server);
        let (_, answer) = Phone::dial(&server, id, key).hello("d", 2);
        assert_eq!(answer.unwrap()["v"], 1);
        assert_eq!(server.status(), Status { phone_is_newer: Some(true), listening: true, ..Default::default() });
    }

    #[test]
    fn a_search_is_answered_only_for_the_right_key() {
        let (_dir, server) = server(LIMITS);
        let (id, key) = offer(&server);
        let port = server.inner.state.lock().unwrap().port.unwrap();
        let socket = UdpSocket::bind((Ipv4Addr::LOCALHOST, 0)).unwrap();
        socket.set_read_timeout(Some(Duration::from_millis(300))).unwrap();
        let mut buffer = [0; 512];
        let mut ask = |key: &Key| {
            let body = seal(key, &id, TO_COMPUTER, random(), br#"{"type":"where"}"#);
            socket.send_to(&body, (Ipv4Addr::LOCALHOST, port)).unwrap();
            let length = socket.recv(&mut buffer).ok()?;
            serde_json::from_slice::<Value>(&open(key, TO_PHONE, &buffer[..length])?).ok()
        };
        assert_eq!(ask(&[9; 32]), None);
        assert_eq!(ask(&key).unwrap()["port"], port);
    }

    #[test]
    fn a_change_calls_the_phone_until_it_confirms() {
        static KNOCKS: AtomicUsize = AtomicUsize::new(0);
        fn knock(address: &str) -> bool {
            assert_eq!(address, "0A:1B:2C:3D:4E:5F");
            KNOCKS.fetch_add(1, SeqCst);
            false
        }
        let dir = tempfile::tempdir().unwrap();
        let store = Arc::new(Store::open(dir.path()).unwrap());
        let radio = Radio { address: || Some("AA:AA:AA:AA:AA:AA".into()), knock, ..NO_RADIO };
        let server = Server::start_with(store.clone(), dir.path(), 48950, LIMITS, radio, || {});
        let caller = server.inner.clone();
        thread::spawn(move || caller.call_phone());
        let quiet = || {
            thread::sleep(Duration::from_millis(150));
            KNOCKS.swap(0, SeqCst)
        };
        let (id, key) = offer(&server);

        let (mut phone, answer) = Phone::dial(&server, id, key).hello("d", 1);
        assert_eq!(answer.unwrap()["bluetooth"], "AA:AA:AA:AA:AA:AA");
        phone.sync(vec![]);
        store.update(|_| vec![goal("a")]);
        assert_eq!(quiet(), 0, "no Bluetooth address yet");
        assert!(!server.status().nearby);
        drop(phone);

        // The phone comes back over Bluetooth; here a normal connection stands in for it.
        let listener = TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).unwrap();
        let stream = TcpStream::connect(listener.local_addr().unwrap()).unwrap();
        server.inner.clone().welcome(listener.accept().unwrap().0, Some("0A:1B:2C:3D:4E:5F".into()));
        let (mut phone, _) = Phone { stream, id, key }.hello("d", 1);
        phone.send(json!({ "type": "state", "state": sync::to_json(&SyncState::default()) }));
        let n = phone.receive().unwrap()["n"].clone();
        phone.send(json!({ "type": "got", "n": n }));
        assert_eq!(quiet(), 0, "confirmed");
        assert!(server.status().nearby);
        drop(phone);
        thread::sleep(Duration::from_millis(50));

        store.update(|_| vec![]);
        assert_eq!(quiet(), 1, "called at once, then after a pause");
        store.update(|_| vec![goal("b")]);
        assert_eq!(quiet(), 1, "a new change starts over");
        let raw: Value = serde_json::from_slice(&fs::read(dir.path().join("phone.json")).unwrap()).unwrap();
        assert_eq!(raw["bluetooth"], "0A:1B:2C:3D:4E:5F");
    }

    #[test]
    fn calls_get_rarer() {
        let seconds = |reached| [1, 2, 5, 6, 40].map(|n| pause(n, reached).as_secs());
        assert_eq!(seconds(true), [6, 6, 6, 600, 600]);
        assert_eq!(seconds(false), [20, 40, 320, 600, 600]);
    }

    #[test]
    fn the_phone_can_ask_to_pair_over_bluetooth() {
        static QUESTION: Mutex<Option<Question>> = Mutex::new(None);
        fn let_phone_pair(ask: crate::bluetooth::Ask) -> bool {
            let question = Question::new(123456);
            *QUESTION.lock().unwrap() = Some(question.clone());
            ask(Some(question));
            true
        }
        let dir = tempfile::tempdir().unwrap();
        let store = Arc::new(Store::open(dir.path()).unwrap());
        let server = Server::start_with(store, dir.path(), 48970, LIMITS, Radio { let_phone_pair, ..NO_RADIO }, || {});
        let (id, key) = offer(&server);
        let (mut phone, _) = Phone::dial(&server, id, key).hello("d", 1);
        phone.send(json!({ "type": "bluetooth" }));
        assert_eq!(phone.receive().unwrap()["ready"], true);
        assert_eq!(server.status().number, Some(123456));
        server.answer_question(true);
        assert_eq!(server.status().number, None);
        assert!(QUESTION.lock().unwrap().is_some());
    }

    #[test]
    fn last_sync_in_words() {
        let ago = |minutes: i64| synced_text(Some(0), minutes * 60_000);
        assert_eq!([0, 5, 130, 1500, 4400].map(ago), ["Synced just now", "Synced 5 min ago", "Synced 2 h ago", "Synced yesterday", "Synced 3 days ago"]);
        assert_eq!(synced_text(None, 0), "Not synced yet");
    }
}
