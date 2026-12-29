//! Keeps the workflows, watches this computer for their moments and carries out their steps.

use std::{
    collections::HashMap,
    fs, io,
    path::{Path, PathBuf},
    process::{self, Stdio},
    sync::{
        atomic::{AtomicBool, Ordering::Relaxed},
        Arc, Mutex, OnceLock,
    },
    thread,
    time::Duration,
};

use crate::{
    copy, store,
    workflow::{self, Snapshot, Step, Workflow},
};

/// Only Linux has been built and tried.
pub const AVAILABLE: bool = cfg!(target_os = "linux");

const LOOK_EVERY: Duration = Duration::from_secs(3);
/// This long without touching the computer is a break.
const BREAK_MINUTES: i64 = 5;

/// OmniDot itself runs through XWayland, but what it opens should not.
static WAYLAND: OnceLock<Option<std::ffi::OsString>> = OnceLock::new();

pub fn remember_display() {
    let _ = WAYLAND.set(std::env::var_os("WAYLAND_DISPLAY"));
}

#[derive(Clone, Debug, PartialEq)]
pub struct App {
    pub id: String,
    pub name: String,
}

/// Natural voices: (name, Kokoro's name for it). The first is used until another is chosen.
pub const VOICES: [(&str, &str); 6] = [
    ("Heart", "af_heart"),
    ("Bella", "af_bella"),
    ("Michael", "am_michael"),
    ("Fenrir, deep", "am_fenrir"),
    ("Emma, British", "bf_emma"),
    ("George, British", "bm_george"),
];

type Callback = Box<dyn Fn() + Send + Sync>;

#[derive(Default)]
pub struct Flows {
    path: PathBuf,
    list: Mutex<Vec<Workflow>>,
    /// How the last run went, by workflow id.
    results: Mutex<HashMap<String, String>>,
    /// The workflows that are busy, each with a mark that asks it to stop.
    running: Mutex<HashMap<String, Arc<AtomicBool>>>,
    /// What went wrong last time, by workflow id.
    failed: Mutex<HashMap<String, String>>,
    /// Switches a timer still has to turn, by workflow id. Also in a file, for when the computer goes off before that.
    unfinished: Mutex<HashMap<String, Vec<Step>>>,
    /// Websites that did not answer last time.
    down: Mutex<Vec<String>>,
    latest: Mutex<Option<Snapshot>>,
    /// The natural voice in use, or empty.
    voice: Mutex<String>,
    /// Held while something is said, so that voices never overlap.
    speaking: Mutex<()>,
    trying: AtomicBool,
    show_checklist: OnceLock<Callback>,
    changed: OnceLock<Callback>,
}

impl Flows {
    pub fn open(dir: &Path) -> io::Result<Self> {
        let path = dir.join("workflows.json");
        let list = match fs::read(&path) {
            Err(e) if e.kind() == io::ErrorKind::NotFound => Vec::new(),
            Err(e) => return Err(e),
            Ok(raw) => match serde_json::from_slice(&raw) {
                Ok(list) => list,
                Err(_) => {
                    fs::rename(&path, dir.join(format!("workflows.corrupt-{}.json", chrono::Utc::now().timestamp_millis())))?;
                    Vec::new()
                }
            },
        };
        Ok(Self { path, list: Mutex::new(list), ..Default::default() })
    }

    pub fn list(&self) -> Vec<Workflow> {
        self.list.lock().unwrap().clone()
    }

    pub fn update(&self, f: impl FnOnce(&mut Vec<Workflow>)) -> io::Result<()> {
        let mut list = self.list.lock().unwrap();
        f(&mut list);
        store::replace(&self.path, &serde_json::to_vec_pretty(&*list)?)
    }

    pub fn result(&self, id: &str) -> Option<String> {
        self.results.lock().unwrap().get(id).cloned()
    }

    /// Runs the steps in the background, one after the other. `new_downloads` limits tidying to those files.
    pub fn run(self: &Arc<Self>, flow: Workflow, new_downloads: Option<Vec<String>>) {
        let stop = Arc::new(AtomicBool::new(false));
        {
            let mut running = self.running.lock().unwrap();
            if running.contains_key(&flow.id) {
                return;
            }
            running.insert(flow.id.clone(), stop.clone());
        }
        self.set_result(&flow.id, "Running...".into());
        let flows = self.clone();
        thread::spawn(move || {
            let mut problems = Vec::new();
            for (i, step) in flow.steps.iter().enumerate() {
                if let Step::Wait { minutes } = step {
                    flows.set_unfinished(&flow.id, flow.steps[i..].iter().filter(|s| s.is_switch()).cloned().collect());
                    flows.wait(&flow.id, *minutes, &stop);
                    continue;
                }
                // Switches after a timer still run, so stopping a Pomodoro turns notifications back on.
                if stop.load(Relaxed) && !step.is_switch() {
                    continue;
                }
                if let Err(e) = flows.act(&flow.name, step, new_downloads.as_deref()) {
                    problems.push(e);
                }
            }
            flows.set_unfinished(&flow.id, Vec::new());
            flows.running.lock().unwrap().remove(&flow.id);
            let at = chrono::Local::now().format("%H:%M");
            let problems = problems.join(". ");
            flows.set_result(&flow.id, if problems.is_empty() { format!("Ran at {at}") } else { problems.clone() });
            // Told once, not again every few minutes.
            let before = flows.failed.lock().unwrap().insert(flow.id, problems.clone()).unwrap_or_default();
            if !problems.is_empty() && problems != before {
                let _ = notify(&format!("{} did not work", flow.name), &problems);
            }
        });
    }

    fn set_unfinished(&self, id: &str, switches: Vec<Step>) {
        let mut unfinished = self.unfinished.lock().unwrap();
        let before = unfinished.remove(id);
        if before.as_ref().is_none_or(Vec::is_empty) && switches.is_empty() {
            return;
        }
        if !switches.is_empty() {
            unfinished.insert(id.into(), switches);
        }
        let saved = serde_json::to_vec(&*unfinished).map_err(Into::into).and_then(|raw| store::replace(&self.path.with_file_name("unfinished.json"), &raw));
        if let Err(e) = saved {
            eprintln!("omnidot-desktop: workflows: {e}");
        }
    }

