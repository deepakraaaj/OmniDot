use std::{
    fs::{self, File, OpenOptions, TryLockError},
    io::{self, Read, Write},
    net::{Ipv4Addr, TcpListener, TcpStream},
    path::Path,
    thread,
    time::Duration,
};

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Layer {
    /// Behind other windows, like a widget.
    Desktop,
    /// Above other windows.
    Pinned,
}

/// What a second launch can ask the running copy to do.
#[derive(Clone, Copy, Debug, PartialEq)]
#[repr(u8)]
pub enum Command {
    Show = 1,
    Hide,
    Pin,
    Unpin,
}

impl Command {
    fn from_byte(b: u8) -> Option<Self> {
        [Self::Show, Self::Hide, Self::Pin, Self::Unpin].into_iter().find(|c| *c as u8 == b)
    }
}

const TOKEN: usize = 16;

/// Held by the only running copy. The file lock ends with the process, even after a crash.
pub struct InstanceGuard {
    lock: File,
    listener: TcpListener,
    token: [u8; TOKEN],
}

/// Opens a file for writing that only this user can read. Existing content stays until overwritten.
pub fn private_file(path: &Path) -> io::Result<File> {
    let mut options = OpenOptions::new();
    options.write(true).create(true).truncate(false);
    #[cfg(unix)]
    std::os::unix::fs::OpenOptionsExt::mode(&mut options, 0o600);
    options.open(path)
}

/// Becomes the running copy, or passes `command` to the one already running and returns `None`.
pub fn acquire_or_signal(dir: &Path, command: Command) -> io::Result<Option<InstanceGuard>> {
    fs::create_dir_all(dir)?;
    let lock = private_file(&dir.join("instance.lock"))?;
    let address = dir.join("instance.address");
    match lock.try_lock() {
        Ok(()) => {
            let listener = TcpListener::bind((Ipv4Addr::LOCALHOST, 0))?;
            let mut token = [0; TOKEN];
            getrandom::fill(&mut token).map_err(|e| io::Error::other(e.to_string()))?;
            let mut content = listener.local_addr()?.port().to_be_bytes().to_vec();
            content.extend(token);
            // Same length every time, so writing over the old content replaces all of it.
            private_file(&address)?.write_all(&content)?;
            Ok(Some(InstanceGuard { lock, listener, token }))
        }
        Err(TryLockError::WouldBlock) => {
            // The other copy may have only just started and not be listening yet.
            let mut result = Ok(());
            for _ in 0..20 {
                result = signal(&address, command);
                if result.is_ok() {
                    break;
                }
                thread::sleep(Duration::from_millis(100));
            }
            result.map(|()| None)
        }
        Err(TryLockError::Error(e)) => Err(e),
    }
}

fn signal(address: &Path, command: Command) -> io::Result<()> {
    let content = fs::read(address)?;
    let Some((port, token)) = content.split_first_chunk::<2>() else {
        return Err(io::ErrorKind::InvalidData.into());
    };
    let mut stream = TcpStream::connect((Ipv4Addr::LOCALHOST, u16::from_be_bytes(*port)))?;
    stream.set_read_timeout(Some(Duration::from_secs(2)))?;
    stream.write_all(&[token, &[command as u8]].concat())?;
    stream.read_exact(&mut [0])
}

impl InstanceGuard {
    /// Runs `f` on a background thread for every command from a later launch.
    pub fn on_command(self, f: impl Fn(Command) + Send + 'static) {
        thread::spawn(move || {
            let _lock = self.lock;
            for mut stream in self.listener.incoming().flatten() {
                let mut message = [0; TOKEN + 1];
                let _ = stream.set_read_timeout(Some(Duration::from_secs(1)));
                if stream.read_exact(&mut message).is_ok() && message[..TOKEN] == self.token {
                    if let Some(command) = Command::from_byte(message[TOKEN]) {
                        f(command);
                        let _ = stream.write_all(&[1]);
                    }
                }
            }
        });
    }
}

#[cfg(target_os = "linux")]
pub use linux::*;
#[cfg(not(target_os = "linux"))]
pub use other::*;

