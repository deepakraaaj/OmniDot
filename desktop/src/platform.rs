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

/// The system settings the windows follow.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Look {
    pub dark: bool,
    pub reduced_motion: bool,
}

/// What a second launch can ask the running copy to do.
#[derive(Clone, Copy, Debug, PartialEq)]
#[repr(u8)]
pub enum Command {
    Show = 1,
    Hide,
    Pin,
    Unpin,
    /// Opens the goals window.
    Goals,
}

impl Command {
    fn from_byte(b: u8) -> Option<Self> {
        [Self::Show, Self::Hide, Self::Pin, Self::Unpin, Self::Goals].into_iter().find(|c| *c as u8 == b)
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
        fs,
        io::{self, BufRead, BufReader},
        path::Path,
        process,
        sync::{
            atomic::{AtomicBool, Ordering::Relaxed},
            Arc, Mutex,
        },
        thread::{self, JoinHandle},
        time::Duration,
    };

    use eframe::egui::{self, pos2, vec2, Rect};
    use raw_window_handle::{HasWindowHandle, RawWindowHandle};
    use x11rb::{
        connection::Connection,
        protocol::randr::{ConnectionExt as _, MonitorInfo},
        protocol::xproto::{
            AtomEnum, ClientMessageEvent, ConfigureWindowAux, ConnectionExt as _, EventMask, PropMode,
            UnmapNotifyEvent, UNMAP_NOTIFY_EVENT,
        },
        rust_connection::RustConnection,
        wrapper::ConnectionExt as _,
    };

    use super::{Layer, Look};
    use crate::ui::widget::{clamp_position, MARGIN};