    /// Switches that a timer did not get to, because OmniDot or the computer stopped before its end.
    fn take_unfinished(&self) -> Vec<Step> {
        let file = self.path.with_file_name("unfinished.json");
        let left: HashMap<String, Vec<Step>> = fs::read(&file).ok().and_then(|raw| serde_json::from_slice(&raw).ok()).unwrap_or_default();
        let _ = fs::remove_file(file);
        left.into_values().flatten().collect()
    }

    fn voice_dir(&self) -> PathBuf {
        self.path.with_file_name("voice")
    }

    /// The natural voices were installed with `install-voice.sh`.
    pub fn has_voices(&self) -> bool {
        ["model.onnx", "voices.bin", "env/bin/python"].iter().all(|f| self.voice_dir().join(f).exists())
    }

    pub fn set_voice(&self, voice: Option<String>) {
        *self.voice.lock().unwrap() = voice.unwrap_or_else(|| VOICES[0].1.into());
    }

    /// Says something in the background with the voice in use. While that goes on, only another voice is tried after it.
    pub fn try_voice(self: &Arc<Self>, done: impl FnOnce() + Send + 'static) {
        if self.trying.swap(true, Relaxed) {
            return;
        }
        let flows = self.clone();
        thread::spawn(move || {
            loop {
                let voice = flows.voice.lock().unwrap().clone();
                let _ = flows.say("Hi. This is how I sound. Ready when you are.");
                let now = flows.voice.lock().unwrap();
                if *now == voice {
                    flows.trying.store(false, Relaxed);
                    break;
                }
            }
            done();
        });
    }

    pub fn is_trying_voice(&self) -> bool {
        self.trying.load(Relaxed)
    }

    fn say(&self, text: &str) -> Result<(), String> {
        let _one_at_a_time = self.speaking.lock().unwrap();
        let voice = self.voice.lock().unwrap().clone();
        if !voice.is_empty() && self.has_voices() && self.say_naturally(&voice, text).is_ok() {
            return Ok(());
        }
        let mut simple = command("timeout", &["60", "spd-say", "--wait", "--rate", "-10", "--", text]);
        simple.status().ok().filter(|s| s.success()).map(drop).ok_or("Could not speak".into())
    }

    /// Sentences are kept as sound files, so one that was said before starts at once.
    fn say_naturally(&self, voice: &str, text: &str) -> Result<(), String> {
        use std::hash::{DefaultHasher, Hash, Hasher};
        let dir = self.voice_dir();
        let said = dir.join("said");
        fs::create_dir_all(&said).map_err(|e| e.to_string())?;
        let mut hash = DefaultHasher::new();
        (voice, text).hash(&mut hash);
        let file = said.join(format!("{:016x}.wav", hash.finish()));
        if !file.exists() {
            let month = Duration::from_secs(30 * 24 * 3600);
            for old in fs::read_dir(&said).into_iter().flatten().flatten() {
                if old.metadata().and_then(|m| m.modified()).is_ok_and(|t| t.elapsed().is_ok_and(|e| e > month)) {
                    let _ = fs::remove_file(old.path());
                }
            }
            let mut python = command("timeout", &["60"]);
            python.arg(dir.join("env/bin/python")).args(["-I", "-c", include_str!("speak.py")]).arg(&dir).arg(voice).arg(&file).arg(text);
            if !python.status().is_ok_and(|s| s.success()) {
                return Err("The voice did not work".into());
            }
        }
        let mut play = command("timeout", &["120", "pw-play"]);
        // 124: a very long text was cut off. The other voice should not start it again.
        play.arg(&file).status().ok().filter(|s| s.success() || s.code() == Some(124)).map(drop).ok_or("Could not play the voice".into())
    }

    pub fn is_running(&self, id: &str) -> bool {
        self.running.lock().unwrap().contains_key(id)
    }

    pub fn stop(&self, id: &str) {
        if let Some(stop) = self.running.lock().unwrap().get(id) {
            stop.store(true, Relaxed);
        }
    }

    fn wait(&self, id: &str, minutes: u16, stop: &AtomicBool) {
        // By the clock on the wall: other clocks stand still while the computer sleeps.
        let end = chrono::Local::now() + chrono::Duration::minutes(minutes.into());
        if !stop.load(Relaxed) {
            self.set_result(id, format!("Next step at {}", end.format("%H:%M")));
        }
        while !stop.load(Relaxed) && chrono::Local::now() < end {
            thread::sleep(Duration::from_millis(250));
        }
    }

    /// Only speaks up when the site goes down or comes back.
    fn check_site(&self, name: &str, url: &str) -> Result<(), String> {
        let link = workflow::links(url).into_iter().next().ok_or("That is not a website")?;
        let answers = || {
            let args = ["15", "curl", "-sS", "-L", "--max-time", "12", "-o", "/dev/null", "-w", "%{http_code}", "--", &link];
            let output = process::Command::new("timeout").args(args).stderr(Stdio::null()).output().map_err(|e| e.to_string())?;
            let code: u16 = String::from_utf8_lossy(&output.stdout).trim().parse().unwrap_or(0);
            Ok::<_, String>(output.status.success() && code < 500)
        };
        let mut up = answers()?;
        if !up {
            // One missed answer is not an outage, and neither is this computer being offline.
            thread::sleep(Duration::from_secs(3));
            up = answers()?;
            if !up && !link.starts_with("http://localhost") && offline() {
                return Ok(());
            }
        }
        let was_down = {
            let mut down = self.down.lock().unwrap();
            let was_down = down.contains(&link);
            down.retain(|d| *d != link);
            if !up {
                down.push(link.clone());
            }
            was_down
        };
        match (up, was_down) {
            (false, false) => notify(name, &format!("{link} is not answering")),
            (true, true) => notify(name, &format!("{link} is back")),
            _ => Ok(()),
        }
    }

    fn set_result(&self, id: &str, text: String) {
        self.results.lock().unwrap().insert(id.into(), text);
        if let Some(changed) = self.changed.get() {
            changed();
        }
    }