#[cfg(target_os = "linux")]
mod linux {
    use std::{
        error::Error,
        process,
        sync::{Arc, Mutex},
    };

    use eframe::egui;
    use raw_window_handle::{HasWindowHandle, RawWindowHandle};
    use x11rb::{
        connection::Connection,
        protocol::randr::ConnectionExt as _,
        protocol::xproto::{
            AtomEnum, ClientMessageEvent, ConfigureWindowAux, ConnectionExt as _, EventMask, PropMode,
            UnmapNotifyEvent, UNMAP_NOTIFY_EVENT,
        },
        rust_connection::RustConnection,
        wrapper::ConnectionExt as _,
    };

    use super::Layer;

    x11rb::atom_manager! {
        Atoms: AtomsCookie {
            _NET_WM_STATE,
            _NET_WM_STATE_ABOVE,
            _NET_WM_STATE_BELOW,
            _NET_WM_STATE_STICKY,
            _NET_WM_STATE_SKIP_TASKBAR,
            _NET_WM_STATE_SKIP_PAGER,
            _NET_WM_WINDOW_TYPE,
            _NET_WM_WINDOW_TYPE_DOCK,
        }
    }

    struct State {
        layer: Layer,
        /// Where the window was when it was hidden; `None` while it is showing.
        hidden_at: Option<(i32, i32)>,
        /// From the window's corner to the pointer, while dragging.
        grip: (i32, i32),
    }

    /// The app's window, reached directly through X11 because egui does not wake a hidden window.
    #[derive(Clone)]
    pub struct Window {
        inner: Arc<Inner>,
    }

    struct Inner {
        conn: RustConnection,
        root: u32,
        id: u32,
        atoms: Atoms,
        state: Mutex<State>,
    }

    type Result<T> = std::result::Result<T, Box<dyn Error + Send + Sync>>;

    impl Window {
        pub fn new(cc: &eframe::CreationContext<'_>) -> Result<Self> {
            let id = match cc.window_handle()?.as_raw() {
                RawWindowHandle::Xlib(h) => h.window as u32,
                RawWindowHandle::Xcb(h) => h.window.get(),
                _ => return Err("OmniDot needs X11 or XWayland".into()),
            };
            let (conn, screen) = x11rb::connect(None)?;
            let root = conn.setup().roots[screen].root;
            let atoms = Atoms::new(&conn)?.reply()?;
            let state = Mutex::new(State { layer: Layer::Desktop, hidden_at: None, grip: (0, 0) });
            let window = Self { inner: Arc::new(Inner { conn, root, id, atoms, state }) };
            // GNOME hides everything except docks when it shows the desktop. A dock kept below acts as a widget.
            let dock = [atoms._NET_WM_WINDOW_TYPE_DOCK];
            let inner = &window.inner;
            inner.conn.change_property32(PropMode::REPLACE, id, atoms._NET_WM_WINDOW_TYPE, AtomEnum::ATOM, &dock)?;
            inner.write_states(Layer::Desktop)?;
            inner.move_to_corner()?;
            Ok(window)
        }

        pub fn apply_layer(&self, _ctx: &egui::Context, layer: Layer) {
            let mut state = self.inner.state.lock().unwrap();
            state.layer = layer;
            if state.hidden_at.is_none() {
                report(self.inner.send_states(layer));
            }
        }

        pub fn layer(&self) -> Layer {
            self.inner.state.lock().unwrap().layer
        }

        /// Follows the pointer; `start` is true on the first frame of a drag. GNOME does not move docks itself.
        pub fn drag(&self, ctx: &egui::Context, start: bool) {
            let mut state = self.inner.state.lock().unwrap();
            report(self.inner.follow_pointer(&mut state.grip, start));
            // The pointer stays still relative to the window, so nothing else would ask for the next frame.
            ctx.request_repaint();
        }

        pub fn hide(&self, _ctx: &egui::Context) {
            let mut state = self.inner.state.lock().unwrap();
            if state.hidden_at.is_none() {
                match self.inner.withdraw() {
                    Ok(position) => state.hidden_at = Some(position),
                    Err(e) => report(Err(e)),
                }
            }
        }