    const INTERFACE: &str = "org.gnome.desktop.interface";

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
        drag: Option<JoinHandle<()>>,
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
        dragging: AtomicBool,
    }

    type Result<T> = std::result::Result<T, Box<dyn Error + Send + Sync>>;

    impl Window {
        pub fn new(cc: &eframe::CreationContext<'_>, saved: Option<(i32, i32)>, layer: Layer) -> Result<Self> {
            let id = match cc.window_handle()?.as_raw() {
                RawWindowHandle::Xlib(h) => h.window as u32,
                RawWindowHandle::Xcb(h) => h.window.get(),
                _ => return Err("OmniDot needs X11 or XWayland".into()),
            };
            let (conn, screen) = x11rb::connect(None)?;
            let root = conn.setup().roots[screen].root;
            let atoms = Atoms::new(&conn)?.reply()?;
            let state = Mutex::new(State { layer, hidden_at: None, drag: None });
            let window = Self { inner: Arc::new(Inner { conn, root, id, atoms, state, dragging: AtomicBool::new(false) }) };
            // GNOME hides everything except docks when it shows the desktop. A dock kept below acts as a widget.
            let dock = [atoms._NET_WM_WINDOW_TYPE_DOCK];
            let inner = &window.inner;
            inner.conn.change_property32(PropMode::REPLACE, id, atoms._NET_WM_WINDOW_TYPE, AtomEnum::ATOM, &dock)?;
            inner.write_states(layer)?;
            inner.move_to(inner.place(saved, cc.egui_ctx.pixels_per_point())?)?;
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

        /// Makes the window follow the pointer until `end_drag`: GNOME does not move docks itself. This runs on its own
        /// thread and draws nothing, because GNOME sometimes stalls for a second when a window moves and redraws at once.
        pub fn start_drag(&self, _ctx: &egui::Context) {
            let inner = self.inner.clone();
            inner.dragging.store(true, Relaxed);
            let follow = thread::spawn(move || report(inner.follow_pointer()));
            self.inner.state.lock().unwrap().drag = Some(follow);
        }

        /// Returns where the window ended up, in screen pixels.
        pub fn end_drag(&self, _ctx: &egui::Context) -> Option<(i32, i32)> {
            self.inner.dragging.store(false, Relaxed);
            let follow = self.inner.state.lock().unwrap().drag.take();
            let _ = follow?.join();
            self.inner.position().ok()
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

        fn follow_pointer(&self) -> Result<()> {
            let pointer = || -> Result<(i32, i32)> {
                let at = self.conn.query_pointer(self.root)?.reply()?;
                Ok((at.root_x.into(), at.root_y.into()))
            };
            let (start, corner) = (pointer()?, self.position()?);
            let mut last = start;
            while self.dragging.load(Relaxed) {
                let at = pointer()?;
                if at != last {
                    last = at;
                    self.move_to((corner.0 + at.0 - start.0, corner.1 + at.1 - start.1))?;
                }
                thread::sleep(Duration::from_millis(4));
            }
            Ok(())
        }

        /// Where to open: the saved position if it is still on a screen, or the top right below the top bar.
        fn place(&self, saved: Option<(i32, i32)>, scale: f32) -> Result<(i32, i32)> {
            let size = self.conn.get_geometry(self.id)?.reply()?;
            let size = vec2(size.width.into(), size.height.into());
            let monitors = self.conn.randr_get_monitors(self.root, true)?.reply()?.monitors;
            let screen = |m: &MonitorInfo| {
                Rect::from_min_size(pos2(m.x.into(), m.y.into()), vec2(m.width.into(), m.height.into()))
            };
            let screens: Vec<Rect> = monitors.iter().map(screen).collect();
            let main = monitors.iter().find(|m| m.primary).or(monitors.first()).map(screen);
            let position = match (saved, main) {
                (Some((x, y)), _) => pos2(x as f32, y as f32),
                (None, Some(main)) => main.right_top() + vec2(-size.x, 32.0 * scale),
                (None, None) => return Ok((0, 0)),
            };
            let position = clamp_position(position, size, MARGIN * scale, &screens);
            Ok((position.x.round() as i32, position.y.round() as i32))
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
        let output = process::Command::new("gsettings").args(["get", INTERFACE, key]).output().ok()?;
        Some(String::from_utf8_lossy(&output.stdout).trim().trim_matches('\'').to_owned())
    }

    fn read_look() -> Look {
        Look {
            dark: gnome_setting("color-scheme").as_deref() == Some("prefer-dark"),
            reduced_motion: gnome_setting("enable-animations").as_deref() == Some("false"),
        }
    }

    /// The system's look now; `changed` runs on a background thread whenever it changes.
    pub fn watch_look(changed: impl Fn(Look) + Send + 'static) -> Look {
        // `setpriv` ends the monitor together with this app, even when the app is killed.
        let monitor = process::Command::new("setpriv").args(["--pdeathsig", "TERM", "gsettings", "monitor", INTERFACE]).stdout(process::Stdio::piped()).spawn();
        let look = read_look();
        if let Ok(mut monitor) = monitor {
            thread::spawn(move || {
                let lines = BufReader::new(monitor.stdout.take().expect("piped")).lines();
                for line in lines.map_while(io::Result::ok) {
                    if line.starts_with("color-scheme") || line.starts_with("enable-animations") {
                        changed(read_look());
                    }
                }
                let _ = monitor.wait();
            });
        }
        look
    }

    pub fn set_start_at_login(on: bool) -> io::Result<()> {
        let base = directories::BaseDirs::new().ok_or(io::ErrorKind::NotFound)?;
        write_autostart(&base.config_dir().join("autostart/omnidot.desktop"), &std::env::current_exe()?, on)
    }

    fn write_autostart(file: &Path, program: &Path, on: bool) -> io::Result<()> {
        if !on {
            return match fs::remove_file(file) {
                Err(e) if e.kind() != io::ErrorKind::NotFound => Err(e),
                _ => Ok(()),
            };
        }
        let program = program.to_str().ok_or(io::ErrorKind::InvalidInput)?;
        // Linux adds this to the path when an update replaced the program while it was running.
        let program = program.strip_suffix(" (deleted)").unwrap_or(program);
        // Desktop Entry Specification: quote the program, escape these inside quotes, then escape backslashes again.
        let mut quoted = String::new();
        for c in program.chars() {
            match c {
                '"' | '`' | '$' | '\\' => quoted.extend(['\\', '\\', c]),
                '%' => quoted.push_str("%%"),
                _ => quoted.push(c),
            }
        }
        fs::create_dir_all(file.parent().expect("a file has a folder"))?;
        fs::write(file, format!("[Desktop Entry]\nType=Application\nName=OmniDot\nExec=\"{quoted}\"\nX-GNOME-Autostart-enabled=true\n"))
    }

    #[cfg(test)]
    mod tests {
        use super::*;

        #[test]
        fn autostart_works_after_an_update_replaced_the_running_program() {
            let dir = tempfile::tempdir().unwrap();
            let file = dir.path().join("omnidot.desktop");
            write_autostart(&file, Path::new("/home/me/omnidot (deleted)"), true).unwrap();
            assert!(fs::read_to_string(&file).unwrap().contains("Exec=\"/home/me/omnidot\"\n"));
        }

        #[test]
        fn autostart_handles_spaces_and_is_removed_again() {
            let dir = tempfile::tempdir().unwrap();
            let file = dir.path().join("autostart/omnidot.desktop");
            write_autostart(&file, Path::new("/home/me/Learning Projects/100%/omnidot"), true).unwrap();
            let text = fs::read_to_string(&file).unwrap();
            assert!(text.contains("\nExec=\"/home/me/Learning Projects/100%%/omnidot\"\n"), "{text}");
            write_autostart(&file, Path::new("/x"), false).unwrap();
            assert!(!file.exists());
            write_autostart(&file, Path::new("/x"), false).unwrap();
        }
    }
}

/// Windows. Written to the same interface but not yet run on a Windows computer.
#[cfg(not(target_os = "linux"))]
mod other {
    use std::{
        io, process,
        sync::{Arc, Mutex},
    };

    use eframe::egui::{self, ViewportCommand, WindowLevel};

    use super::{Layer, Look};

    #[derive(Clone)]
    pub struct Window(Arc<Mutex<Layer>>);

    impl Window {
        pub fn new(
            cc: &eframe::CreationContext<'_>,
            saved: Option<(i32, i32)>,
            layer: Layer,
        ) -> Result<Self, Box<dyn std::error::Error + Send + Sync>> {
            if let Some((x, y)) = saved {
                let position = egui::pos2(x as f32, y as f32) / cc.egui_ctx.pixels_per_point();
                cc.egui_ctx.send_viewport_cmd(ViewportCommand::OuterPosition(position));
            }
            Ok(Self(Arc::new(Mutex::new(layer))))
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

        pub fn start_drag(&self, ctx: &egui::Context) {
            ctx.send_viewport_cmd(ViewportCommand::StartDrag);
        }

        pub fn end_drag(&self, ctx: &egui::Context) -> Option<(i32, i32)> {
            let corner = ctx.input(|i| i.viewport().outer_rect)?.min * ctx.pixels_per_point();
            Some((corner.x.round() as i32, corner.y.round() as i32))
        }

        pub fn hide(&self, ctx: &egui::Context) {
            ctx.send_viewport_cmd(ViewportCommand::Visible(false));
        }

        pub fn show(&self, ctx: &egui::Context) {
            ctx.send_viewport_cmd(ViewportCommand::Visible(true));
        }
    }

    pub fn watch_look(_changed: impl Fn(Look) + Send + 'static) -> Look {
        Look { dark: true, reduced_motion: false }
    }

    pub fn set_start_at_login(on: bool) -> io::Result<()> {
        const KEY: &str = r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run";
        let mut command = process::Command::new("reg");
        if on {
            let program = format!("\"{}\"", std::env::current_exe()?.display());
            command.args(["add", KEY, "/v", "OmniDot", "/t", "REG_SZ", "/f", "/d", &program]);
        } else {
            command.args(["delete", KEY, "/v", "OmniDot", "/f"]);
        }
        command.status()?.success().then_some(()).ok_or_else(|| io::Error::other("Windows refused the change"))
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