    fn act(&self, name: &str, step: &Step, new_downloads: Option<&[String]>) -> Result<(), String> {
        let onoff = |on: bool| if on { "1" } else { "0" };
        match step {
            Step::Apps { ids } => {
                let failed: Vec<&str> = ids.iter().filter(|id| launch("gtk-launch", &[id]).is_err()).map(String::as_str).collect();
                if failed.is_empty() { Ok(()) } else { Err(format!("Could not open {}", failed.join(", "))) }
            }
            Step::Links { text } => {
                for (i, link) in workflow::links(text).iter().enumerate() {
                    if i == 1 {
                        // A browser that is still starting would open a second window for the next link.
                        thread::sleep(Duration::from_secs(2));
                    }
                    launch("xdg-open", &[link]).map_err(|_| format!("Could not open {link}"))?;
                }
                Ok(())
            }
            Step::Notify { text } => notify(name, text),
            Step::Say { text } if in_a_call() => notify(name, text),
            Step::Say { text } => self.say(text),
            Step::Project { folder } => open_project(name, folder),
            Step::Checklist => {
                if let Some(show) = self.show_checklist.get() {
                    show();
                }
                Ok(())
            }
            Step::Brief => {
                let latest = self.latest.lock().unwrap().clone();
                let text = brief(&latest.ok_or("Not ready yet")?);
                notify(name, &text)?;
                if in_a_call() { Ok(()) } else { self.say(&text) }
            }
            Step::OpenWork => notify(name, &open_work()),
            Step::DoNotDisturb { on } => setting("org.gnome.desktop.notifications", "show-banners", if *on { "false" } else { "true" }),
            Step::DarkMode { on } => setting("org.gnome.desktop.interface", "color-scheme", if *on { "prefer-dark" } else { "default" }),
            Step::NightLight { on } => {
                setting("org.gnome.settings-daemon.plugins.color", "night-light-enabled", if *on { "true" } else { "false" })
            }
            Step::Sound { on } => finish("wpctl", &["set-mute", "@DEFAULT_AUDIO_SINK@", onoff(!on)]),
            Step::Microphone { on } => finish("wpctl", &["set-mute", "@DEFAULT_AUDIO_SOURCE@", onoff(!on)]),
            Step::PowerSaver { on } => finish("powerprofilesctl", &["set", if *on { "power-saver" } else { "balanced" }]),
            Step::BigFolders => notify(name, &big_folders()?),
            Step::PauseMusic => pause_music(),
            Step::Volume { percent } => finish("wpctl", &["set-volume", "@DEFAULT_AUDIO_SINK@", &format!("{percent}%")]),
            Step::CheckSite { url } => self.check_site(name, url),
            // Done by `run`, which can be stopped.
            Step::Wait { .. } => Ok(()),
            Step::LockScreen => {
                let screen = ["--user", "call", "org.gnome.ScreenSaver", "/org/gnome/ScreenSaver", "org.gnome.ScreenSaver", "Lock"];
                finish("busctl", &screen)
            }
            Step::TidyDownloads => {
                let dir = downloads_dir().ok_or("There is no Downloads folder")?;
                let moved = tidy(&dir, new_downloads).map_err(|e| format!("Could not tidy: {e}"))?;
                match &moved[..] {
                    [] => Ok(()),
                    [(file, folder)] => notify(name, &format!("{file} is in {folder}")),
                    many => notify(name, &format!("Sorted {} files into folders", many.len())),
                }
            }
            Step::Command { line } => launch("sh", &["-c", line]),
        }
    }

    /// Starts looking. `goals` gives (still open today, all of today's).
    #[cfg(target_os = "linux")]
    pub fn watch(
        self: &Arc<Self>,
        goals: impl Fn() -> (usize, usize) + Send + 'static,
        show_checklist: impl Fn() + Send + Sync + 'static,
        changed: impl Fn() + Send + Sync + 'static,
    ) {
        let _ = self.show_checklist.set(Box::new(show_checklist));
        let _ = self.changed.set(Box::new(changed));
        let flows = self.clone();
        let unfinished = self.take_unfinished();
        thread::spawn(move || {
            for step in unfinished {
                let _ = flows.act("OmniDot", &step, None);
            }
            let mut eyes = linux::Eyes::new();
            let mut old: Option<Snapshot> = None;
            loop {
                let new = eyes.look(old.as_ref(), goals());
                *flows.latest.lock().unwrap() = Some(new.clone());
                flows.run_due(old.as_ref(), &new);
                old = Some(new);
                thread::sleep(LOOK_EVERY);
            }
        });
    }

    #[cfg(target_os = "linux")]
    fn run_due(self: &Arc<Self>, old: Option<&Snapshot>, new: &Snapshot) {
        let due: Vec<Workflow> = self.list().into_iter().filter(|w| w.should_run(old, new)).collect();
        if due.is_empty() {
            return;
        }
        let at = new.now.format("%Y-%m-%dT%H:%M").to_string();
        // Written down first: a workflow that ends OmniDot must not run again when it comes back.
        let saved = self.update(|list| {
            for flow in list.iter_mut().filter(|w| due.iter().any(|d| d.id == w.id)) {
                flow.last_run = Some(at.clone());
            }
        });
        if let Err(e) = saved {
            eprintln!("omnidot-desktop: workflows: {e}");
        }
        for flow in due {
            let added = (flow.when == workflow::When::Download).then(|| {
                let before = old.map_or(&[][..], |o| &o.downloads);
                new.downloads.iter().filter(|d| !before.contains(d)).cloned().collect()
            });
            self.run(flow, added);
        }
    }
}

/// What the laptop says in the morning.
fn brief(now: &Snapshot) -> String {
    use chrono::Timelike;
    let hello = match now.now.hour() {
        5..12 => "Good morning",
        12..17 => "Good afternoon",
        _ => "Good evening",
    };
    let goals = match (now.goals_left, now.goals) {
        (_, 0) => String::new(),
        (0, _) => " Every goal is done.".into(),
        (1, _) => " One goal is waiting for you.".into(),
        (n, _) => format!(" {n} goals are waiting for you."),
    };
    let battery = match now.battery {
        Some((false, percent)) if percent < 40 => format!(" Battery is at {percent}%, so bring the charger."),
        _ => String::new(),
    };
    let (_, push) = copy::header(0, 1, now.now.date());
    format!("{hello}. It is {}.{goals}{battery} {push}.", now.now.format("%A, %-d %B"))
}

