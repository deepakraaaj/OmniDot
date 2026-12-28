//! Goals and the edits that can be made to them. Mirrors `Goal.kt` and `GoalListOps.kt`.

use std::collections::{BTreeMap, BTreeSet};

use chrono::NaiveDate;

pub const DAY_NOTE_MAX: usize = 500;

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Tier {
    Small,
    Medium,
    Big,
}

#[derive(Clone, Debug, PartialEq)]
pub struct Goal {
    pub id: String,
    pub title: String,
    /// Kept for the phone, which still stores one. Never shown here.
    pub emoji: String,
    pub tier: Tier,
    pub start: NaiveDate,
    pub end: Option<NaiveDate>,
    pub check_ins: BTreeSet<NaiveDate>,
    pub archived: bool,
    pub color: Option<i32>,
    pub check_in_at: BTreeMap<NaiveDate, i64>,
    pub icon: Option<String>,
    pub note: Option<String>,
    pub day_notes: BTreeMap<NaiveDate, String>,
}

impl Goal {
    pub fn active_on(&self, date: NaiveDate) -> bool {
        !self.archived && date >= self.start && self.end.is_none_or(|end| date <= end)
    }

    pub fn can_check_in(&self, date: NaiveDate, today: NaiveDate) -> bool {
        self.active_on(date) && date <= today
    }

    fn check_in(&mut self, date: NaiveDate, done: bool, today: NaiveDate, at: i64) {
        if !self.can_check_in(date, today) {
            return;
        }
        if !done {
            self.check_ins.remove(&date);
            self.check_in_at.remove(&date);
        } else if self.check_ins.insert(date) {
            self.check_in_at.insert(date, at);
        }
    }

    fn write_day_note(&mut self, date: NaiveDate, text: &str, today: NaiveDate) {
        if !self.can_check_in(date, today) {
            return;
        }
        match take_utf16(text.trim(), DAY_NOTE_MAX) {
            "" => self.day_notes.remove(&date),
            clean => self.day_notes.insert(date, clean.into()),
        };
    }
}

/// The start of `text`, at most `max` UTF-16 units long: the phone counts length that way.
fn take_utf16(text: &str, max: usize) -> &str {
    let mut units = 0;
    for (i, c) in text.char_indices() {
        units += c.len_utf16();
        if units > max {
            return &text[..i];
        }
    }
    text
}

fn edit(mut list: Vec<Goal>, id: &str, f: impl FnOnce(&mut Goal)) -> Vec<Goal> {
    if let Some(goal) = list.iter_mut().find(|g| g.id == id) {
        f(goal);
    }
    list
}

pub fn upsert(mut list: Vec<Goal>, goal: Goal) -> Vec<Goal> {
    match list.iter_mut().find(|g| g.id == goal.id) {
        Some(stored) => *stored = goal,
        None => list.push(goal),
    }
    list
}

/// Saves an edited goal but keeps the stored ticks and day notes, which may have changed since the editor opened.
pub fn merge_edit(list: Vec<Goal>, mut edited: Goal) -> Vec<Goal> {
    if let Some(stored) = list.iter().find(|g| g.id == edited.id) {
        edited.check_ins = stored.check_ins.clone();
        edited.check_in_at = stored.check_in_at.clone();
        edited.day_notes = stored.day_notes.clone();
    }
    upsert(list, edited)
}

/// Moves the start of each goal in `ids` back to `date`; goals already started by then are left alone.
pub fn start_from(mut list: Vec<Goal>, ids: &BTreeSet<String>, date: NaiveDate) -> Vec<Goal> {
    for goal in list.iter_mut().filter(|g| ids.contains(&g.id)) {
        goal.start = goal.start.min(date);
    }
    list
}

pub fn set_day_note(list: Vec<Goal>, id: &str, date: NaiveDate, text: &str, today: NaiveDate) -> Vec<Goal> {
    edit(list, id, |g| g.write_day_note(date, text, today))
}

pub fn remove(mut list: Vec<Goal>, id: &str) -> Vec<Goal> {
    list.retain(|g| g.id != id);
    list
}

pub fn set_check_in(list: Vec<Goal>, id: &str, date: NaiveDate, done: bool, today: NaiveDate, at: i64) -> Vec<Goal> {
    edit(list, id, |g| g.check_in(date, done, today, at))
}

pub fn toggle(list: Vec<Goal>, id: &str, date: NaiveDate, today: NaiveDate, at: i64) -> Vec<Goal> {
    edit(list, id, |g| g.check_in(date, !g.check_ins.contains(&date), today, at))
}

