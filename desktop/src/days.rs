//! How full each day is, and streaks. Mirrors `GoalDays.kt`.

use chrono::{Days, NaiveDate};

use crate::{copy, goal::Goal};

#[derive(Clone, Debug, PartialEq)]
pub struct DayFill {
    pub active: usize,
    /// The colours of the goals done that day, in the order they were ticked.
    pub colors: Vec<i32>,
}

impl DayFill {
    pub fn done(&self) -> usize {
        self.colors.len()
    }
}

fn before(date: NaiveDate, days: u64) -> NaiveDate {
    date - Days::new(days)
}

/// Whether `goal` is part of `date`'s fill. An archived goal only counts on past days, up to its last tick.
fn counts_on(goal: &Goal, date: NaiveDate, today: NaiveDate) -> bool {
    let end = if goal.archived {
        match goal.check_ins.last() {
            Some(&last) if date < today => Some(goal.end.map_or(last, |end| end.min(last))),
            _ => return false,
        }
    } else {
        goal.end
    };
    date >= goal.start && end.is_none_or(|end| date <= end)
}

/// `None` for future days and days with no goal.
pub fn day_fill(date: NaiveDate, goals: &[Goal], today: NaiveDate) -> Option<DayFill> {
    if date > today {
        return None;
    }
    let counted: Vec<_> = goals.iter().enumerate().filter(|(_, g)| counts_on(g, date, today)).collect();
    if counted.is_empty() {
        return None;
    }
    let mut done: Vec<_> = counted.iter().filter(|(_, g)| g.check_ins.contains(&date)).collect();
    done.sort_by_key(|(_, g)| g.check_in_at.get(&date)); // a missing time sorts first
    Some(DayFill { active: counted.len(), colors: done.iter().map(|(i, g)| copy::color_of(g, *i)).collect() })
}

/// `None` when no goal counted that day, otherwise whether at least one was done.
fn showed_up_on(goals: &[Goal], date: NaiveDate, today: NaiveDate) -> Option<bool> {
    let counted = goals.iter().filter(|g| counts_on(g, date, today));
    counted.map(|g| g.check_ins.contains(&date)).reduce(|a, b| a || b)
}

/// (days with a goal done, days with a goal) over the last `days` days, including today.
pub fn showed_up(goals: &[Goal], today: NaiveDate, days: u64) -> (usize, usize) {
    let seen: Vec<bool> = (0..days).filter_map(|n| showed_up_on(goals, before(today, n), today)).collect();
    (seen.iter().filter(|done| **done).count(), seen.len())
}

/// Days in a row with a goal done. Days without goals are skipped, and an empty today is not a break.
pub fn day_streak(goals: &[Goal], today: NaiveDate) -> usize {
    let Some(earliest) = goals.iter().map(|g| g.start).min() else { return 0 };
    let mut count = 0;
    let mut date = today;
    while date >= earliest {
        match showed_up_on(goals, date, today) {
            Some(true) => count += 1,
            Some(false) if date != today => break,
            _ => {}
        }
        date = before(date, 1);
    }
    count
}

pub fn current_streak(goal: &Goal, today: NaiveDate) -> usize {
    let mut date = if goal.check_ins.contains(&today) { today } else { before(today, 1) };
    let mut count = 0;
    while goal.check_ins.contains(&date) && goal.active_on(date) {
        count += 1;
        date = before(date, 1);
    }
    count
}

/// (days done, days so far) up to and including today.
pub fn progress(goal: &Goal, today: NaiveDate) -> (usize, usize) {
    let last = goal.end.map_or(today, |end| end.min(today));
    if today < goal.start || last < goal.start {
        return (0, 0);
    }
    (goal.check_ins.range(goal.start..=last).count(), (last - goal.start).num_days() as usize + 1)
}

#[cfg(test)]
mod tests {
    use serde_json::{json, Value};

    use super::*;
    use crate::{
        codec,
        goal::tests::{day, goal},
    };

    #[test]
    fn every_shared_example_matches() {
        let folder = concat!(env!("CARGO_MANIFEST_DIR"), "/../fixtures/days");
        let mut files = 0;
        for entry in std::fs::read_dir(folder).unwrap() {
            let path = entry.unwrap().path();
            let json: Value = serde_json::from_str(&std::fs::read_to_string(&path).unwrap()).unwrap();
            let goals = codec::decode(&json["goals"].to_string());
            let today = day(json["today"].as_str().unwrap());
            let fill = day_fill(day(json["date"].as_str().unwrap()), &goals, today);
            let actual = json!({
                "active": fill.as_ref().map(|f| f.active),
                "colors": fill.as_ref().map_or(vec![], |f| f.colors.clone()),
                "showedUp": showed_up(&goals, today, 21),
                "dayStreak": day_streak(&goals, today),
                "count": fill.as_ref().map_or(copy::empty_state(&goals).into(), copy::count),
                "line": fill.as_ref().map_or("", copy::line),
            });
            assert_eq!(actual, json["expect"], "{}", path.display());
            files += 1;
        }
        assert!(files > 0);
    }

    #[test]
    fn one_goal_streak_and_progress() {
        let ticks = ["2026-10-01", "2026-10-03", "2026-10-04"].map(day);
        let g = Goal { check_ins: ticks.into(), end: Some(day("2026-10-08")), ..goal("a") };
        assert_eq!(current_streak(&g, day("2026-10-05")), 2);
        assert_eq!(current_streak(&g, day("2026-10-06")), 0);
        assert_eq!(progress(&g, day("2026-10-05")), (3, 5));
        assert_eq!(progress(&g, day("2026-10-20")), (3, 8));
        assert_eq!(progress(&g, day("2026-09-20")), (0, 0));
    }
}
