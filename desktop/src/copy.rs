//! Texts, default colours and today's rows. Mirrors `VesselCopy.kt`, `GoalPalette.kt` and `WidgetModel.kt`.

use chrono::{Datelike, NaiveDate};

use crate::goal::Goal;

pub const PALETTE: [i32; 8] = [
    0xFF6ED48A_u32 as i32,
    0xFF5FA8F0_u32 as i32,
    0xFFF2B84B_u32 as i32,
    0xFFB58CF0_u32 as i32,
    0xFF4FD1C5_u32 as i32,
    0xFFF59BC8_u32 as i32,
    0xFFA3D977_u32 as i32,
    0xFFF0A46E_u32 as i32,
];

/// Spoken names for `PALETTE`, in the same order.
pub const COLOR_NAMES: [&str; 8] = ["Green", "Blue", "Amber", "Violet", "Teal", "Pink", "Lime", "Orange"];

/// Icon keys and their names. The pictures are only on the phone.
pub const ICONS: &[(&str, &str)] = &[
    ("RUN", "Run"), ("WALK", "Walk"), ("HIKE", "Hike"), ("BIKE", "Cycle"), ("SWIM", "Swim"), ("GYM", "Gym"),
    ("YOGA", "Yoga"), ("MEDITATE", "Meditate"), ("SLEEP", "Sleep"), ("WATER", "Water"), ("FOOD", "Food"),
    ("COFFEE", "Coffee"), ("BOOK", "Read"), ("STUDY", "Study"), ("WRITE", "Write"), ("CODE", "Code"),
    ("MUSIC", "Music"), ("ART", "Art"), ("SAVE_MONEY", "Save money"), ("WORK", "Work"), ("CALL", "Call"),
    ("FAMILY", "Family"), ("HEART", "Heart"), ("SMILE", "Smile"), ("CLEAN", "Clean"), ("PLANT", "Plant"),
    ("SUN", "Sun"), ("MOON", "Moon"), ("TARGET", "Target"), ("STAR", "Star"), ("TROPHY", "Trophy"),
    ("MOUNTAIN", "Mountain"), ("WAVES", "Waves"), ("TIME", "Time"), ("CALENDAR", "Calendar"), ("HEALTH", "Health"),
];

pub fn color_of(goal: &Goal, index: usize) -> i32 {
    goal.color.unwrap_or(PALETTE[index % PALETTE.len()])
}

/// The first palette colour no goal uses; once all are taken, goes round by goal count.
pub fn next_free(goals: &[Goal]) -> i32 {
    let free = PALETTE.into_iter().find(|c| goals.iter().all(|g| g.color != Some(*c)));
    free.unwrap_or(PALETTE[goals.len() % PALETTE.len()])
}

pub fn empty_state(goals: &[Goal]) -> &'static str {
    if goals.iter().any(|g| !g.archived) { "Nothing planned today" } else { "Add a goal" }
}

#[derive(Clone, Debug, PartialEq)]
pub struct Row {
    pub id: String,
    pub title: String,
    pub color: i32,
    pub done: bool,
    /// Has a note today.
    pub has_note: bool,
}

/// Today's checklist: one row for each active goal, in goal order.
pub fn widget_model(goals: &[Goal], today: NaiveDate) -> Vec<Row> {
    let active = goals.iter().enumerate().filter(|(_, g)| g.active_on(today));
    let row = |(i, g): (usize, &Goal)| Row {
        id: g.id.clone(),
        title: g.title.clone(),
        color: color_of(g, i),
        done: g.check_ins.contains(&today),
        has_note: g.day_notes.contains_key(&today),
    };
    active.map(row).collect()
}

/// "2 of 4 today".
pub fn count(done: usize, of: usize) -> String {
    if done >= of { "Full today".into() } else { format!("{done} of {of} today") }
}

