//! Goals as JSON, in the phone's format. Mirrors `GoalCodec.kt`.

use std::collections::BTreeMap;

use chrono::NaiveDate;
use serde_json::{json, Map, Value};

use crate::{
    copy,
    goal::{Goal, Tier},
};

pub fn encode_one(g: &Goal) -> Value {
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

/// What the phone stores for a goal that has none.
pub fn default_emoji(tier: Tier) -> &'static str {
    match tier {
        Tier::Small => "\u{1F331}",
        Tier::Medium => "\u{1F30A}",
        Tier::Big => "\u{26F0}\u{FE0F}",
    }
}

pub fn date(text: &str) -> Option<NaiveDate> {
    // chrono also accepts forms such as 2026-1-2, which the phone rejects.
    text.parse::<NaiveDate>().ok().filter(|d| d.to_string() == text)
}

fn dated<T>(value: &Value, read: impl Fn(&Value) -> Option<T>) -> BTreeMap<NaiveDate, T> {
    let entries = value.as_object().into_iter().flatten();
    entries.filter_map(|(key, value)| Some((date(key)?, read(value)?))).collect()
}

/// `None` when the goal itself cannot be read. Unreadable ticks, times and notes are only left out.
pub fn decode_one(item: &Value) -> Option<Goal> {
    let text = |key: &str| item[key].as_str().filter(|s| !s.trim().is_empty());
    let tier = match item["tier"].as_str() {
        Some("MEDIUM") => Tier::Medium,
        Some("BIG") => Tier::Big,
        _ => Tier::Small,
    };
    Some(Goal {
        id: text("id")?.into(),
        title: text("title").unwrap_or("Goal").into(),
        emoji: text("emoji").unwrap_or(default_emoji(tier)).into(),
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
        icon: text("icon").filter(|i| copy::ICONS.iter().any(|(key, _)| key == i)).map(Into::into),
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
            day_notes: [(d, "Rainy".into())].into(),
            ..goal("a")
        };
        for g in [full, goal("b")] {
            assert_eq!(decode_one(&encode_one(&g)), Some(g));
        }
    }

    #[test]
    fn unreadable_goals_are_refused_and_small_faults_left_out() {
        for bad in [json!({"id":"a","title":"x","start":"not-a-date"}), json!({"id":"","start":"2026-10-01"}), json!(5)] {
            assert_eq!(decode_one(&bad), None);
        }
        let read = decode_one(&json!({"id":"ok","title":" ","tier":"WHAT","start":"2026-10-01","icon":"BOGUS",
            "checkIns":["2026-10-02","oops"],"checkInAt":{"2026-10-02":5,"oops":6,"2026-10-03":"x"},"dayNotes":{"2026-10-02":" "}}));
        let d = day("2026-10-02");
        let expected = Goal {
            title: "Goal".into(),
            emoji: "\u{1F331}".into(),
            check_ins: [d].into(),
            check_in_at: [(d, 5)].into(),
            ..goal("ok")
        };
        assert_eq!(read, Some(expected));
    }
}
