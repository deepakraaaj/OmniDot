//! Goals and settings on disk. Changes apply in memory at once; one background thread saves them.

use std::{
    fs::{self, File},
    io::{self, Write},
    path::{Path, PathBuf},
    sync::{Arc, Condvar, Mutex},
    thread::{self, JoinHandle},
    time::Duration,
};

use serde::{Deserialize, Serialize};

use crate::{codec, goal::Goal, platform::private_file};

const RETRY: Duration = Duration::from_secs(5);

#[derive(Clone, Debug, Default, Deserialize, PartialEq, Serialize)]
#[serde(default)]
pub struct Settings {
    pub x: Option<i32>,
    pub y: Option<i32>,
    pub pinned: bool,
    /// `None` until the user has been asked.
    pub start_at_login: Option<bool>,
}

struct State {
    goals: Arc<Vec<Goal>>,
    settings: Settings,
    /// Goes up with every change.
    version: u64,
    closing: bool,
}

struct Shared {
    state: Mutex<State>,
    changed: Condvar,
}

/// Dropping the store waits for the last save.
pub struct Store {
    shared: Arc<Shared>,
    writer: Option<JoinHandle<()>>,
}

impl Store {
    /// An unreadable goals file is set aside, never overwritten. Fails if the file is there but cannot be opened.
    pub fn open(dir: &Path) -> io::Result<Store> {
        fs::create_dir_all(dir)?;
        let goals = String::from_utf8(read(&dir.join("goals.json"))?).ok().filter(|raw| !codec::is_corrupt(raw));
        if goals.is_none() {
            let now = chrono::Utc::now().timestamp_millis();
            fs::rename(dir.join("goals.json"), dir.join(format!("goals.corrupt-{now}.json")))?;
        }
        let state = State {
            goals: Arc::new(codec::decode(&goals.unwrap_or_default())),
            settings: serde_json::from_slice(&read(&dir.join("settings.json"))?).unwrap_or_default(),
            version: 0,
            closing: false,
        };
        let shared = Arc::new(Shared { state: Mutex::new(state), changed: Condvar::new() });
        let (writer, dir) = (shared.clone(), dir.to_owned());
        let writer = Some(thread::spawn(move || writer.save_changes(dir)));
        Ok(Store { shared, writer })
    }

    pub fn goals(&self) -> Arc<Vec<Goal>> {
        self.shared.state.lock().unwrap().goals.clone()
    }

    pub fn update(&self, f: impl FnOnce(Vec<Goal>) -> Vec<Goal>) {
        self.change(|state| state.goals = Arc::new(f(state.goals.to_vec())));
    }

    /// Goes up with every change.
    pub fn version(&self) -> u64 {
        self.shared.state.lock().unwrap().version
    }

    pub fn settings(&self) -> Settings {
        self.shared.state.lock().unwrap().settings.clone()
    }

    pub fn update_settings(&self, f: impl FnOnce(&mut Settings)) {
        self.change(|state| f(&mut state.settings));
    }

    fn change(&self, f: impl FnOnce(&mut State)) {
        let mut state = self.shared.state.lock().unwrap();
        f(&mut state);
        state.version += 1;
        self.shared.changed.notify_all();
    }
}

impl Drop for Store {
    fn drop(&mut self) {
        if let Ok(mut state) = self.shared.state.lock() {
            state.closing = true;
        }
        self.shared.changed.notify_all();
        if let Some(writer) = self.writer.take() {
            let _ = writer.join();
        }
    }
}

impl Shared {
    fn save_changes(&self, dir: PathBuf) {
        let mut saved = 0;
        let mut state = self.state.lock().unwrap();
        loop {
            if state.version == saved {
                if state.closing {
                    return;
                }
                state = self.changed.wait(state).unwrap();
                continue;
            }
            let (version, goals, settings) = (state.version, state.goals.clone(), state.settings.clone());
            drop(state);
            let result = replace(&dir.join("goals.json"), codec::encode(&goals).as_bytes())
                .and_then(|()| replace(&dir.join("settings.json"), &serde_json::to_vec(&settings)?));
            state = self.state.lock().unwrap();
            match result {
                Ok(()) => saved = version,
                Err(e) => {
                    eprintln!("omnidot-desktop: could not save: {e}");
                    if state.closing {
                        return;
                    }
                    state = self.changed.wait_timeout(state, RETRY).unwrap().0;
                }
            }
        }
    }
}

