//! Workflows: when something happens on this computer, do these steps. This file only decides; `system.rs` looks and acts.

use chrono::{Datelike, Duration, NaiveDate, NaiveDateTime, Timelike, Weekday};
use serde::{Deserialize, Serialize};

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum When {
    /// Only when "Run" is pressed.
    Button,
    WifiJoined { name: String },
    WifiLeft { name: String },
    Unlock,
    Lock,
    /// Minutes after midnight.
    Time { at: u16 },
    /// Again and again.
    Every { minutes: u16 },
    /// Back at the computer after at least five minutes away.
    Back,
    /// An Android phone with USB debugging.
    Phone,
    /// At the computer this long without a break, and again after the same time.
    Sitting { minutes: u16 },
    PluggedIn,
    Unplugged,
    BatteryBelow { percent: u8 },
    BatteryAbove { percent: u8 },
    Monitor,
    Drive,
    Download,
    DiskFull { percent: u8 },
    GoalsDone,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum Step {
    /// Names of .desktop files, without the ending.
    Apps { ids: Vec<String> },
    /// One address per line.
    Links { text: String },
    /// A folder to open in VS Code; empty for the one used last.
    Project { folder: String },
    Notify { text: String },
    Say { text: String },
    /// Brings the checklist to the front for a moment.
    Checklist,
    Brief,
    OpenWork,
    DoNotDisturb { on: bool },
    DarkMode { on: bool },
    NightLight { on: bool },
    Sound { on: bool },
    Microphone { on: bool },
    PowerSaver { on: bool },
    TidyDownloads,
    BigFolders,
    PauseMusic,
    Volume { percent: u8 },
    /// Waits before the next step.
    Wait { minutes: u16 },
    /// Tells when it stops answering, and when it is back.
    CheckSite { url: String },
    LockScreen,
    Command { line: String },
}

impl Step {
    /// Opens nothing, so it can be left out.
    pub fn is_empty(&self) -> bool {
        match self {
            Step::Apps { ids } => ids.is_empty(),
            Step::Links { text } => links(text).is_empty(),
            _ => false,
        }
    }

    /// Changes a setting that stays changed until something changes it back.
    pub fn is_switch(&self) -> bool {
        use Step::*;
        matches!(self, DoNotDisturb { .. } | DarkMode { .. } | NightLight { .. } | Sound { .. } | Microphone { .. } | PowerSaver { .. })
    }
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Workflow {
    pub id: String,
    pub name: String,
    pub on: bool,
    pub when: When,
    #[serde(default)]
    pub weekdays: bool,
    /// Only on this day: 0 is Monday, 7 the whole weekend.
    #[serde(default)]
    pub day: Option<u8>,
    #[serde(default)]
    pub once_a_day: bool,
    /// Not before this many minutes after midnight.
    #[serde(default)]
    pub after: Option<u16>,
    /// Only before this many minutes after midnight. Only ready-made workflows set it.
    #[serde(default)]
    pub before: Option<u16>,
    #[serde(default)]
    pub goals_left: bool,
    pub steps: Vec<Step>,
    /// When it last ran by itself, as "2026-12-29T09:00".
    #[serde(default)]
    pub last_run: Option<String>,
}

/// What the computer looks like at one moment.
#[derive(Clone, Debug, PartialEq)]
pub struct Snapshot {
    pub now: NaiveDateTime,
    pub wifi: Vec<String>,
    pub locked: bool,
    /// Locked, or not touched for five minutes.
    pub away: bool,
    pub phone: bool,
    /// Whole minutes at the computer since the last break.
    pub sitting: u16,
    /// Plugged in, and the charge; `None` without a battery.
    pub battery: Option<(bool, u8)>,
    pub monitors: usize,
    pub drives: Vec<String>,
    pub downloads: Vec<String>,
    pub disk_used: u8,
    pub goals_left: usize,
    pub goals: usize,
}

/// A time that passed while the computer slept still counts for this long.
const LATE: Duration = Duration::minutes(30);

pub fn clock(minutes: u16) -> String {
    format!("{:02}:{:02}", minutes / 60, minutes % 60)
}

/// "9:30", "0930" or "9" as minutes after midnight.
pub fn parse_clock(text: &str) -> Option<u16> {
    let text = text.trim();
    let (h, m) = match text.split_once([':', '.']) {
        Some(parts) => parts,
        None if text.len() >= 3 && text.is_ascii() => text.split_at(text.len() - 2),
        None => (text, "0"),
    };
    let (h, m): (u16, u16) = (h.parse().ok()?, m.parse().ok()?);
    (h < 24 && m < 60).then_some(h * 60 + m)
}

impl When {
    fn happened(&self, old: &Snapshot, new: &Snapshot) -> bool {
        let added = |old: &[String], new: &[String]| new.iter().any(|n| !old.contains(n));
        let charge = |s: &Snapshot| s.battery.map(|b| b.1);
        let plugged = |s: &Snapshot| s.battery.map(|b| b.0);
        match self {
            When::Button => false,
            When::WifiJoined { name } => !old.wifi.contains(name) && new.wifi.contains(name),
            When::WifiLeft { name } => old.wifi.contains(name) && !new.wifi.contains(name),
            When::Unlock => old.locked && !new.locked,
            When::Lock => !old.locked && new.locked,
            When::Time { at } => [old.now.date(), new.now.date()].iter().any(|day| {
                let due = day.and_hms_opt(u32::from(at / 60), u32::from(at % 60), 0).expect("a time of day");
                old.now < due && due <= new.now && new.now - due < LATE
            }),
            When::Every { minutes } => {
                let turn = |s: &Snapshot| s.now.and_utc().timestamp() / 60 / i64::from((*minutes).max(1));
                turn(new) > turn(old)
            }
            When::Back => old.away && !new.away,
            When::Phone => !old.phone && new.phone,
            When::Sitting { minutes } => new.sitting / (*minutes).max(1) > old.sitting / (*minutes).max(1),
            When::PluggedIn => plugged(old) == Some(false) && plugged(new) == Some(true),
            When::Unplugged => plugged(old) == Some(true) && plugged(new) == Some(false),
            When::BatteryBelow { percent } => {
                // Also when the charger comes out of a battery that is already low.
                let low = |s: &Snapshot| s.battery.is_some_and(|(plugged, charge)| !plugged && charge < *percent);
                old.battery.is_some() && !low(old) && low(new)
            }
            When::BatteryAbove { percent } => {
                plugged(new) == Some(true) && charge(old).is_some_and(|c| c < *percent) && charge(new) >= Some(*percent)
            }
            When::Monitor => new.monitors > old.monitors,
            When::Drive => added(&old.drives, &new.drives),
            When::Download => added(&old.downloads, &new.downloads),
            When::DiskFull { percent } => old.disk_used < *percent && new.disk_used >= *percent,
            When::GoalsDone => new.goals > 0 && old.goals_left > 0 && new.goals_left == 0,
        }
    }

    /// Already the case when OmniDot starts, like a Wi-Fi that was joined during login.
    fn holds(&self, now: &Snapshot) -> bool {
        match self {
            When::WifiJoined { name } => now.wifi.contains(name),
            When::Unlock => !now.locked,
            When::BatteryBelow { percent } => now.battery.is_some_and(|(plugged, charge)| !plugged && charge < *percent),
            When::DiskFull { percent } => now.disk_used >= *percent,
            When::Time { at } => {
                let late = now.now - now.now.date().and_time(chrono::NaiveTime::MIN) - Duration::minutes((*at).into());
                (Duration::zero()..LATE).contains(&late)
            }
            _ => false,
        }
    }

    pub fn text(&self) -> String {
        match self {
            When::Button => "When I press Run".into(),
            When::WifiJoined { name } => format!("When I join {}", if name.is_empty() { "a Wi-Fi" } else { name }),
            When::WifiLeft { name } => format!("When I leave {}", if name.is_empty() { "a Wi-Fi" } else { name }),
            When::Unlock => "When I unlock the laptop".into(),
            When::Lock => "When I lock the laptop".into(),
            When::Time { at } => format!("At {}", clock(*at)),
            When::Every { minutes } => format!("Every {minutes} minutes"),
            When::Back => "When I come back from a break".into(),
            When::Phone => "When I plug in my phone".into(),
            When::Sitting { minutes } => format!("After {minutes} minutes without a break"),
            When::PluggedIn => "When the charger goes in".into(),
            When::Unplugged => "When the charger comes out".into(),
            When::BatteryBelow { percent } => format!("When the battery drops below {percent}%"),
            When::BatteryAbove { percent } => format!("When charging reaches {percent}%"),
            When::Monitor => "When I plug in a monitor".into(),
            When::Drive => "When I plug in a USB drive".into(),
            When::Download => "When a download finishes".into(),
            When::DiskFull { percent } => format!("When the disk is {percent}% full"),
            When::GoalsDone => "When every goal is done".into(),
        }
    }
}

impl Workflow {
    pub fn ran_on(&self, day: NaiveDate) -> bool {
        self.last_run.as_deref().is_some_and(|t| t.starts_with(&day.to_string()))
    }

    /// `old` is `None` right after OmniDot starts.
    pub fn should_run(&self, old: Option<&Snapshot>, new: &Snapshot) -> bool {
        let today = new.now.date();
        let happened = match old {
            Some(old) => self.when.happened(old, new),
            // Without "once a day", restarting OmniDot would open everything again.
            None => {
                let once = self.once_a_day || !matches!(self.when, When::WifiJoined { .. } | When::Unlock);
                once && !self.ran_on(today) && self.when.holds(new)
            }
        };
        self.on
            && happened
            && self.day.is_none_or(|day| match day {
                7 => today.weekday().num_days_from_monday() >= 5,
                day => today.weekday().num_days_from_monday() == u32::from(day),
            })
            && !(self.weekdays && matches!(today.weekday(), Weekday::Sat | Weekday::Sun))
            && !(self.once_a_day && self.ran_on(today))
            && self.after.is_none_or(|after| new.now.hour() * 60 + new.now.minute() >= after.into())
            && self.before.is_none_or(|before| new.now.hour() * 60 + new.now.minute() < before.into())
            && !(self.goals_left && new.goals_left == 0)
    }

    /// What still has to be filled in before it can be saved.
    pub fn missing(&self) -> Option<&'static str> {
        if let When::WifiJoined { name } | When::WifiLeft { name } = &self.when {
            if name.is_empty() {
                return Some("Pick a Wi-Fi");
            }
        }
        if self.name.trim().is_empty() {
            return Some("Give it a name");
        }
        if self.steps.is_empty() {
            return Some("Add something to do");
        }
        if self.steps.iter().all(Step::is_empty) {
            let apps = self.steps.iter().any(|s| matches!(s, Step::Apps { .. }));
            return Some(if apps { "Pick an app to open" } else { "Paste a link to open" });
        }
        self.steps.iter().find_map(|step| match step {
            Step::Notify { text } | Step::Say { text } if text.trim().is_empty() => Some("Write what to tell you"),
            Step::Links { text } if !text.trim().is_empty() && links(text).is_empty() => Some("Write links like github.com"),
            Step::CheckSite { url } if links(url).is_empty() => Some("Write the website to watch"),
            Step::Command { line } if line.trim().is_empty() => Some("Write the command"),
            _ => None,
        })
    }
}

/// The web addresses in `text`, one per line or separated by spaces. Anything else is left out.
pub fn links(text: &str) -> Vec<String> {
    let full = |word: &str| match word.split_once("://") {
        Some((scheme, rest)) if ["http", "https"].iter().any(|s| scheme.eq_ignore_ascii_case(s)) && !rest.is_empty() => Some(word.to_owned()),
        None if word.contains('.') || word.starts_with("localhost") => {
            let scheme = if word.starts_with("localhost") { "http" } else { "https" };
            Some(format!("{scheme}://{word}"))
        }
        _ => None,
    };
    text.split_whitespace().filter_map(full).collect()
}

pub struct Recipe {
    pub category: &'static str,
    pub about: &'static str,
    pub workflow: Workflow,
}

pub const CATEGORIES: [&str; 10] = ["Work", "Coding", "Meetings", "Focus", "Health", "Laptop", "Files", "Home", "Goals", "Fun"];

/// Ready-made workflows. `here` is the Wi-Fi in use now.
pub fn recipes(here: &str) -> Vec<Recipe> {
    let wifi = || here.to_owned();
    let say = |text: &str| Step::Say { text: text.into() };
    let notify = |text: &str| Step::Notify { text: text.into() };
    let new = |category, name: &str, about, when, steps| Recipe {
        category,
        about,
        workflow: Workflow {
            id: String::new(),
            name: name.into(),
            on: true,
            when,
            weekdays: false,
            day: None,
            once_a_day: false,
            after: None,
            before: None,
            goals_left: false,
            steps,
            last_run: None,
        },
    };
    let mut all = vec![
        new("Work", "Work mode", "Join the office Wi-Fi: your project, apps and tabs open", When::WifiJoined { name: wifi() }, vec![Step::Project { folder: String::new() }, Step::Apps { ids: vec![] }, Step::Links { text: String::new() }]),
        new("Coding", "Did you push?", "Before you go home, shows code you have not committed or pushed", When::Time { at: 18 * 60 + 15 }, vec![Step::OpenWork]),
        new("Work", "Stand-up in 5", "A nudge just before your daily meeting", When::Time { at: 9 * 60 + 55 }, vec![notify("Stand-up in 5 minutes")]),
        new("Work", "Desk mode", "Plug in your monitor and your desk apps open", When::Monitor, vec![Step::Apps { ids: vec![] }]),
        new("Work", "Panic button", "One press: sound off, mic off, screen locked", When::Button, vec![Step::Sound { on: false }, Step::Microphone { on: false }, Step::LockScreen]),
        new("Focus", "Deep work", "One press: no notifications, no sound", When::Button, vec![Step::DoNotDisturb { on: true }, Step::Sound { on: false }, notify("Deep work. One thing only.")]),
        new("Focus", "Back to normal", "One press: notifications and sound are back", When::Button, vec![Step::DoNotDisturb { on: false }, Step::Sound { on: true }]),
        new("Focus", "Quiet morning", "No notifications for the first hours of work", When::Time { at: 9 * 60 }, vec![Step::DoNotDisturb { on: true }]),
        new("Focus", "Lunch, reachable again", "Turns notifications back on at 1", When::Time { at: 13 * 60 }, vec![Step::DoNotDisturb { on: false }]),
        new("Health", "Get up", "After an hour without a break", When::Sitting { minutes: 60 }, vec![say("You have been sitting for an hour. Get up. Two minutes."), notify("Get up. Two minutes.")]),
        new("Health", "Rest your eyes", "Every 20 minutes, look far away for 20 seconds", When::Sitting { minutes: 20 }, vec![notify("Look at something far away for 20 seconds")]),
        new("Health", "Drink water", "Every 90 minutes at the laptop", When::Sitting { minutes: 90 }, vec![notify("Drink some water")]),
        new("Health", "Close the laptop", "Tells you when it is late", When::Time { at: 23 * 60 }, vec![say("It is eleven. Tomorrow needs you rested. Close the laptop.")]),
        new("Laptop", "Stretch the battery", "Below 25%, saves power by itself", When::BatteryBelow { percent: 25 }, vec![Step::PowerSaver { on: true }, notify("Battery is low. Saving power.")]),
        new("Laptop", "Full power", "Charger in, power saving off", When::PluggedIn, vec![Step::PowerSaver { on: false }]),
        new("Laptop", "Unplug at 80%", "Keeps the battery healthy for longer", When::BatteryAbove { percent: 80 }, vec![notify("Charged to 80%. Unplug to keep the battery healthy.")]),
        new("Laptop", "Disk nearly full", "A warning while there is still time", When::DiskFull { percent: 90 }, vec![notify("Your disk is 90% full. Time to clean up.")]),
        new("Files", "Tidy downloads", "New downloads go into folders by type", When::Download, vec![Step::TidyDownloads]),
        new("Files", "Drive plugged in", "Tells you it is ready", When::Drive, vec![notify("Your drive is ready")]),
        new("Home", "Evening light", "Dark colours and a warm screen at 7", When::Time { at: 19 * 60 }, vec![Step::DarkMode { on: true }, Step::NightLight { on: true }]),
        new("Home", "Daylight", "Light colours and a normal screen at 7", When::Time { at: 7 * 60 }, vec![Step::DarkMode { on: false }, Step::NightLight { on: false }]),
        new("Home", "Home mode", "Join your home Wi-Fi and your evening apps open", When::WifiJoined { name: wifi() }, vec![Step::Sound { on: true }, Step::Apps { ids: vec![] }]),
        new("Goals", "Morning briefing", "First unlock: your laptop tells you the day, your goals and the battery", When::Unlock, vec![Step::Brief]),
        new("Goals", "Night guard", "Unlock after 9 with goals left, and they come to the front", When::Unlock, vec![Step::Checklist, say("Hold the line. Your goals are still open.")]),
        new("Goals", "The win", "Every goal done? You will hear about it", When::GoalsDone, vec![say("That is all of them. You kept your word today."), notify("Every goal done. You kept your word today.")]),
        new("Work", "Leaving the office", "Leave the office Wi-Fi: sound off, and a last look at your code", When::WifiLeft { name: wifi() }, vec![Step::Sound { on: false }, Step::OpenWork]),
        new("Work", "Inbox first", "Opens your mail at 9:15, so you do it once", When::Time { at: 9 * 60 + 15 }, vec![Step::Links { text: "mail.google.com".into() }]),
        new("Work", "Plan the week", "Monday at 9:30: three things that matter", When::Time { at: 9 * 60 + 30 }, vec![notify("What are the three things that matter this week?")]),
        new("Work", "Timesheet", "Friday at 5, before you forget", When::Time { at: 17 * 60 }, vec![notify("Fill in your timesheet")]),
        new("Work", "Shut down properly", "At 6:30, write down tomorrow's first task", When::Time { at: 18 * 60 + 30 }, vec![notify("What is the first thing for tomorrow? Write it down, then stop.")]),
        new("Coding", "Where was I?", "One press opens the project you left off in, and says where you stopped", When::Button, vec![Step::Project { folder: String::new() }]),
        new("Coding", "Start my project", "One press runs the command that starts everything", When::Button, vec![Step::Command { line: String::new() }]),
        new("Coding", "Site watch", "Checks your site every 5 minutes and tells you when it goes down", When::Every { minutes: 5 }, vec![Step::CheckSite { url: String::new() }]),
        new("Coding", "Local server watch", "Tells you when your local server stops", When::Every { minutes: 1 }, vec![Step::CheckSite { url: "localhost:8000".into() }]),
        new("Coding", "Phone on USB", "Plug in your phone and Android Studio opens", When::Phone, vec![Step::Apps { ids: vec![] }]),
        new("Coding", "Docs at hand", "One press opens the docs you always look for", When::Button, vec![Step::Links { text: String::new() }]),
        new("Coding", "Stuck?", "One press: 10 minutes away from the screen", When::Button, vec![say("Walk away for ten minutes. The answer comes when you stop staring."), Step::Wait { minutes: 10 }, say("Ten minutes. Now explain the problem out loud, then try again.")]),
        new("Meetings", "Meeting mode", "One press: no pop-ups, music paused, mic and sound on", When::Button, vec![Step::DoNotDisturb { on: true }, Step::PauseMusic, Step::Microphone { on: true }, Step::Sound { on: true }, Step::Volume { percent: 60 }]),
        new("Meetings", "Meeting over", "One press: mic off, notifications back", When::Button, vec![Step::Microphone { on: false }, Step::DoNotDisturb { on: false }]),
        new("Meetings", "Join the daily", "Opens the call link two minutes early", When::Time { at: 9 * 60 + 58 }, vec![Step::Links { text: String::new() }]),
        new("Meetings", "Mute me", "One press turns the microphone off everywhere", When::Button, vec![Step::Microphone { on: false }, notify("Microphone is off")]),
        new("Meetings", "Unmute me", "One press turns it back on", When::Button, vec![Step::Microphone { on: true }, notify("Microphone is on")]),
        new("Focus", "Pomodoro", "25 quiet minutes, then a 5 minute break", When::Button, vec![Step::DoNotDisturb { on: true }, Step::Wait { minutes: 25 }, Step::DoNotDisturb { on: false }, say("Twenty five minutes done. Take five."), Step::Wait { minutes: 5 }, say("Break is over. One more round?")]),
        new("Focus", "The big one", "90 quiet minutes for the hard thing", When::Button, vec![Step::DoNotDisturb { on: true }, Step::PauseMusic, Step::Wait { minutes: 90 }, Step::DoNotDisturb { on: false }, say("Ninety minutes of real work. Well done. Go and rest.")]),
        new("Focus", "Just five minutes", "For the thing you keep putting off", When::Button, vec![say("Only five minutes. Start now."), Step::Wait { minutes: 5 }, say("Five minutes. You already started, so keep going.")]),
        new("Focus", "Welcome back", "After a break: what were you doing?", When::Back, vec![notify("Welcome back. What was the one thing you were doing?")]),
        new("Health", "Lunch time", "At 1, so you do not skip it", When::Time { at: 13 * 60 }, vec![say("Lunch. Away from the screen.")]),
        new("Health", "Sit straight", "Every 45 minutes at the laptop", When::Sitting { minutes: 45 }, vec![notify("Shoulders down. Back straight. Unclench your jaw.")]),
        new("Health", "Breathe", "At 4, one slow minute", When::Time { at: 16 * 60 }, vec![say("Breathe in for four. Hold for four. Out for six. Do it five times.")]),
        new("Health", "Evening walk", "At 6:45, before the sofa wins", When::Time { at: 18 * 60 + 45 }, vec![notify("Twenty minutes outside. Go now, shower later.")]),
        new("Health", "Power nap", "One press, wakes you in 20 minutes", When::Button, vec![Step::DoNotDisturb { on: true }, Step::PauseMusic, Step::Wait { minutes: 20 }, Step::DoNotDisturb { on: false }, Step::Sound { on: true }, Step::Volume { percent: 70 }, say("Wake up. Twenty minutes are over. Stand up now.")]),
        new("Laptop", "Pause when I lock", "Lock the screen and the music stops", When::Lock, vec![Step::PauseMusic]),
        new("Laptop", "Last warning", "Below 10%, says it out loud", When::BatteryBelow { percent: 10 }, vec![Step::Sound { on: true }, say("Battery is almost empty. Plug me in now.")]),
        new("Laptop", "Charge for tomorrow", "At 10 in the evening", When::Time { at: 22 * 60 }, vec![notify("Plug in the laptop, so tomorrow starts full")]),
        new("Laptop", "What fills my disk?", "One press shows your biggest folders", When::Button, vec![Step::BigFolders]),
        new("Laptop", "Quiet outside", "Leave your home Wi-Fi and the sound goes off", When::WifiLeft { name: wifi() }, vec![Step::Sound { on: false }]),
        new("Files", "Sunday clean-up", "Sorts your downloads and shows the biggest folders", When::Time { at: 18 * 60 }, vec![Step::TidyDownloads, Step::BigFolders]),
        new("Files", "Back up to my drive", "Plug in the drive and your copy command runs", When::Drive, vec![Step::Command { line: String::new() }]),
        new("Home", "Movie time", "One press: dark, no pop-ups, sound up", When::Button, vec![Step::DoNotDisturb { on: true }, Step::DarkMode { on: true }, Step::NightLight { on: false }, Step::Sound { on: true }, Step::Volume { percent: 80 }]),
        new("Home", "Tea is ready", "One press, 4 minutes", When::Button, vec![Step::Wait { minutes: 4 }, say("Your tea is ready.")]),
        new("Home", "Wind down", "At 10:30: warm screen, dark, quieter", When::Time { at: 22 * 60 + 30 }, vec![Step::NightLight { on: true }, Step::DarkMode { on: true }, Step::Volume { percent: 25 }]),
        new("Home", "Weekend morning", "No work pop-ups on Saturday and Sunday", When::Unlock, vec![Step::DoNotDisturb { on: true }, notify("It is the weekend. Work can wait.")]),
        new("Goals", "Halfway check", "At 2, if something is still open", When::Time { at: 14 * 60 }, vec![Step::Checklist, notify("Half the day is left. Which goal is next?")]),
        new("Goals", "Last call", "At 10 at night, if something is still open", When::Time { at: 22 * 60 }, vec![Step::Checklist, say("Last call. One goal takes five minutes. Do it before bed.")]),
        new("Goals", "Keep pushing", "Every 2 hours until all are done", When::Every { minutes: 120 }, vec![notify("Your goals are still open. Pick the easiest one.")]),
        new("Goals", "Sunday review", "At 7 in the evening: look at your week", When::Time { at: 19 * 60 }, vec![Step::Checklist, notify("How was your week? Open a goal and look at the days.")]),
        new("Fun", "Boss is coming", "One press: music off, sound off, code on screen", When::Button, vec![Step::PauseMusic, Step::Sound { on: false }, Step::Apps { ids: vec![] }]),
        new("Fun", "Hype me up", "One press, full volume", When::Button, vec![Step::Sound { on: true }, Step::Volume { percent: 90 }, say("Listen. You have done harder things than this. Sit up. Open it. Start. Go go go!")]),
        new("Fun", "Friday feeling", "Friday at 5:30", When::Time { at: 17 * 60 + 30 }, vec![say("It is Friday. Save your work, close the laptop, and go and live a little.")]),
        new("Fun", "Hello boss", "Your laptop greets you at the first unlock", When::Unlock, vec![say("Hello boss. Let us build something today.")]),
        new("Fun", "Night owl", "Still here after 1 at night?", When::Sitting { minutes: 30 }, vec![say("Even owls sleep. The bug will still be there tomorrow.")]),
    ];
    for Recipe { workflow, .. } in &mut all {
        match workflow.name.as_str() {
            "Work mode" => (workflow.weekdays, workflow.once_a_day) = (true, true),
            "Did you push?" | "Stand-up in 5" | "Quiet morning" | "Lunch, reachable again" | "Leaving the office" | "Inbox first" | "Shut down properly"
            | "Join the daily" => workflow.weekdays = true,
            "Plan the week" => workflow.day = Some(0),
            "Timesheet" | "Friday feeling" => workflow.day = Some(4),
            "Sunday clean-up" | "Sunday review" => workflow.day = Some(6),
            "Weekend morning" => (workflow.day, workflow.once_a_day) = (Some(7), true),
            "Halfway check" | "Last call" | "Keep pushing" => workflow.goals_left = true,
            "Hello boss" => (workflow.once_a_day, workflow.after) = (true, Some(5 * 60)),
            "Night owl" => (workflow.after, workflow.before) = (Some(60), Some(5 * 60)),
            "Home mode" | "Desk mode" | "Disk nearly full" => workflow.once_a_day = true,
            "Morning briefing" => (workflow.once_a_day, workflow.after) = (true, Some(5 * 60)),
            "Night guard" => (workflow.once_a_day, workflow.after, workflow.goals_left) = (true, Some(21 * 60), true),
            _ => {}
        }
    }
    all
}

/// The folder a downloaded file belongs in. `None` leaves it where it is.
pub fn folder_for(file: &str) -> Option<&'static str> {
    let (name, ending) = file.rsplit_once('.')?;
    if name.is_empty() {
        return None;
    }
    Some(match ending.to_ascii_lowercase().as_str() {
        "pdf" | "doc" | "docx" | "odt" | "txt" | "md" | "ppt" | "pptx" => "Documents",
        "xls" | "xlsx" | "ods" | "csv" => "Sheets",
        "png" | "jpg" | "jpeg" | "gif" | "webp" | "svg" | "heic" => "Images",
        "mp4" | "mkv" | "mov" | "webm" | "mp3" | "wav" | "m4a" | "flac" | "ogg" => "Media",
        "zip" | "tar" | "gz" | "xz" | "7z" | "rar" | "tgz" => "Archives",
        "apk" | "deb" | "appimage" | "exe" | "msi" | "dmg" | "iso" => "Installers",
        _ => return None,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn at(text: &str) -> Snapshot {
        Snapshot {
            now: text.parse().unwrap(),
            wifi: vec![],
            locked: false,
            away: false,
            phone: false,
            sitting: 0,
            battery: Some((false, 50)),
            monitors: 1,
            drives: vec![],
            downloads: vec![],
            disk_used: 50,
            goals_left: 2,
            goals: 2,
        }
    }

    fn recipe(name: &str) -> Workflow {
        recipes("Office").into_iter().find(|r| r.workflow.name == name).unwrap().workflow
    }

    const TUESDAY: &str = "2026-12-29T09:00:00";

    #[test]
    fn work_mode_runs_once_on_a_workday_when_the_office_wifi_is_joined() {
        let mut work = recipe("Work mode");
        let away = at(TUESDAY);
        let office = Snapshot { wifi: vec!["Office".into()], ..at("2026-12-29T09:01:00") };
        assert!(work.should_run(Some(&away), &office));
        assert!(!work.should_run(Some(&office), &office), "still there");
        assert!(!work.should_run(Some(&away), &Snapshot { wifi: vec!["Cafe".into()], ..office.clone() }));
        assert!(work.should_run(None, &office), "joined before OmniDot started");
        assert!(!work.should_run(None, &away));
        let sunday = Snapshot { now: "2026-12-27T09:01:00".parse().unwrap(), ..office.clone() };
        assert!(!work.should_run(Some(&away), &sunday));
        work.last_run = Some("2026-12-29T08:00".into());
        assert!(!work.should_run(Some(&away), &office), "already ran today");
        assert!(!work.should_run(None, &office), "restarting does not open it all again");
        work.last_run = Some("2026-12-28T08:00".into());
        assert!(work.should_run(Some(&away), &office));
        work.on = false;
        assert!(!work.should_run(Some(&away), &office));
    }

    #[test]
    fn a_time_runs_once_and_not_hours_late() {
        let standup = recipe("Stand-up in 5");
        let run = |old: &str, new: &str| standup.should_run(Some(&at(old)), &at(new));
        assert!(run("2026-12-29T09:54:58", "2026-12-29T09:55:01"));
        assert!(!run("2026-12-29T09:55:01", "2026-12-29T09:55:04"));
        assert!(run("2026-12-29T02:00:00", "2026-12-29T10:10:00"), "just woke up");
        assert!(!run("2026-12-29T02:00:00", "2026-12-29T14:00:00"), "far too late");
        assert!(run("2026-12-28T22:00:00", "2026-12-29T09:56:00"), "slept through the night");
        let start = |now: &str| standup.should_run(None, &at(now));
        assert!(start("2026-12-29T10:10:00"), "switched on a little late");
        assert!(!start("2026-12-29T09:50:00") && !start("2026-12-29T10:30:00"));
        let ran = Workflow { last_run: Some("2026-12-29T09:55".into()), ..standup.clone() };
        assert!(!ran.should_run(None, &at("2026-12-29T10:10:00")));
    }

    #[test]
    fn battery_and_break_reminders_fire_on_the_way_past() {
        let low = recipe("Stretch the battery");
        let charge = |plugged, percent| Snapshot { battery: Some((plugged, percent)), ..at(TUESDAY) };
        assert!(low.should_run(Some(&charge(false, 25)), &charge(false, 24)));
        assert!(!low.should_run(Some(&charge(false, 24)), &charge(false, 23)));
        assert!(!low.should_run(Some(&charge(false, 25)), &charge(true, 24)), "charging");
        assert!(low.should_run(Some(&charge(true, 20)), &charge(false, 20)), "unplugged while low");
        assert!(low.should_run(None, &charge(false, 20)) && !low.should_run(None, &charge(false, 60)));
        let told = Workflow { last_run: Some("2026-12-29T08:00".into()), ..low.clone() };
        assert!(!told.should_run(None, &charge(false, 20)), "restarting does not repeat it");
        assert!(!low.should_run(Some(&charge(false, 25)), &Snapshot { battery: None, ..at(TUESDAY) }), "battery not readable");
        let full = recipe("Unplug at 80%");
        assert!(full.should_run(Some(&charge(true, 79)), &charge(true, 80)));
        assert!(!full.should_run(Some(&Snapshot { battery: None, ..at(TUESDAY) }), &charge(true, 90)));
        let sit = |sitting| Snapshot { sitting, ..at(TUESDAY) };
        let up = recipe("Get up");
        assert!(up.should_run(Some(&sit(59)), &sit(60)) && up.should_run(Some(&sit(119)), &sit(120)));
        assert!(!up.should_run(Some(&sit(60)), &sit(61)) && !up.should_run(Some(&sit(70)), &sit(0)));
    }

    #[test]
    fn night_guard_needs_the_hour_and_an_open_goal() {
        let guard = recipe("Night guard");
        let locked = Snapshot { locked: true, ..at("2026-12-29T21:29:00") };
        assert!(guard.should_run(Some(&locked), &at("2026-12-29T21:30:00")));
        assert!(!guard.should_run(Some(&locked), &at("2026-12-29T20:30:00")));
        assert!(!guard.should_run(Some(&locked), &Snapshot { goals_left: 0, ..at("2026-12-29T21:30:00") }));
    }

    #[test]
    fn every_recipe_is_complete_except_for_what_only_the_user_knows() {
        for r in recipes("Office") {
            assert!(CATEGORIES.contains(&r.category));
            let empty = |s: &Step| match s {
                Step::Apps { ids } => ids.is_empty(),
                Step::Links { text: t } | Step::Command { line: t } | Step::CheckSite { url: t } => t.is_empty(),
                _ => false,
            };
            let asks = r.workflow.steps.iter().any(empty) && !r.workflow.steps.iter().any(|s| matches!(s, Step::Project { .. } | Step::Sound { .. }));
            assert_eq!(r.workflow.missing().is_some(), asks, "{}", r.workflow.name);
            let json = serde_json::to_string(&r.workflow).unwrap();
            assert_eq!(serde_json::from_str::<Workflow>(&json).unwrap(), r.workflow);
        }
        let names: std::collections::HashSet<_> = recipes("").into_iter().map(|r| r.workflow.name).collect();
        assert_eq!(names.len(), recipes("").len(), "names tell recipes apart");
        assert!(CATEGORIES.iter().all(|c| recipes("").iter().any(|r| r.category == *c)));
    }

    #[test]
    fn days_repeats_and_coming_back() {
        let friday = recipe("Friday feeling");
        assert!(friday.should_run(Some(&at("2027-01-01T17:29:59")), &at("2027-01-01T17:30:01")));
        assert!(!friday.should_run(Some(&at("2026-12-31T17:29:59")), &at("2026-12-31T17:30:01")), "a Thursday");
        let weekend = Workflow { day: Some(7), ..friday };
        assert!(weekend.should_run(Some(&at("2027-01-02T17:29:59")), &at("2027-01-02T17:30:01")));
        assert!(!weekend.should_run(Some(&at("2027-01-01T17:29:59")), &at("2027-01-01T17:30:01")));
        let watch = Workflow { when: When::Every { minutes: 5 }, day: None, ..weekend };
        assert!(watch.should_run(Some(&at("2026-12-29T09:04:58")), &at("2026-12-29T09:05:01")));
        assert!(!watch.should_run(Some(&at("2026-12-29T09:05:01")), &at("2026-12-29T09:09:59")));
        let back = Workflow { when: When::Back, ..watch };
        let away = Snapshot { away: true, ..at(TUESDAY) };
        assert!(back.should_run(Some(&away), &at(TUESDAY)) && !back.should_run(Some(&at(TUESDAY)), &away));
    }

    #[test]
    fn links_and_times_are_read_the_way_people_type_them() {
        let text = "github.com/me https://mail.google.com\n localhost:3000 file:///etc/passwd word";
        assert_eq!(links(text), ["https://github.com/me", "https://mail.google.com", "http://localhost:3000"]);
        assert_eq!(["9:30", "0930", "9", "23.05", "24:00", "x", ""].map(parse_clock), [Some(570), Some(570), Some(540), Some(1385), None, None, None]);
        assert_eq!(clock(570), "09:30");
        assert_eq!(links("HTTPS://a.b"), ["HTTPS://a.b"]);
        let mut work = recipe("Work mode");
        work.steps.push(Step::Links { text: "github".into() });
        assert_eq!(work.missing(), Some("Write links like github.com"), "not dropped in silence");
    }

    #[test]
    fn downloads_are_sorted_by_type_and_unfinished_ones_stay() {
        let folders = ["a.PDF", "b.apk", "c.pdf.crdownload", "d.part", ".pdf", "noending"].map(folder_for);
        assert_eq!(folders, [Some("Documents"), Some("Installers"), None, None, None, None]);
    }
}