        pub fn show(&self, _ctx: &egui::Context) {
            let mut state = self.inner.state.lock().unwrap();
            if let Some(position) = state.hidden_at.take() {
                report(self.inner.map(state.layer, position));
            }
        }
    }

    fn report(result: Result<()>) {
        if let Err(e) = result {
            eprintln!("omnidot-desktop: window: {e}");
        }
    }

    impl Inner {
        fn states(&self, layer: Layer) -> [u32; 4] {
            let a = &self.atoms;
            let level = if layer == Layer::Pinned { a._NET_WM_STATE_ABOVE } else { a._NET_WM_STATE_BELOW };
            [level, a._NET_WM_STATE_STICKY, a._NET_WM_STATE_SKIP_TASKBAR, a._NET_WM_STATE_SKIP_PAGER]
        }

        /// For a window that is not showing: the window manager reads the property when it appears.
        fn write_states(&self, layer: Layer) -> Result<()> {
            let states = self.states(layer);
            self.conn.change_property32(PropMode::REPLACE, self.id, self.atoms._NET_WM_STATE, AtomEnum::ATOM, &states)?;
            self.conn.flush()?;
            Ok(())
        }

        /// For a window that is showing: the window manager must be asked.
        fn send_states(&self, layer: Layer) -> Result<()> {
            let other = if layer == Layer::Pinned { Layer::Desktop } else { Layer::Pinned };
            let [on, sticky, taskbar, pager] = self.states(layer);
            let mask = EventMask::SUBSTRUCTURE_REDIRECT | EventMask::SUBSTRUCTURE_NOTIFY;
            for data in [[0, self.states(other)[0], 0, 1, 0], [1, on, sticky, 1, 0], [1, taskbar, pager, 1, 0]] {
                let event = ClientMessageEvent::new(32, self.id, self.atoms._NET_WM_STATE, data);
                self.conn.send_event(false, self.root, mask, event)?;
            }
            self.conn.flush()?;
            Ok(())
        }

        fn position(&self) -> Result<(i32, i32)> {
            let at = self.conn.translate_coordinates(self.id, self.root, 0, 0)?.reply()?;
            Ok((at.dst_x.into(), at.dst_y.into()))
        }

        fn move_to(&self, (x, y): (i32, i32)) -> Result<()> {
            self.conn.configure_window(self.id, &ConfigureWindowAux::new().x(x).y(y))?;
            self.conn.flush()?;
            Ok(())
        }

        fn follow_pointer(&self, grip: &mut (i32, i32), start: bool) -> Result<()> {
            let pointer = self.conn.query_pointer(self.root)?.reply()?;
            let (x, y) = (i32::from(pointer.root_x), i32::from(pointer.root_y));
            if start {
                let at = self.position()?;
                *grip = (x - at.0, y - at.1);
            }
            self.move_to((x - grip.0, y - grip.1))
        }

        /// The top right of the main screen, clear of the top bar.
        fn move_to_corner(&self) -> Result<()> {
            let width = i32::from(self.conn.get_geometry(self.id)?.reply()?.width);
            let monitors = self.conn.randr_get_monitors(self.root, true)?.reply()?.monitors;
            match monitors.iter().find(|m| m.primary).or(monitors.first()) {
                Some(m) => self.move_to((i32::from(m.x) + i32::from(m.width) - width, i32::from(m.y) + 32)),
                None => Ok(()),
            }
        }

        fn withdraw(&self) -> Result<(i32, i32)> {
            let at = self.position()?;
            self.conn.unmap_window(self.id)?;
            // ICCCM 4.1.4: tells the window manager this is a withdrawal, not a minimise.
            let event = UnmapNotifyEvent {
                response_type: UNMAP_NOTIFY_EVENT,
                sequence: 0,
                event: self.root,
                window: self.id,
                from_configure: false,
            };
            let mask = EventMask::SUBSTRUCTURE_REDIRECT | EventMask::SUBSTRUCTURE_NOTIFY;
            self.conn.send_event(false, self.root, mask, event)?;
            self.conn.flush()?;
            Ok(at)
        }

