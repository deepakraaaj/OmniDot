//! When each thing last changed, and combining two copies of the goals. Mirrors `SyncRecorder.kt`, `SyncMerge.kt`
//! and `SyncCodec.kt`; `fixtures/merge` holds both to the same answers.

use std::collections::{BTreeMap, BTreeSet};

use chrono::NaiveDate;
use serde_json::{json, Map, Value};

use crate::{
    codec,
    goal::{Goal, Tier},
};

/// Times are milliseconds since 1970. A tick's own time is the goal's `check_in_at`, or 0 when it has none.
#[derive(Clone, Debug, Default, PartialEq)]
pub struct Stamps {
    pub edited: i64,
    pub deleted: Option<i64>,
    pub unticks: BTreeMap<NaiveDate, i64>,
    /// Day notes, including removed ones.
    pub notes: BTreeMap<NaiveDate, i64>,
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct SyncState {
    pub goals: Vec<Goal>,
    /// Deleted goals, by id. They still take part in merging, so an undo elsewhere brings back every tick.
    pub trash: BTreeMap<String, Goal>,
    pub stamps: BTreeMap<String, Stamps>,
}

impl SyncState {
    fn stamps_of(&self, id: &str) -> Stamps {
        self.stamps.get(id).cloned().unwrap_or_default()
    }

    fn find(&self, id: &str) -> Option<&Goal> {
        self.goals.iter().find(|g| g.id == id).or_else(|| self.trash.get(id))
    }

