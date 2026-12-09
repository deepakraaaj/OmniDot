package com.omnidot.lockwords

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class LockLineCodecTest {
    @Test
    fun `round trip keeps every pin kind`() {
        val lines = listOf(
            LockLine("a", "Drink water"),
            LockLine("b", "Gym day", LinePin.Weekdays(setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY))),
            LockLine("c", "Mum's birthday", LinePin.OnDate(LocalDate.of(2026, 12, 12))),
        )
        assertEquals(lines, LockLineCodec.decode(LockLineCodec.encode(lines)))
    }

    @Test
    fun `blank lines are dropped`() {
        val raw = LockLineCodec.encode(listOf(LockLine("a", "   "), LockLine("b", "Keep")))
        assertEquals(listOf(LockLine("b", "Keep")), LockLineCodec.decode(raw))
    }

    @Test
    fun `newlines collapse`() {
        assertEquals("a b", LockLine.clean("a\n\n b "))
    }

    @Test
    fun `text over 90 chars is cut to 90`() {
        val long = "x".repeat(120)
        assertEquals(90, LockLine.clean(long).length)
        val decoded = LockLineCodec.decode(LockLineCodec.encode(listOf(LockLine("a", long))))
        assertEquals("x".repeat(90), decoded.single().text)
    }

    @Test
    fun `empty weekdays decode as any`() {
        val raw = """[{"id":"a","text":"Hi","pin":{"type":"weekdays","days":[]}}]"""
        assertEquals(listOf(LockLine("a", "Hi", LinePin.Any)), LockLineCodec.decode(raw))
    }

    @Test
    fun `bad entries are skipped and unknown fields ignored`() {
        val raw = """[
          {"id":"bad","text":"x","pin":{"type":"date","date":"nope"}},
          {"text":"no id"},
          {"id":"ok","text":"Fine","extra":42,"pin":{"type":"any","more":true}}
        ]"""
        assertEquals(listOf(LockLine("ok", "Fine")), LockLineCodec.decode(raw))
    }

    @Test
    fun `unknown pin type skips the entry, missing type is any`() {
        val raw = """[
          {"id":"u","text":"Later","pin":{"type":"monthly"}},
          {"id":"m","text":"Plain","pin":{}}
        ]"""
        assertEquals(listOf(LockLine("m", "Plain")), LockLineCodec.decode(raw))
    }

    @Test
    fun `cut at 90 never leaves half a surrogate pair`() {
        val raw = "x".repeat(89) + "😀"
        assertEquals("x".repeat(89), LockLine.clean(raw))
    }

    @Test
    fun `malformed json gives empty list`() {
        assertEquals(emptyList<LockLine>(), LockLineCodec.decode("{oops"))
    }

    @Test
    fun `null gives empty list`() {
        assertEquals(emptyList<LockLine>(), LockLineCodec.decode(null))
    }

    @Test
    fun `watermark is trimmed, one line and cut to 20`() {
        assertEquals("my name", Watermark.clean("  my\n\t name  "))
        assertEquals("x".repeat(20), Watermark.clean("x".repeat(30)))
        // A cut that lands just after a space leaves no trailing space.
        assertEquals("x".repeat(19), Watermark.clean("x".repeat(19) + " yz"))
    }

    @Test
    fun `watermark cut never splits an emoji at the boundary`() {
        val raw = "x".repeat(19) + "\uD83D\uDE00" // the emoji's high surrogate is character 20
        assertEquals("x".repeat(19), Watermark.clean(raw))
    }
}