fn command(program: &str, args: &[&str]) -> process::Command {
    let mut command = process::Command::new(program);
    command.args(args).stdin(Stdio::null()).stdout(Stdio::null()).stderr(Stdio::null());
    if let Some(Some(display)) = WAYLAND.get() {
        command.env("WAYLAND_DISPLAY", display);
    }
    command
}

/// Runs something short to its end.
fn finish(program: &str, args: &[&str]) -> Result<(), String> {
    let all: Vec<&str> = ["10", program].into_iter().chain(args.iter().copied()).collect();
    match command("timeout", &all).status() {
        Ok(status) if status.success() => Ok(()),
        _ => Err(format!("{program} did not work")),
    }
}

/// Starts something that may keep running, also after OmniDot closes.
fn launch(program: &str, args: &[&str]) -> Result<(), String> {
    let own_scope = ["--user", "--scope", "--collect", "--quiet", "--", program];
    let all: Vec<&str> = own_scope.into_iter().chain(args.iter().copied()).collect();
    let mut child = command("systemd-run", &all).spawn().or_else(|_| command(program, args).spawn()).map_err(|e| e.to_string())?;
    for _ in 0..20 {
        match child.try_wait() {
            Ok(Some(status)) if status.success() => return Ok(()),
            Ok(Some(_)) => return Err(format!("{program} did not work")),
            _ => thread::sleep(Duration::from_millis(100)),
        }
    }
    thread::spawn(move || child.wait());
    Ok(())
}

fn notify(title: &str, text: &str) -> Result<(), String> {
    // The text may hold markup, so a commit message like "fix <b>" has to be escaped.
    let text = text.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;");
    finish("notify-send", &["--app-name=OmniDot", "--icon=omnidot-desktop", "--", title, &text])
}

/// Something is listening to the microphone, so talking now would be heard by others.
fn in_a_call() -> bool {
    let dirs = |dir: &Path, start: &str, end: &str| -> Vec<PathBuf> {
        let all = fs::read_dir(dir).into_iter().flatten().flatten();
        all.filter(|e| e.file_name().to_str().is_some_and(|n| n.starts_with(start) && n.ends_with(end))).map(|e| e.path()).collect()
    };
    let microphones = dirs(Path::new("/proc/asound"), "card", "").into_iter().flat_map(|card| dirs(&card, "pcm", "c"));
    let mut open = microphones.flat_map(|pcm| dirs(&pcm, "sub", ""));
    open.any(|sub| fs::read_to_string(sub.join("status")).is_ok_and(|t| t.contains("state: RUNNING")))
}

/// Only when the system is sure of it.
fn offline() -> bool {
    let output = process::Command::new("nmcli").args(["networking", "connectivity"]).output();
    output.is_ok_and(|o| ["none", "limited", "portal"].contains(&String::from_utf8_lossy(&o.stdout).trim()))
}

fn setting(schema: &str, key: &str, value: &str) -> Result<(), String> {
    finish("gsettings", &["set", schema, key, value])
}

fn pause_music() -> Result<(), String> {
    let output = process::Command::new("busctl").args(["--user", "--acquired", "--no-legend", "list"]).output().map_err(|e| e.to_string())?;
    let text = String::from_utf8_lossy(&output.stdout).into_owned();
    for player in text.lines().filter_map(|l| l.split_whitespace().next()).filter(|n| n.starts_with("org.mpris.MediaPlayer2.")) {
        // A player with nothing to pause refuses, which is fine.
        let _ = finish("busctl", &["--user", "call", player, "/org/mpris/MediaPlayer2", "org.mpris.MediaPlayer2.Player", "Pause"]);
    }
    Ok(())
}

/// The five biggest folders directly in the home folder.
fn big_folders() -> Result<String, String> {
    let home = directories::BaseDirs::new().ok_or("There is no home folder")?.home_dir().to_owned();
    let args = ["180", "nice", "du", "--one-file-system", "--max-depth=1", "--block-size=1M"];
    // `du` also reports failure when it may not read one folder, so only the text counts.
    let output = process::Command::new("timeout").args(args).arg(&home).stderr(Stdio::null()).output().map_err(|e| e.to_string())?;
    let text = String::from_utf8_lossy(&output.stdout);
    let sizes = text.lines().filter_map(|l| l.split_once('\t')).filter(|(_, path)| Path::new(path) != home);
    let mut sizes: Vec<(u64, &str)> = sizes.filter_map(|(size, path)| Some((size.parse().ok()?, path.rsplit('/').next()?))).collect();
    sizes.sort_by(|a, b| b.cmp(a));
    let lines: Vec<String> = sizes.iter().take(5).map(|(mb, name)| format!("{name}: {:.1} GB", *mb as f64 / 1024.0)).collect();
    if lines.is_empty() { Err("Could not measure your folders".into()) } else { Ok(lines.join("\n")) }
}

fn downloads_dir() -> Option<PathBuf> {
    static DIR: OnceLock<Option<PathBuf>> = OnceLock::new();
    DIR.get_or_init(|| {
        let dirs = directories::UserDirs::new()?;
        // Some systems point this at the home folder itself, which must never be tidied.
        dirs.download_dir().filter(|d| *d != dirs.home_dir()).map(Path::to_owned)
    })
    .clone()
}

/// Files in `dir` that no browser is still writing. Folders and links are left out.
fn finished_files(dir: &Path) -> io::Result<Vec<String>> {
    let mut files = Vec::new();
    for entry in fs::read_dir(dir)?.flatten() {
        let (Ok(name), Ok(kind)) = (entry.file_name().into_string(), entry.file_type()) else { continue };
        let unfinished = [".crdownload", ".part", ".tmp"].iter().any(|e| name.ends_with(e));
        // Firefox puts an empty file with the final name beside the one it is writing.
        let empty = entry.metadata().is_ok_and(|m| m.len() == 0) || dir.join(format!("{name}.part")).exists();
        if kind.is_file() && !name.starts_with('.') && !unfinished && !empty {
            files.push(name);
        }
    }
    files.sort();
    Ok(files)
}