        fn map(&self, layer: Layer, position: (i32, i32)) -> Result<()> {
            self.write_states(layer)?;
            self.conn.map_window(self.id)?;
            self.move_to(position)?;
            self.send_states(layer)
        }
    }

    fn gnome_setting(key: &str) -> Option<String> {
        let output = process::Command::new("gsettings").args(["get", "org.gnome.desktop.interface", key]).output().ok()?;
        Some(String::from_utf8_lossy(&output.stdout).trim().trim_matches('\'').to_owned())
    }

    pub fn prefers_dark() -> bool {
        gnome_setting("color-scheme").as_deref() == Some("prefer-dark")
    }

    pub fn reduced_motion() -> bool {
        gnome_setting("enable-animations").as_deref() == Some("false")
    }
}

/// Windows. Written to the same interface but not yet run on a Windows computer.
#[cfg(not(target_os = "linux"))]
mod other {
    use std::sync::{Arc, Mutex};

    use eframe::egui::{self, ViewportCommand, WindowLevel};

    use super::Layer;

    #[derive(Clone)]
    pub struct Window(Arc<Mutex<Layer>>);

    impl Window {
        pub fn new(_cc: &eframe::CreationContext<'_>) -> Result<Self, Box<dyn std::error::Error + Send + Sync>> {
            Ok(Self(Arc::new(Mutex::new(Layer::Desktop))))
        }

        pub fn layer(&self) -> Layer {
            *self.0.lock().unwrap()
        }

        pub fn apply_layer(&self, ctx: &egui::Context, layer: Layer) {
            *self.0.lock().unwrap() = layer;
            ctx.send_viewport_cmd(ViewportCommand::WindowLevel(match layer {
                Layer::Desktop => WindowLevel::AlwaysOnBottom,
                Layer::Pinned => WindowLevel::AlwaysOnTop,
            }));
        }

        pub fn drag(&self, ctx: &egui::Context, start: bool) {
            if start {
                ctx.send_viewport_cmd(ViewportCommand::StartDrag);
            }
        }

        pub fn hide(&self, ctx: &egui::Context) {
            ctx.send_viewport_cmd(ViewportCommand::Visible(false));
        }

        pub fn show(&self, ctx: &egui::Context) {
            ctx.send_viewport_cmd(ViewportCommand::Visible(true));
        }
    }

    pub fn prefers_dark() -> bool {
        true
    }

    pub fn reduced_motion() -> bool {
        false
    }
}

#[cfg(test)]
mod tests {
    use std::sync::mpsc::channel;

    use super::*;

    #[test]
    fn second_launch_reaches_the_first_and_does_not_start() {
        let dir = tempfile::tempdir().unwrap();
        let first = acquire_or_signal(dir.path(), Command::Show).unwrap().unwrap();
        let (tx, rx) = channel();
        first.on_command(move |c| tx.send(c).unwrap());
        assert!(acquire_or_signal(dir.path(), Command::Hide).unwrap().is_none());
        assert_eq!(rx.recv_timeout(Duration::from_secs(1)), Ok(Command::Hide));
    }

    #[test]
    fn a_wrong_token_is_ignored() {
        let dir = tempfile::tempdir().unwrap();
        let first = acquire_or_signal(dir.path(), Command::Show).unwrap().unwrap();
        let port = first.listener.local_addr().unwrap().port();
        let (tx, rx) = channel();
        first.on_command(move |c| tx.send(c).unwrap());
        let mut stream = TcpStream::connect((Ipv4Addr::LOCALHOST, port)).unwrap();
        stream.write_all(&[0; TOKEN + 1]).unwrap();
        assert!(stream.read_exact(&mut [0]).is_err());
        assert!(rx.try_recv().is_err());
    }

    #[test]
    fn files_left_by_a_crash_do_not_block_a_launch() {
        let dir = tempfile::tempdir().unwrap();
        drop(acquire_or_signal(dir.path(), Command::Show).unwrap().unwrap());
        assert!(acquire_or_signal(dir.path(), Command::Show).unwrap().is_some());
    }
}
