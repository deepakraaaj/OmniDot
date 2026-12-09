package com.omnidot.lockwords

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate

object LockLineCodec {
    fun encode(lines: List<LockLine>): String = JSONArray().apply {
        lines.forEach { line ->
            put(JSONObject().apply {
                put("id", line.id)
                put("text", line.text)
                put("pin", JSONObject().apply {
                    when (val pin = line.pin) {
                        LinePin.Any -> put("type", "any")
                        is LinePin.Weekdays -> {
                            put("type", "weekdays")
                            put("days", JSONArray(pin.days.sorted().map { it.name }))
                        }
                        is LinePin.OnDate -> {
                            put("type", "date")
                            put("date", pin.date.toString())
                        }
                    }
                })
            })
        }
    }.toString()

    fun decode(json: String?): List<LockLine> {
        if (json.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            runCatching { decodeOne(array.getJSONObject(index)) }.getOrNull()
        }
    }

    private fun decodeOne(item: JSONObject): LockLine? {
        val id = item.optString("id")
        if (id.isBlank()) return null
        val text = LockLine.clean(item.optString("text"))
        if (text.isBlank()) return null
        return LockLine(id, text, decodePin(item.optJSONObject("pin")))
    }

    /** A missing pin or type means [LinePin.Any]; an unrecognised type throws, so the entry is skipped. */
    private fun decodePin(pin: JSONObject?): LinePin = when (pin?.optString("type")?.ifBlank { null }) {
        "weekdays" -> {
            val days = pin.optJSONArray("days")
            val set = if (days == null) emptySet() else (0 until days.length())
                .mapNotNull { runCatching { DayOfWeek.valueOf(days.getString(it)) }.getOrNull() }
                .toSet()
            if (set.isEmpty()) LinePin.Any else LinePin.Weekdays(set)
        }
        "date" -> LinePin.OnDate(LocalDate.parse(pin.getString("date")))
        "any", null -> LinePin.Any
        else -> error("Unknown pin type")
    }
}