/// Moves files into folders by type, never over another file. Returns each file with its folder.
fn tidy(dir: &Path, only: Option<&[String]>) -> io::Result<Vec<(String, &'static str)>> {
    let mut moved = Vec::new();
    for file in finished_files(dir)? {
        let Some(folder) = workflow::folder_for(&file).filter(|_| only.is_none_or(|o| o.contains(&file))) else { continue };
        let target = dir.join(folder);
        fs::create_dir_all(&target)?;
        let (stem, ending) = file.rsplit_once('.').expect("a file with a folder has an ending");
        let names = std::iter::once(file.clone()).chain((2..).map(|n| format!("{stem} ({n}).{ending}")));
        let free = names.map(|n| target.join(n)).find(|p| !p.exists()).expect("there is always a next number");
        fs::rename(dir.join(&file), free)?;
        moved.push((file, folder));
    }
    Ok(moved)
}

/// Projects touched this week with changes that are not committed or not pushed.
fn open_work() -> String {
    let Some(home) = directories::BaseDirs::new() else { return String::new() };
    let mut found = Vec::new();
    find_projects(home.home_dir(), 5, &mut found);
    let mut lines: Vec<String> = found.iter().filter_map(|p| project_state(p)).collect();
    lines.sort();
    match lines.len() {
        0 => "Everything is committed and pushed. Go home.".into(),
        1..=6 => lines.join("\n"),
        n => format!("{}\nand {} more", lines[..5].join("\n"), n - 5),
    }
}

/// The path in a `file://` address.
fn from_uri(uri: &str) -> Option<String> {
    let mut bytes = uri.strip_prefix("file://")?.bytes();
    let mut path = Vec::new();
    while let Some(b) = bytes.next() {
        path.push(if b == b'%' {
            let hex = [bytes.next()?, bytes.next()?];
            u8::from_str_radix(std::str::from_utf8(&hex).ok()?, 16).ok()?
        } else {
            b
        });
    }
    String::from_utf8(path).ok()
}

/// VS Code's own notes about its windows.
fn code_notes() -> Option<serde_json::Value> {
    let file = directories::BaseDirs::new()?.config_dir().join("Code/User/globalStorage/storage.json");
    serde_json::from_slice(&fs::read(file).ok()?).ok()
}

/// The folder or workspace of the window that was used last, then the other windows.
fn last_projects(notes: &serde_json::Value) -> Vec<String> {
    let state = &notes["windowsState"];
    let others = state["openedWindows"].as_array().into_iter().flatten();
    let windows = std::iter::once(&state["lastActiveWindow"]).chain(others);
    let place = |w: &serde_json::Value| from_uri(w["folder"].as_str().or(w["workspaceIdentifier"]["configURIPath"].as_str())?);
    windows.filter_map(place).collect()
}

/// Every project VS Code knows that still exists, the ones used last first.
pub fn projects() -> Vec<String> {
    let Some(notes) = code_notes() else { return Vec::new() };
    let mut all = last_projects(&notes);
    let known = notes["profileAssociations"]["workspaces"].as_object().into_iter().flatten();
    let mut known: Vec<String> = known.filter_map(|(uri, _)| from_uri(uri)).collect();
    known.sort_by_key(|p| p.rsplit('/').next().unwrap_or(p).to_lowercase());
    all.extend(known);
    let mut seen = std::collections::HashSet::new();
    all.retain(|p| seen.insert(p.clone()) && Path::new(p).exists());
    all
}

fn open_project(title: &str, folder: &str) -> Result<(), String> {
    let last = || last_projects(&code_notes()?).into_iter().find(|p| Path::new(p).exists());
    let folder = if folder.is_empty() { last().ok_or("VS Code has no last project")? } else { folder.to_owned() };
    if !Path::new(&folder).exists() {
        return Err(format!("{folder} is gone"));
    }
    launch("code", &[&folder]).map_err(|_| "Could not open VS Code")?;
    match left_off(Path::new(&folder)) {
        Some(text) => notify(title, &text),
        None => Ok(()),
    }
}

/// Where work stopped in a project: the branch, the last commit and what is not committed.
fn left_off(dir: &Path) -> Option<String> {
    let ask = |args: &[&str]| {
        let mut git = process::Command::new("timeout");
        git.args(["10", "git", "--no-optional-locks", "-c", "core.fsmonitor=false", "-C"]).arg(dir).args(args).stderr(Stdio::null());
        let output = git.output().ok().filter(|o| o.status.success())?;
        Some(String::from_utf8_lossy(&output.stdout).trim().to_owned())
    };
    let branch = ask(&["branch", "--show-current"])?;
    let commit = ask(&["log", "-1", "--format=%s (%cr)"])?;
    let changed = ask(&["status", "--porcelain"])?.lines().count();
    let open = if changed == 0 { "Nothing left uncommitted".into() } else { format!("{changed} not committed yet") };
    let branch = if branch.is_empty() { "no branch" } else { &branch };
    Some(format!("{} on {branch}\nLast: {commit}\n{open}", dir.file_name()?.to_string_lossy()))
}

fn find_projects(dir: &Path, depth: usize, found: &mut Vec<PathBuf>) {
    if dir.join(".git").is_dir() {
        let week = Duration::from_secs(7 * 24 * 3600);
        let touched = |file: &str| fs::metadata(dir.join(".git").join(file)).and_then(|m| m.modified()).ok();
        let recent = ["index", "logs/HEAD"].iter().filter_map(|f| touched(f)).any(|t| t.elapsed().is_ok_and(|e| e < week));
        if recent {
            found.push(dir.into());
        }
        return;
    }
    if depth == 0 {
        return;
    }
    for entry in fs::read_dir(dir).into_iter().flatten().flatten() {
        let name = entry.file_name();
        let skip = name.to_string_lossy().starts_with('.') || ["node_modules", "snap", "target", "build"].iter().any(|s| name == *s);
        if !skip && entry.file_type().is_ok_and(|t| t.is_dir()) {
            find_projects(&entry.path(), depth - 1, found);
        }
    }
}