/// A missing file reads as empty.
fn read(path: &Path) -> io::Result<Vec<u8>> {
    match fs::read(path) {
        Err(e) if e.kind() == io::ErrorKind::NotFound => Ok(Vec::new()),
        result => result,
    }
}

/// Writes beside the file and then swaps it in, so a power cut or full disk leaves the old content.
fn replace(path: &Path, content: &[u8]) -> io::Result<()> {
    let temporary = path.with_extension("json.tmp");
    let mut file = private_file(&temporary)?;
    file.set_len(0)?;
    file.write_all(content)?;
    file.sync_all()?;
    fs::rename(&temporary, path)?;
    if cfg!(unix) {
        File::open(path.parent().expect("a file has a folder"))?.sync_all()?;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use chrono::Days;

    use super::*;
    use crate::goal::{
        self,
        tests::{day, goal},
    };

    #[test]
    fn changes_survive_a_restart() {
        let dir = tempfile::tempdir().unwrap();
        let store = Store::open(dir.path()).unwrap();
        store.update(|goals| goal::upsert(goals, goal("a")));
        store.update_settings(|s| s.x = Some(-20));
        drop(store);
        let store = Store::open(dir.path()).unwrap();
        assert_eq!(*store.goals(), vec![goal("a")]);
        assert_eq!(store.settings(), Settings { x: Some(-20), ..Default::default() });
    }

    #[test]
    fn interrupted_save_keeps_previous() {
        let dir = tempfile::tempdir().unwrap();
        fs::write(dir.path().join("goals.json"), codec::encode(&[goal("a")])).unwrap();
        fs::write(dir.path().join("goals.json.tmp"), "[{\"id\":\"much longer than what replaces it").unwrap();
        let store = Store::open(dir.path()).unwrap();
        assert_eq!(*store.goals(), vec![goal("a")]);
        store.update(|_| vec![]);
        drop(store);
        assert_eq!(fs::read_to_string(dir.path().join("goals.json")).unwrap(), "[]");
    }

    #[test]
    fn corrupt_file_is_set_aside() {
        for bad in [&b"{broken"[..], &b"\xff\xfe"[..]] {
            let dir = tempfile::tempdir().unwrap();
            fs::write(dir.path().join("goals.json"), bad).unwrap();
            let store = Store::open(dir.path()).unwrap();
            store.update(|goals| goal::upsert(goals, goal("a")));
            drop(store);
            let names = fs::read_dir(dir.path()).unwrap().map(|e| e.unwrap().path());
            let aside: Vec<_> = names.filter(|p| p.to_string_lossy().contains("goals.corrupt-")).collect();
            assert_eq!(aside.len(), 1);
            assert_eq!(fs::read(&aside[0]).unwrap(), bad);
        }
    }

    #[test]
    fn rapid_updates_all_survive() {
        let dir = tempfile::tempdir().unwrap();
        let store = Store::open(dir.path()).unwrap();
        store.update(|_| vec![goal("a"), goal("b")]);
        let start = day("2026-10-01");
        thread::scope(|scope| {
            for id in ["a", "b"] {
                let store = &store;
                scope.spawn(move || {
                    for n in 0..100 {
                        let date = start + Days::new(n);
                        store.update(|goals| goal::toggle(goals, id, date, date, n as i64));
                    }
                });
            }
        });
        drop(store);
        let saved = Store::open(dir.path()).unwrap().goals();
        assert_eq!(saved.iter().map(|g| g.check_ins.len()).collect::<Vec<_>>(), [100, 100]);
    }

    #[cfg(unix)]
    #[test]
    fn files_are_private() {
        use std::os::unix::fs::PermissionsExt;
        let dir = tempfile::tempdir().unwrap();
        let store = Store::open(dir.path()).unwrap();
        store.update(|_| vec![goal("a")]);
        drop(store);
        let mode = fs::metadata(dir.path().join("goals.json")).unwrap().permissions().mode();
        assert_eq!(mode & 0o777, 0o600);
    }
}
