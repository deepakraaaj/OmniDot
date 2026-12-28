//! Texts, default colours and today's rows. Mirrors `VesselCopy.kt`, `GoalPalette.kt` and `WidgetModel.kt`.

use chrono::NaiveDate;

use crate::{days::DayFill, goal::Goal};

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

pub fn color_of(goal: &Goal, index: usize) -> i32 {
    goal.color.unwrap_or(PALETTE[index % PALETTE.len()])
}

/// The first palette colour no goal uses; once all are taken, goes round by goal count.
pub fn next_free(goals: &[Goal]) -> i32 {
    let free = PALETTE.into_iter().find(|c| goals.iter().all(|g| g.color != Some(*c)));
    free.unwrap_or(PALETTE[goals.len() % PALETTE.len()])
}

pub fn count(fill: &DayFill) -> String {
    if fill.done() >= fill.active { "Full today".into() } else { format!("{} of {} today", fill.done(), fill.active) }
}

pub fn line(fill: &DayFill) -> &'static str {
    let (done, all) = (fill.done(), fill.active);
    if done >= all {
        "Every goal done today"
    } else if done == 0 {
        "A fresh start. Tap a goal when it's done"
    } else if all - done == 1 {
        "One more and you are full"
    } else if done * 2 < all {
        "A start. It counts"
    } else if done * 2 == all {
        "Halfway full. You showed up"
    } else {
        "Past halfway. Keep going"
    }
}

pub fn empty_state(goals: &[Goal]) -> &'static str {
    if goals.iter().any(|g| !g.archived) { "Nothing planned today" } else { "Add a goal" }
}

#[derive(Clone, Debug, PartialEq)]
pub struct Row {
    pub id: String,
    pub title: String,
    pub done: bool,
}

/// Today's checklist: one row for each active goal, in goal order.
pub fn widget_model(goals: &[Goal], today: NaiveDate) -> Vec<Row> {
    let active = goals.iter().filter(|g| g.active_on(today));
    active.map(|g| Row { id: g.id.clone(), title: g.title.clone(), done: g.check_ins.contains(&today) }).collect()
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
    fn rows_are_todays_active_goals_in_order() {
        let today = day("2026-10-12");
        let done = Goal { check_ins: [today].into(), ..goal("c") };
        let later = Goal { start: day("2026-10-13"), ..goal("b") };
        let rows = widget_model(&[Goal { archived: true, ..goal("a") }, later, done, goal("d")], today);
        assert_eq!(rows.iter().map(|r| (r.id.as_str(), r.done)).collect::<Vec<_>>(), [("c", true), ("d", false)]);
    }
}