fn project_state(dir: &Path) -> Option<String> {
    let mut git = process::Command::new("timeout");
    git.args(["10", "git", "--no-optional-locks", "-c", "core.fsmonitor=false", "-C"]).arg(dir).args(["status", "--porcelain", "--branch"]);
    let output = git.stderr(Stdio::null()).output().ok().filter(|o| o.status.success())?;
    let text = String::from_utf8_lossy(&output.stdout);
    let (branch, files) = text.split_once('\n').unwrap_or((&text, ""));
    let changed = files.lines().count();
    let ahead = branch.split_once("[ahead ").map_or(0, |(_, n)| n.chars().take_while(char::is_ascii_digit).collect::<String>().parse().unwrap_or(0));
    let what = match (changed, ahead) {
        (0, 0) => return None,
        (c, 0) => format!("{c} changed"),
        (0, a) => format!("{a} to push"),
        (c, a) => format!("{c} changed, {a} to push"),
    };
    Some(format!("{}: {what}", dir.file_name()?.to_string_lossy()))
}

/// Installed programs that show in the app menu, by name.
pub fn apps() -> Vec<App> {
    let home = std::env::var_os("XDG_DATA_HOME").map(PathBuf::from).or_else(|| Some(directories::BaseDirs::new()?.data_dir().into()));
    let shared = std::env::var("XDG_DATA_DIRS").unwrap_or_else(|_| "/usr/local/share:/usr/share".into());
    let dirs = home.into_iter().chain(shared.split(':').map(PathBuf::from)).map(|d| d.join("applications"));
    let mut apps: Vec<App> = Vec::new();
    let mut seen = std::collections::HashSet::new();
    for entry in dirs.flat_map(|d| fs::read_dir(d).into_iter().flatten().flatten()) {
        let Some(id) = entry.file_name().to_str().and_then(|n| n.strip_suffix(".desktop")).map(str::to_owned) else { continue };
        // The first folder wins, also when it hides the app.
        if seen.insert(id.clone()) {
            if let Some(name) = fs::read_to_string(entry.path()).ok().and_then(|t| app_name(&t)) {
                apps.push(App { id, name });
            }
        }
    }
    apps.sort_by_key(|a| a.name.to_lowercase());
    apps.dedup_by(|a, b| a.name == b.name);
    apps
}

fn app_name(entry: &str) -> Option<String> {
    let main = entry.split("\n[").next()?;
    let value = |key: &str| main.lines().find_map(|l| l.strip_prefix(key)?.trim_start().strip_prefix('=')).map(str::trim);
    let hidden = ["NoDisplay", "Hidden"].iter().any(|k| value(k) == Some("true"));
    (!hidden && value("Type") == Some("Application")).then(|| value("Name").map(Into::into))?
}

/// (in use now, every Wi-Fi this computer knows).
pub fn wifis() -> (Vec<String>, Vec<String>) {
    let ask = |extra: &[&str]| {
        let output = process::Command::new("nmcli").args(["-t", "-f", "TYPE,NAME", "connection", "show"]).args(extra).output();
        let text = output.map(|o| String::from_utf8_lossy(&o.stdout).into_owned()).unwrap_or_default();
        let names = text.lines().filter_map(|l| l.strip_prefix("802-11-wireless:"));
        let mut names: Vec<String> = names.map(|n| n.replace("\\:", ":").replace("\\\\", "\\")).collect();
        names.sort_by_key(|n| n.to_lowercase());
        names
    };
    (ask(&["--active"]), ask(&[]))
}

#[cfg(target_os = "linux")]
mod linux {
    use chrono::{Local, NaiveDateTime};
    use zbus::{
        blocking::{Connection, Proxy},
        zvariant::OwnedObjectPath,
    };

    use super::*;

    pub struct Eyes {
        system: Option<Connection>,
        session: Option<Connection>,
        /// When each Wi-Fi was last seen.
        wifi_seen: HashMap<String, NaiveDateTime>,
        /// Since when the computer is in use without a break.
        sitting_since: Option<NaiveDateTime>,
    }

    impl Eyes {
        pub fn new() -> Self {
            Self { system: Connection::system().ok(), session: Connection::session().ok(), wifi_seen: HashMap::new(), sitting_since: None }
        }

        /// What cannot be read stays as it was in `old`, so a hiccup is never taken for a change.
        pub fn look(&mut self, old: Option<&Snapshot>, (goals_left, goals): (usize, usize)) -> Snapshot {
            let now = Local::now().naive_local();
            let locked = self.locked().or(old.map(|o| o.locked)).unwrap_or(false);
            let away = locked || self.idle_minutes().unwrap_or(0) >= BREAK_MINUTES;
            let slept = old.is_some_and(|o| (now - o.now).num_minutes() >= BREAK_MINUTES);
            if away || slept {
                self.sitting_since = None;
            }
            let sitting = if away { 0 } else { (now - *self.sitting_since.get_or_insert(now)).num_minutes().clamp(0, 6000) as u16 };
            let dir = downloads_dir();
            let mut downloads =
                dir.as_deref().and_then(|d| finished_files(d).ok()).or(old.map(|o| o.downloads.clone())).unwrap_or_default();
            // A file that is only being changed is not a new download.
            let known = old.map_or(&[][..], |o| &o.downloads).iter();
            let still = known.filter(|f| !downloads.contains(f) && dir.as_ref().is_some_and(|d| d.join(f).exists()));
            let still: Vec<String> = still.cloned().collect();
            downloads.extend(still);
            let wifi = match self.wifi() {
                Some(names) => steady(&mut self.wifi_seen, names, now),
                None => old.map(|o| o.wifi.clone()).unwrap_or_default(),
            };
            Snapshot {
                now,
                wifi,
                locked,
                away,
                phone: phone(),
                sitting,
                battery: self.battery().or(old.and_then(|o| o.battery)),
                monitors: monitors(),
                drives: drives(),
                downloads,
                disk_used: disk_used().or(old.map(|o| o.disk_used)).unwrap_or(0),
                goals_left,
                goals,
            }
        }