    fn put_stamps(&mut self, id: &str, stamps: Stamps) {
        if stamps == Stamps::default() {
            self.stamps.remove(id);
        } else {
            self.stamps.insert(id.into(), stamps);
        }
    }
}

/// Everything about a goal that is edited as one unit, as text both apps build the same way.
fn details(g: &Goal) -> String {
    let tier = match g.tier {
        Tier::Small => "SMALL",
        Tier::Medium => "MEDIUM",
        Tier::Big => "BIG",
    };
    let date = |d: Option<NaiveDate>| d.map(|d| d.to_string()).unwrap_or_default();
    [
        g.title.clone(),
        g.emoji.clone(),
        tier.into(),
        date(Some(g.start)),
        date(g.end),
        g.archived.to_string(),
        g.color.map(|c| c.to_string()).unwrap_or_default(),
        g.icon.clone().unwrap_or_default(),
        g.note.clone().unwrap_or_default(),
    ]
    .join("\0")
}

/// The state after the user changed the goals to `after`. Every change is stamped later than what it replaces,
/// even if the clock moved back.
pub fn record(before: &SyncState, after: Vec<Goal>, now: i64) -> SyncState {
    let mut next = SyncState { goals: Vec::new(), trash: before.trash.clone(), stamps: before.stamps.clone() };
    let kept: BTreeSet<&str> = after.iter().map(|g| g.id.as_str()).collect();
    for goal in before.goals.iter().filter(|g| !kept.contains(g.id.as_str())) {
        let mut stamps = before.stamps_of(&goal.id);
        stamps.deleted = Some(now.max(stamps.edited + 1).max(stamps.deleted.unwrap_or(0) + 1));
        next.put_stamps(&goal.id, stamps);
        next.trash.insert(goal.id.clone(), goal.clone());
    }
    for mut goal in after {
        let mut stamps = before.stamps_of(&goal.id);
        let old = before.find(&goal.id);
        let restored = next.trash.remove(&goal.id);
        if let Some(kept) = &restored {
            // The other device may have added to it since it was deleted.
            goal.check_ins = kept.check_ins.clone();
            goal.check_in_at = kept.check_in_at.clone();
            goal.day_notes = kept.day_notes.clone();
        }
        if restored.is_some() || old.is_none_or(|old| details(old) != details(&goal)) {
            stamps.edited = now.max(stamps.edited + 1).max(stamps.deleted.unwrap_or(0) + 1);
        }
        let no_ticks = BTreeSet::new();
        let old_ticks = old.map_or(&no_ticks, |g| &g.check_ins);
        for day in goal.check_ins.difference(old_ticks) {
            let at = goal.check_in_at.get(day).copied().unwrap_or(now);
            let after_untick = stamps.unticks.remove(day).map_or(at, |t| at.max(t + 1));
            goal.check_in_at.insert(*day, after_untick);
        }
        for day in old_ticks.difference(&goal.check_ins) {
            let ticked = old.and_then(|g| g.check_in_at.get(day)).copied().unwrap_or(0);
            stamps.unticks.insert(*day, now.max(ticked + 1));
        }
        let no_notes = BTreeMap::new();
        let old_notes = old.map_or(&no_notes, |g| &g.day_notes);
        let days: BTreeSet<&NaiveDate> = old_notes.keys().chain(goal.day_notes.keys()).collect();
        for day in days {
            if old_notes.get(day) != goal.day_notes.get(day) {
                let previous = stamps.notes.get(day).copied().unwrap_or(0);
                stamps.notes.insert(*day, now.max(previous + 1));
            }
        }
        next.put_stamps(&goal.id, stamps);
        next.goals.push(goal);
    }
    next
}

/// Combines two copies: for each tick, note, set of details and deletion, the newer change wins. The phone's
/// order is kept, with goals new to it at the end.
pub fn merge(phone: &SyncState, other: &SyncState) -> SyncState {
    let mut out = SyncState::default();
    let mut combine = |id: &str| {
        let (goal, stamps) = match (phone.find(id), other.find(id)) {
            (Some(a), Some(b)) => merge_goal((a, phone.stamps_of(id)), (b, other.stamps_of(id))),
            (Some(a), None) => (a.clone(), phone.stamps_of(id)),
            (None, Some(b)) => (b.clone(), other.stamps_of(id)),
            (None, None) => unreachable!("the id came from one of them"),
        };
        if stamps.deleted.is_some_and(|t| t >= stamps.edited) {
            out.trash.insert(id.into(), goal);
        } else {
            out.goals.push(goal);
        }
        out.put_stamps(id, stamps);
    };
    let mut seen = BTreeSet::new();
    let live = phone.goals.iter().chain(&other.goals).map(|g| &g.id);
    for id in live.chain(phone.trash.keys()).chain(other.trash.keys()) {
        if seen.insert(id) {
            combine(id);
        }
    }
    out
}

fn merge_goal((a, sa): (&Goal, Stamps), (b, sb): (&Goal, Stamps)) -> (Goal, Stamps) {
    let newer = if (sb.edited, details(b)) > (sa.edited, details(a)) { b } else { a };
    let mut goal = Goal {
        check_ins: BTreeSet::new(),
        check_in_at: BTreeMap::new(),
        day_notes: BTreeMap::new(),
        ..newer.clone()
    };
    let mut stamps = Stamps { edited: sa.edited.max(sb.edited), deleted: sa.deleted.max(sb.deleted), ..Default::default() };

    // (time, ticked): on equal times a tick beats an untick. A day never touched has time -1.
    let tick = |g: &Goal, s: &Stamps, day: &NaiveDate| match g.check_ins.contains(day) {
        true => (g.check_in_at.get(day).copied().unwrap_or(0), true),
        false => (s.unticks.get(day).copied().unwrap_or(-1), false),
    };
    let days: BTreeSet<NaiveDate> =
        a.check_ins.iter().chain(&b.check_ins).chain(sa.unticks.keys()).chain(sb.unticks.keys()).copied().collect();
    for day in days {
        let (time, ticked) = tick(a, &sa, &day).max(tick(b, &sb, &day));
        if !ticked {
            stamps.unticks.insert(day, time);
            continue;
        }
        goal.check_ins.insert(day);
        if time > 0 {
            goal.check_in_at.insert(day, time);
        }
    }

    let note = |g: &Goal, s: &Stamps, day: &NaiveDate| {
        let text = g.day_notes.get(day).cloned().unwrap_or_default();
        (s.notes.get(day).copied().unwrap_or(if text.is_empty() { -1 } else { 0 }), text)
    };
    let days: BTreeSet<NaiveDate> =
        a.day_notes.keys().chain(b.day_notes.keys()).chain(sa.notes.keys()).chain(sb.notes.keys()).copied().collect();
    for day in days {
        let (time, text) = note(a, &sa, &day).max(note(b, &sb, &day));
        if time > 0 {
            stamps.notes.insert(day, time);
        }
        if !text.is_empty() {
            goal.day_notes.insert(day, text);
        }
    }
    (goal, stamps)
}

pub fn to_json(state: &SyncState) -> Value {
    let times = |m: &BTreeMap<NaiveDate, i64>| -> Value { m.iter().map(|(d, t)| (d.to_string(), json!(t))).collect() };
    let stamps: Map<String, Value> = state
        .stamps
        .iter()
        .map(|(id, s)| {
            let mut out = json!({ "edited": s.edited, "unticks": times(&s.unticks), "notes": times(&s.notes) });
            if let Some(t) = s.deleted {
                out["deleted"] = json!(t);
            }
            (id.clone(), out)
        })
        .collect();
    let trash: Vec<Value> = state.trash.values().map(codec::encode_one).collect();
    let goals: Vec<Value> = state.goals.iter().map(codec::encode_one).collect();
    json!({ "v": 1, "goals": goals, "trash": trash, "stamps": stamps })
}

/// `None` if any goal or time cannot be read: half a state must never be merged.
pub fn from_json(json: &Value) -> Option<SyncState> {
    if json["v"] != 1 {
        return None;
    }
    let goals = |key: &str| json[key].as_array()?.iter().map(codec::decode_one).collect::<Option<Vec<Goal>>>();
    let times = |value: &Value| -> Option<BTreeMap<NaiveDate, i64>> {
        value.as_object()?.iter().map(|(d, t)| Some((codec::date(d)?, t.as_i64()?))).collect()
    };
    let mut state = SyncState { goals: goals("goals")?, ..Default::default() };
    let trash = goals("trash")?;
    let ids: BTreeSet<&str> = state.goals.iter().chain(&trash).map(|g| g.id.as_str()).collect();
    if ids.len() != state.goals.len() + trash.len() {
        return None;
    }
    state.trash = trash.into_iter().map(|g| (g.id.clone(), g)).collect();
    for (id, s) in json["stamps"].as_object()? {
        let deleted = match &s["deleted"] {
            Value::Null => None,
            t => Some(t.as_i64()?),
        };
        let (unticks, notes) = (times(&s["unticks"])?, times(&s["notes"])?);
        state.put_stamps(id, Stamps { edited: s["edited"].as_i64()?, deleted, unticks, notes });
    }
    Some(state)
}

#[cfg(test)]
pub mod tests {
    use super::*;
    use crate::goal::{
        self,
        tests::{day, goal},
    };