/// A push to do the first goal, a different one each day. Only on the computer.
const PUSHES: [(&str, &str); 10] = [
    ("Start now", "Two minutes is enough. Pick one"),
    ("Your move", "The day has started. Go get the first one"),
    ("Just one", "Do the easiest one now. The rest follows"),
    ("Prove it", "Nobody is watching. Do it anyway"),
    ("Hold the line", "Say no once. Then say it again"),
    ("Get up", "Move first. Motivation comes after"),
    ("Keep your word", "You said you would. So do it"),
    ("Not later", "Later is how days disappear. Go now"),
    ("Show up", "It does not have to be perfect. Just done"),
    ("Win today", "Forget yesterday. This one is still yours"),
];

/// The two lines at the top: a push until something is done, then the count.
pub fn header(done: usize, of: usize, today: NaiveDate) -> (String, &'static str) {
    if done > 0 {
        return (count(done, of), line(done, of));
    }
    let (title, line) = PUSHES[today.num_days_from_ce() as usize % PUSHES.len()];
    (title.into(), line)
}

/// The encouraging line under the count.
pub fn line(done: usize, of: usize) -> &'static str {
    match done {
        _ if done >= of => "Every goal done today",
        0 => "A fresh start. Tap a goal when it's done",
        _ if of - done == 1 => "One more and you are full",
        _ if done * 2 < of => "A start. It counts",
        _ if done * 2 == of => "Halfway full. You showed up",
        _ => "Past halfway. Keep going",
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::goal::tests::{day, goal};

    #[test]
    fn next_free_skips_used_colours_then_goes_round() {
        let with = |c: i32| Goal { color: Some(c), ..goal("a") };
        assert_eq!(next_free(&[]), PALETTE[0]);
        assert_eq!(next_free(&[with(PALETTE[0]), with(PALETTE[2])]), PALETTE[1]);
        let mut all: Vec<_> = PALETTE.map(with).into();
        all.push(goal("b"));
        assert_eq!(next_free(&all), PALETTE[1]);
    }

    #[test]
    fn a_new_push_each_day_until_something_is_done() {
        let (monday, tuesday) = (day("2026-12-28"), day("2026-12-29"));
        assert_ne!(header(0, 7, monday), header(0, 7, tuesday));
        assert_eq!(header(0, 7, monday), header(0, 7, monday));
        assert_eq!(header(1, 5, monday), ("1 of 5 today".into(), "A start. It counts"));
    }

    #[test]
    fn rows_are_todays_active_goals_in_order() {
        let today = day("2026-10-12");
        let done = Goal { check_ins: [today].into(), ..goal("c") };
        let later = Goal { start: day("2026-10-13"), ..goal("b") };
        let rows = widget_model(&[Goal { archived: true, ..goal("a") }, later, done, goal("d")], today);
        assert_eq!(rows.iter().map(|r| (r.id.as_str(), r.done)).collect::<Vec<_>>(), [("c", true), ("d", false)]);
    }

    #[test]
    fn row_has_the_goals_colour_and_whether_it_has_a_note_today() {
        let today = day("2026-10-12");
        let note = |date| Goal { day_notes: [(day(date), "Rainy".into())].into(), ..goal("b") };
        let own = Goal { color: Some(7), ..note("2026-10-12") };
        let rows = widget_model(&[Goal { archived: true, ..goal("a") }, own, note("2026-10-11")], today);
        assert_eq!(rows.iter().map(|r| (r.color, r.has_note)).collect::<Vec<_>>(), [(7, true), (PALETTE[2], false)]);
    }

    /// The same examples as `VesselCopyTest.kt`.
    #[test]
    fn count_and_line_say_what_the_phone_says() {
        for (done, of, expected_count, expected_line) in [
            (0, 4, "0 of 4 today", "A fresh start. Tap a goal when it's done"),
            (1, 5, "1 of 5 today", "A start. It counts"),
            (2, 4, "2 of 4 today", "Halfway full. You showed up"),
            (3, 5, "3 of 5 today", "Past halfway. Keep going"),
            (3, 4, "3 of 4 today", "One more and you are full"),
            (4, 4, "Full today", "Every goal done today"),
        ] {
            assert_eq!((count(done, of).as_str(), line(done, of)), (expected_count, expected_line));
        }
    }
}