        fn wifi(&self) -> Option<Vec<String>> {
            const NAME: &str = "org.freedesktop.NetworkManager";
            let bus = self.system.as_ref()?;
            let manager = Proxy::new(bus, NAME, "/org/freedesktop/NetworkManager", NAME).ok()?;
            let active: Vec<OwnedObjectPath> = manager.get_property("ActiveConnections").ok()?;
            let mut names = Vec::new();
            for path in active {
                let Ok(one) = Proxy::new(bus, NAME, path, "org.freedesktop.NetworkManager.Connection.Active") else { continue };
                let kind = one.get_property::<String>("Type");
                // 2: connected.
                if kind.is_ok_and(|t| t == "802-11-wireless") && one.get_property::<u32>("State").is_ok_and(|s| s == 2) {
                    names.extend(one.get_property::<String>("Id"));
                }
            }
            Some(names)
        }

        fn battery(&self) -> Option<(bool, u8)> {
            const NAME: &str = "org.freedesktop.UPower";
            let bus = self.system.as_ref()?;
            let power = Proxy::new(bus, NAME, "/org/freedesktop/UPower", NAME).ok()?;
            let device = Proxy::new(bus, NAME, "/org/freedesktop/UPower/devices/DisplayDevice", "org.freedesktop.UPower.Device").ok()?;
            if !device.get_property::<bool>("IsPresent").ok()? {
                return None;
            }
            let on_battery: bool = power.get_property("OnBattery").ok()?;
            Some((!on_battery, device.get_property::<f64>("Percentage").ok()?.round() as u8))
        }

        fn locked(&self) -> Option<bool> {
            let name = "org.gnome.ScreenSaver";
            Proxy::new(self.session.as_ref()?, name, "/org/gnome/ScreenSaver", name).ok()?.call("GetActive", &()).ok()
        }

        fn idle_minutes(&self) -> Option<i64> {
            let name = "org.gnome.Mutter.IdleMonitor";
            let monitor = Proxy::new(self.session.as_ref()?, name, "/org/gnome/Mutter/IdleMonitor/Core", name).ok()?;
            monitor.call::<_, _, u64>("GetIdletime", &()).ok().map(|ms| (ms / 60_000) as i64)
        }
    }

    /// A Wi-Fi that drops for a moment was not left.
    fn steady(seen: &mut HashMap<String, NaiveDateTime>, names: Vec<String>, now: NaiveDateTime) -> Vec<String> {
        seen.extend(names.into_iter().map(|n| (n, now)));
        seen.retain(|_, last| now - *last < chrono::Duration::seconds(45));
        seen.keys().cloned().collect()
    }

    #[test]
    fn a_short_wifi_drop_is_not_leaving() {
        let at = |s: &str| format!("2026-12-29T09:{s}").parse().unwrap();
        let mut seen = HashMap::new();
        assert_eq!(steady(&mut seen, vec!["Office".into()], at("00:00")), ["Office"]);
        assert_eq!(steady(&mut seen, vec![], at("00:30")), ["Office"]);
        assert!(steady(&mut seen, vec![], at("00:45")).is_empty());
    }

    fn monitors() -> usize {
        let screens = fs::read_dir("/sys/class/drm").into_iter().flatten().flatten();
        screens.filter(|s| fs::read_to_string(s.path().join("status")).is_ok_and(|t| t.trim() == "connected")).count()
    }

    /// The kind of connection that only an Android phone with USB debugging offers.
    fn phone() -> bool {
        let is = |dir: &Path, file: &str, value: &str| fs::read_to_string(dir.join(file)).is_ok_and(|t| t.trim() == value);
        let parts = fs::read_dir("/sys/bus/usb/devices").into_iter().flatten().flatten().map(|e| e.path());
        parts.into_iter().any(|p| is(&p, "bInterfaceClass", "ff") && is(&p, "bInterfaceSubClass", "42"))
    }

    fn drives() -> Vec<String> {
        let mounts = fs::read_to_string("/proc/mounts").unwrap_or_default();
        let places = mounts.lines().filter_map(|l| l.split(' ').nth(1));
        places.filter(|p| p.starts_with("/media/") || p.starts_with("/run/media/")).map(Into::into).collect()
    }

    fn disk_used() -> Option<u8> {
        let home = std::ffi::CString::new(std::env::var("HOME").ok()?).ok()?;
        let mut stat: libc::statvfs = unsafe { std::mem::zeroed() };
        if unsafe { libc::statvfs(home.as_ptr(), &mut stat) } != 0 {
            return None;
        }
        let used = stat.f_blocks - stat.f_bfree;
        // Like `df`: of what this user can fill, rounded up.
        (used * 100).div_ceil((used + stat.f_bavail).max(1)).try_into().ok()
    }