    fn state(goals: Vec<Goal>) -> SyncState {
        SyncState { goals, ..Default::default() }
    }

    #[test]
    fn every_shared_example_matches() {
        let mut files = 0;
        for entry in std::fs::read_dir(concat!(env!("CARGO_MANIFEST_DIR"), "/../fixtures/merge")).unwrap() {
            let path = entry.unwrap().path();
            let json: Value = serde_json::from_str(&std::fs::read_to_string(&path).unwrap()).unwrap();
            let read = |key: &str| from_json(&json[key]).unwrap_or_else(|| panic!("{key} in {}", path.display()));
            let merged = merge(&read("phone"), &read("other"));
            assert_eq!(merged, read("expect"), "{}", path.display());
            files += 1;
        }
        assert!(files > 0);
    }

    #[test]
    fn undoing_a_delete_keeps_what_arrived_meanwhile() {
        let today = day("2026-10-12");
        let start = state(vec![goal("a")]);
        let deleted = record(&start, vec![], 50);
        let ticked = goal::toggle(start.goals.clone(), "a", today, today, 40);
        let phone = record(&start, goal::set_day_note(ticked, "a", today, "Hi", today), 40);
        let restored = record(&merge(&phone, &deleted), start.goals.clone(), 60);
        assert_eq!(restored.goals, phone.goals);
        assert!(restored.stamps["a"].unticks.is_empty());
    }

