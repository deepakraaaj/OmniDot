//! Goals as JSON, in the phone's format. Mirrors `GoalCodec.kt`.

use std::collections::BTreeMap;

use chrono::NaiveDate;
use serde_json::{json, Map, Value};

use crate::goal::{Goal, Tier};

const ICONS: &[&str] = &[
    "RUN", "WALK", "HIKE", "BIKE", "SWIM", "GYM", "YOGA", "MEDITATE", "SLEEP", "WATER", "FOOD", "COFFEE", "BOOK",
    "STUDY", "WRITE", "CODE", "MUSIC", "ART", "SAVE_MONEY", "WORK", "CALL", "FAMILY", "HEART", "SMILE", "CLEAN",
    "PLANT", "SUN", "MOON", "TARGET", "STAR", "TROPHY", "MOUNTAIN", "WAVES", "TIME", "CALENDAR", "HEALTH",
];

pub fn encode(goals: &[Goal]) -> String {
    Value::Array(goals.iter().map(encode_one).collect()).to_string()
}

fn encode_one(g: &Goal) -> Value {
    let mut out = Map::new();
    let mut put = |key: &str, value: Value| drop(out.insert(key.into(), value));
    put("id", json!(g.id));
    put("title", json!(g.title));
    put("emoji", json!(g.emoji));
    put("tier", json!(match g.tier {
        Tier::Small => "SMALL",
        Tier::Medium => "MEDIUM",
        Tier::Big => "BIG",
    }));
    put("start", json!(g.start.to_string()));
    if let Some(end) = g.end {
        put("end", json!(end.to_string()));
    }
    put("checkIns", g.check_ins.iter().map(|d| json!(d.to_string())).collect());
    put("archived", json!(g.archived));
    if let Some(color) = g.color {
        put("color", json!(color));
    }
    if let Some(icon) = &g.icon {
        put("icon", json!(icon));
    }
    if !g.check_in_at.is_empty() {
        put("checkInAt", g.check_in_at.iter().map(|(d, t)| (d.to_string(), json!(t))).collect());
    }
    if let Some(note) = g.note.as_ref().filter(|n| !n.trim().is_empty()) {
        put("note", json!(note));
    }
    if !g.day_notes.is_empty() {
        put("dayNotes", g.day_notes.iter().map(|(d, t)| (d.to_string(), json!(t))).collect());
    }
    Value::Object(out)
}

/// True when `raw` cannot be read at all, as opposed to empty or partly bad.
pub fn is_corrupt(raw: &str) -> bool {
    !raw.trim().is_empty() && serde_json::from_str::<Vec<Value>>(raw).is_err()
}

/// Unreadable goals are left out; unreadable ticks, times and notes are left out of their goal.
pub fn decode(raw: &str) -> Vec<Goal> {
    let items: Vec<Value> = serde_json::from_str(raw).unwrap_or_default();
    items.iter().filter_map(decode_one).collect()
}

fn date(text: &str) -> Option<NaiveDate> {
    // chrono also accepts forms such as 2026-1-2, which the phone rejects.
    text.parse::<NaiveDate>().ok().filter(|d| d.to_string() == text)
}

fn dated<T>(value: &Value, read: impl Fn(&Value) -> Option<T>) -> BTreeMap<NaiveDate, T> {
    let entries = value.as_object().into_iter().flatten();
    entries.filter_map(|(key, value)| Some((date(key)?, read(value)?))).collect()
}

fn decode_one(item: &Value) -> Option<Goal> {
    let text = |key: &str| item[key].as_str().filter(|s| !s.trim().is_empty());
    let (tier, emoji) = match item["tier"].as_str() {
        Some("MEDIUM") => (Tier::Medium, "\u{1F30A}"),
        Some("BIG") => (Tier::Big, "\u{26F0}\u{FE0F}"),
        _ => (Tier::Small, "\u{1F331}"),
    };
    Some(Goal {
        id: text("id")?.into(),
        title: text("title").unwrap_or("Goal").into(),
        emoji: text("emoji").unwrap_or(emoji).into(),
        tier,
        start: date(text("start")?)?,
        end: match text("end") {
            Some(end) => Some(date(end)?),
            None => None,
        },
        check_ins: item["checkIns"].as_array().into_iter().flatten().filter_map(|d| date(d.as_str()?)).collect(),
        archived: item["archived"].as_bool().unwrap_or(false),
        color: item["color"].as_i64().and_then(|c| c.try_into().ok()),
        check_in_at: dated(&item["checkInAt"], Value::as_i64),
        icon: text("icon").filter(|i| ICONS.contains(i)).map(Into::into),
        note: text("note").map(Into::into),
        day_notes: dated(&item["dayNotes"], |v| v.as_str().filter(|s| !s.trim().is_empty()).map(Into::into)),
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::goal::tests::{day, goal};

    #[test]
    fn every_field_survives_a_round_trip() {
        let d = day("2026-10-02");
        let full = Goal {
            tier: Tier::Big,
            end: Some(day("2026-12-31")),
            check_ins: [d].into(),
            check_in_at: [(d, 1_764_583_200_000)].into(),
            archived: true,
            color: Some(0xFF6ED48A_u32 as i32),
            icon: Some("RUN".into()),
            note: Some("Before 8 am / \"early\"".into()),
            day_notes: [(d, "மழை".into())].into(),
            ..goal("a")
        };
        let list = vec![full, goal("b")];
        assert_eq!(decode(&encode(&list)), list);
    }

    #[test]
    fn blank_or_garbage_gives_an_empty_list() {
        assert_eq!(decode(""), vec![]);
        assert_eq!(decode("not json"), vec![]);
    }

    #[test]
    fn only_unparseable_text_counts_as_corrupt() {
        assert!(!is_corrupt(""));
        assert!(!is_corrupt("[]"));
        assert!(is_corrupt("{broken"));
        assert!(is_corrupt("{}"));
    }

    #[test]
    fn bad_entries_are_dropped_while_good_ones_survive() {
        let list = decode(
            r#"[{"id":"bad","title":"x","start":"not-a-date"}, {"id":"","start":"2026-10-01"}, 5,
            {"id":"ok","title":" ","tier":"WHAT","start":"2026-10-01","icon":"BOGUS","checkIns":["2026-10-02","oops"],
             "checkInAt":{"2026-10-02":5,"oops":6,"2026-10-03":"x"},"dayNotes":{"2026-10-02":" "}}]"#,
        );
        let d = day("2026-10-02");
        let ok = Goal {
            title: "Goal".into(),
            emoji: "\u{1F331}".into(),
            check_ins: [d].into(),
            check_in_at: [(d, 5)].into(),
            ..goal("ok")
        };
        assert_eq!(list, vec![ok]);
    }
}
