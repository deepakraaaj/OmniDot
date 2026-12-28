//! A goal's progress and streak. Mirrors `GoalDays.kt`.

use chrono::{Days, NaiveDate};

use crate::goal::Goal;

fn before(date: NaiveDate, days: u64) -> NaiveDate {
    date - Days::new(days)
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
        codec, copy,
        goal::tests::{day, goal},
    };

    #[test]
    fn every_shared_example_matches() {
        let folder = concat!(env!("CARGO_MANIFEST_DIR"), "/../fixtures/days");
        let mut files = 0;
        for entry in std::fs::read_dir(folder).unwrap() {
            let path = entry.unwrap().path();
            let json: Value = serde_json::from_str(&std::fs::read_to_string(&path).unwrap()).unwrap();
            let goals = json["goals"].as_array().unwrap().iter().filter_map(codec::decode_one).collect::<Vec<_>>();
            let today = day(json["today"].as_str().unwrap());
            let rows = copy::widget_model(&goals, today).into_iter().map(|r| json!([r.id, r.done]));
            let stats = goals.iter().map(|g| {
                let (done, of) = progress(g, today);
                json!([done, of, current_streak(g, today)])
            });
            let actual = json!({
                "rows": Value::from_iter(rows),
                "empty": copy::empty_state(&goals),
                "stats": Value::from_iter(stats),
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