    #[test]
    fn each_change_stamps_only_itself() {
        let today = day("2026-10-12");
        let start = state(vec![goal("a"), goal("b")]);
        assert_eq!(record(&start, start.goals.clone(), 50), start);

        let ticked = record(&start, goal::toggle(start.goals.clone(), "a", today, today, 50), 50);
        assert_eq!(ticked.goals[0].check_in_at[&today], 50);
        assert!(ticked.stamps.is_empty(), "a tick carries its own time");

        let noted = record(&start, goal::set_day_note(start.goals.clone(), "a", today, "Hi", today), 50);
        assert_eq!(noted.stamps["a"], Stamps { notes: [(today, 50)].into(), ..Default::default() });

        let renamed = record(&start, goal::upsert(start.goals.clone(), Goal { title: "New".into(), ..goal("a") }), 50);
        assert_eq!(renamed.stamps["a"], Stamps { edited: 50, ..Default::default() });
        assert_eq!(renamed.stamps.len(), 1);

        let deleted = record(&start, goal::remove(start.goals.clone(), "a"), 50);
        assert_eq!(deleted.stamps["a"], Stamps { deleted: Some(50), ..Default::default() });
        assert_eq!(deleted.trash["a"], goal("a"));
        let restored = record(&deleted, start.goals.clone(), 40);
        assert_eq!(restored.stamps["a"], Stamps { edited: 51, deleted: Some(50), ..Default::default() });
        assert!(restored.trash.is_empty());
    }

    #[test]
    fn clock_moved_back_still_wins() {
        let today = day("2026-10-12");
        let ticked = record(&state(vec![goal("a")]), goal::toggle(vec![goal("a")], "a", today, today, 1000), 1000);
        let unticked = record(&ticked, goal::toggle(ticked.goals.clone(), "a", today, today, 500), 500);
        assert_eq!(unticked.stamps["a"].unticks[&today], 1001);
        assert!(merge(&ticked, &unticked).goals[0].check_ins.is_empty());
        let again = record(&unticked, goal::toggle(unticked.goals.clone(), "a", today, today, 400), 400);
        assert_eq!(again.goals[0].check_in_at[&today], 1002);
        assert!(merge(&unticked, &again).goals[0].check_ins.contains(&today));
    }

    #[test]
    fn unreadable_states_are_rejected_whole() {
        let good = to_json(&state(vec![goal("a"), goal("b")]));
        assert!(from_json(&good).is_some());
        for (path, bad) in [("/v", json!(2)), ("/goals/1/start", json!("soon")), ("/goals/1/id", json!("a")), ("/stamps", json!({"a": {"edited": "x"}}))] {
            let mut json = good.clone();
            *json.pointer_mut(path).unwrap() = bad;
            assert_eq!(from_json(&json), None, "{path}");
        }
    }

    /// A small repeatable random sequence.
    struct Random(u64);

    impl Random {
        fn below(&mut self, n: u64) -> u64 {
            self.0 = self.0.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
            (self.0 >> 33) % n
        }
    }

    fn random_state(r: &mut Random) -> SyncState {
        let today = day("2026-10-12");
        let mut s = state(vec![]);
        for _ in 0..12 {
            let id = ["a", "b", "c"][r.below(3) as usize];
            let now = r.below(6) as i64 + 1;
            let date = day(["2026-10-10", "2026-10-11"][r.below(2) as usize]);
            let list = s.goals.clone();
            let after = match r.below(5) {
                0 => goal::remove(list, id),
                1 => goal::set_day_note(list, id, date, ["", "x", "y"][r.below(3) as usize], today),
                2 => {
                    let base = s.find(id).cloned().unwrap_or_else(|| goal(id));
                    goal::upsert(list, Goal { title: format!("T{}", r.below(3)), ..base })
                }
                _ => goal::toggle(list, id, date, today, now),
            };
            s = record(&s, after, now);
        }
        s
    }

    #[test]
    fn any_order_and_repeats_give_the_same_result() {
        let sorted = |mut s: SyncState| {
            s.goals.sort_by(|a, b| a.id.cmp(&b.id));
            s
        };
        let mut r = Random(7);
        for _ in 0..1000 {
            let [a, b, c] = [0; 3].map(|_| random_state(&mut r));
            let expected = sorted(merge(&merge(&a, &b), &c));
            assert_eq!(sorted(merge(&a, &merge(&b, &c))), expected);
            assert_eq!(sorted(merge(&merge(&c, &a), &b)), expected);
            assert_eq!(sorted(merge(&expected, &b)), expected);
            assert_eq!(from_json(&to_json(&expected)), Some(expected));
        }
    }
}