#[cfg(test)]
pub mod tests {
    use super::*;

    pub fn day(s: &str) -> NaiveDate {
        s.parse().unwrap()
    }

    pub fn goal(id: &str) -> Goal {
        Goal {
            id: id.into(),
            title: id.to_uppercase(),
            emoji: "x".into(),
            tier: Tier::Small,
            start: day("2026-10-01"),
            end: None,
            check_ins: BTreeSet::new(),
            archived: false,
            color: None,
            check_in_at: BTreeMap::new(),
            icon: None,
            note: None,
            day_notes: BTreeMap::new(),
        }
    }

    const TODAY: &str = "2026-10-12";

    #[test]
    fn upsert_replaces_in_place_and_appends_new() {
        let list = upsert(vec![goal("a"), goal("b")], Goal { title: "A2".into(), ..goal("a") });
        assert_eq!(list.iter().map(|g| g.title.as_str()).collect::<Vec<_>>(), ["A2", "B"]);
        assert_eq!(upsert(list, goal("c")).len(), 3);
    }

    #[test]
    fn edit_keeps_ticks_and_day_notes_made_while_the_editor_was_open() {
        let today = day(TODAY);
        let list = set_check_in(vec![goal("a"), goal("b")], "a", today, true, today, 42);
        let list = set_day_note(list, "a", today, "Rainy", today);
        let edited = Goal { title: "A2".into(), tier: Tier::Big, color: Some(7), note: Some("n".into()), ..goal("a") };
        let merged = merge_edit(list, edited.clone());
        let expected = Goal {
            check_ins: [today].into(),
            check_in_at: [(today, 42)].into(),
            day_notes: [(today, "Rainy".into())].into(),
            ..edited
        };
        assert_eq!(merged, vec![expected, goal("b")]);
    }

    #[test]
    fn edit_of_a_new_goal_appends_it_as_is() {
        let new = Goal { check_ins: [day(TODAY)].into(), ..goal("c") };
        assert_eq!(merge_edit(vec![goal("a")], new.clone()), vec![goal("a"), new]);
    }

    #[test]
    fn ticks_that_are_not_allowed_change_nothing() {
        let today = day(TODAY);
        let list = vec![goal("a"), Goal { archived: true, ..goal("b") }];
        assert_eq!(set_check_in(list.clone(), "gone", today, true, today, 1), list);
        assert_eq!(set_check_in(list.clone(), "b", today, true, today, 1), list);
        assert_eq!(toggle(list.clone(), "a", day("2026-10-13"), today, 1), list);
        assert_eq!(toggle(list.clone(), "a", day("2026-09-30"), today, 1), list);
    }

    #[test]
    fn ticking_records_the_time_and_unticking_clears_it() {
        let today = day(TODAY);
        let on = toggle(vec![goal("a"), goal("b")], "a", today, today, 42);
        assert_eq!(on[0].check_in_at[&today], 42);
        assert_eq!(on[1], goal("b"));
        let again = set_check_in(on.clone(), "a", today, true, today, 99);
        assert_eq!(again, on, "a repeated tick keeps the first time");
        assert_eq!(toggle(on, "a", today, today, 99), vec![goal("a"), goal("b")]);
    }

    #[test]
    fn remove_drops_only_that_goal() {
        assert_eq!(remove(vec![goal("a"), goal("b")], "a"), vec![goal("b")]);
    }

    #[test]
    fn day_note_sets_trims_caps_and_blank_removes() {
        let today = day(TODAY);
        let note = |text: &str| set_day_note(vec![goal("a")], "a", today, text, today).remove(0);
        assert_eq!(note("  Rainy  ").day_notes[&today], "Rainy");
        assert!(note("Rainy").check_ins.is_empty());
        assert_eq!(note(&"x".repeat(900)).day_notes[&today].len(), 500);
        assert_eq!(note(&"\u{1F331}".repeat(400)).day_notes[&today].chars().count(), 250);
        assert_eq!(set_day_note(vec![note("Rainy")], "a", today, "   ", today), vec![goal("a")]);
        assert_eq!(set_day_note(vec![goal("a")], "a", day("2026-10-13"), "later", today), vec![goal("a")]);
    }

    #[test]
    fn start_from_only_moves_starts_back() {
        let late = Goal { start: day(TODAY), ..goal("late") };
        let ids = ["late".to_owned(), "a".to_owned()].into();
        let moved = start_from(vec![late, goal("a")], &ids, day("2026-10-11"));
        assert_eq!(moved[0].start, day("2026-10-11"));
        assert_eq!(moved[1].start, day("2026-10-01"));
    }
}