    /// Prints what the watcher sees on this computer: `cargo test looks_around -- --ignored --nocapture`.
    #[test]
    #[ignore = "depends on the computer it runs on"]
    fn looks_around() {
        let mut eyes = Eyes::new();
        let start = std::time::Instant::now();
        let mut seen = eyes.look(None, (1, 2));
        println!("took {:?}", start.elapsed());
        (seen.wifi, seen.downloads) = (vec![format!("{} connected", seen.wifi.len())], vec![format!("{} files", seen.downloads.len())]);
        println!("{seen:?}\n{} apps, {} known networks", apps().len(), wifis().1.len());
        println!("open work: {} lines, took {:?}", open_work().lines().count(), start.elapsed());
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn tidying_sorts_finished_files_and_overwrites_nothing() {
        let dir = tempfile::tempdir().unwrap();
        let write = |name: &str, text: &str| fs::write(dir.path().join(name), text).unwrap();
        fs::create_dir(dir.path().join("Documents")).unwrap();
        for (name, text) in [("Documents/a.pdf", "old"), ("a.pdf", "new"), ("b.png", "x"), ("c.zip", ""), ("c.zip.part", "x"), ("d.unknown", "x"), (".e.pdf", "x")] {
            write(name, text);
        }
        assert_eq!(tidy(dir.path(), Some(&["b.png".into()])).unwrap(), [("b.png".into(), "Images")]);
        assert_eq!(tidy(dir.path(), None).unwrap(), [("a.pdf".into(), "Documents")]);
        let read = |name: &str| fs::read_to_string(dir.path().join(name)).unwrap();
        assert_eq!((read("Documents/a.pdf"), read("Documents/a (2).pdf")), ("old".into(), "new".into()));
        for stays in ["c.zip", "c.zip.part", "d.unknown", ".e.pdf"] {
            assert!(dir.path().join(stays).exists(), "{stays}");
        }
    }

    #[test]
    fn open_work_lists_changes_and_unpushed_commits() {
        let dir = tempfile::tempdir().unwrap();
        let project = dir.path().join("shop");
        let git = |dir: &Path, args: &[&str]| {
            let ok = process::Command::new("git").current_dir(dir).args(["-c", "user.name=a", "-c", "user.email=a@b.c"]).args(args).output().unwrap();
            assert!(ok.status.success(), "{}", String::from_utf8_lossy(&ok.stderr));
        };
        git(dir.path(), &["init", "-q", "--bare", "server"]);
        git(dir.path(), &["clone", "-q", "server", "shop"]);
        git(&project, &["commit", "-q", "--allow-empty", "-m", "one"]);
        git(&project, &["push", "-q", "-u", "origin", "HEAD"]);
        let mut found = Vec::new();
        find_projects(dir.path(), 2, &mut found);
        assert_eq!(found, [project.clone()]);
        assert_eq!(project_state(&project), None);
        git(&project, &["commit", "-q", "--allow-empty", "-m", "two"]);
        fs::write(project.join("a"), "x").unwrap();
        assert_eq!(project_state(&project).unwrap(), "shop: 1 changed, 1 to push");
        let text = left_off(&project).unwrap();
        assert!(text.starts_with("shop on ") && text.contains("Last: two (") && text.ends_with("1 not committed yet"), "{text}");
    }

    #[test]
    fn stopping_ends_the_wait_and_a_second_start_is_ignored() {
        let dir = tempfile::tempdir().unwrap();
        let flows = Arc::new(Flows::open(dir.path()).unwrap());
        let mut flow = workflow::recipes("").remove(0).workflow;
        flow.id = "a".into();
        flow.steps = vec![Step::Wait { minutes: 60 }, Step::Notify { text: "must not show".into() }];
        flows.run(flow.clone(), None);
        flows.run(flow, None);
        assert!(flows.is_running("a"));
        flows.stop("a");
        for _ in 0..40 {
            thread::sleep(Duration::from_millis(50));
            if !flows.is_running("a") {
                return;
            }
        }
        panic!("still running");
    }

    #[test]
    fn a_switch_that_a_timer_did_not_reach_is_kept_for_the_next_start() {
        let dir = tempfile::tempdir().unwrap();
        let flows = Arc::new(Flows::open(dir.path()).unwrap());
        let back_on = Step::DoNotDisturb { on: false };
        flows.set_unfinished("a", vec![back_on.clone()]);
        let next_start = Flows::open(dir.path()).unwrap();
        assert_eq!(next_start.take_unfinished(), [back_on.clone()]);
        assert!(next_start.take_unfinished().is_empty(), "only once");
        flows.set_unfinished("a", vec![back_on]);
        flows.set_unfinished("a", vec![]);
        assert!(flows.take_unfinished().is_empty(), "it was reached");
    }

    #[test]
    fn the_last_project_comes_from_the_window_used_last() {
        let notes = serde_json::json!({ "windowsState": {
            "lastActiveWindow": { "folder": "file:///home/me/Learning%20Projects/shop" },
            "openedWindows": [{ "backupPath": "x" }, { "folder": "vscode-remote://ssh/x" }, { "workspaceIdentifier": { "configURIPath": "file:///w.code-workspace" } }],
        }});
        assert_eq!(last_projects(&notes), ["/home/me/Learning Projects/shop", "/w.code-workspace"]);
        assert!(last_projects(&serde_json::json!({})).is_empty());
        assert_eq!(from_uri("file:///a%2"), None);
    }

    #[test]
    fn hidden_programs_are_not_offered() {
        let entry = |extra: &str| format!("[Desktop Entry]\nType=Application\nName=Files\n{extra}[Desktop Action x]\nName=Other\n");
        assert_eq!(app_name(&entry("")).as_deref(), Some("Files"));
        assert_eq!(app_name(&entry("NoDisplay=true\n")), None);
    }

    #[test]
    fn workflows_survive_a_restart_and_a_broken_file_is_kept_aside() {
        let dir = tempfile::tempdir().unwrap();
        let flow = workflow::recipes("Office").remove(0).workflow;
        Flows::open(dir.path()).unwrap().update(|l| l.push(flow.clone())).unwrap();
        assert_eq!(Flows::open(dir.path()).unwrap().list(), [flow]);
        fs::write(dir.path().join("workflows.json"), "[{").unwrap();
        assert!(Flows::open(dir.path()).unwrap().list().is_empty());
        assert!(fs::read_dir(dir.path()).unwrap().flatten().any(|e| e.file_name().to_string_lossy().starts_with("workflows.corrupt-")));
    }

    #[test]
    fn the_briefing_is_a_sentence_to_say_aloud() {
        let now = Snapshot {
            now: "2026-12-29T08:00:00".parse().unwrap(),
            wifi: vec![],
            locked: false,
            away: false,
            phone: false,
            sitting: 0,
            battery: Some((false, 27)),
            monitors: 1,
            drives: vec![],
            downloads: vec![],
            disk_used: 0,
            goals_left: 7,
            goals: 7,
        };
        let start = "Good morning. It is Tuesday, 29 December. 7 goals are waiting for you. Battery is at 27%, so bring the charger. ";
        assert!(brief(&now).starts_with(start), "{}", brief(&now));
    }
}
