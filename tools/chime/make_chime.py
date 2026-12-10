#!/usr/bin/env python3
"""Writes app/src/main/res/raw/omnidot_chime.wav: the OmniDot notification chime.

0.9 s, mono, 22050 Hz, 16-bit PCM. Two sine notes (E6 then A6), each with an exponential decay,
a soft second harmonic and a 5 ms fade-in. Standard library only.

Run from the repo root:  python3 tools/chime/make_chime.py
"""
import math
import struct
import wave

RATE = 22050
DURATION = 0.9
OUT = "app/src/main/res/raw/omnidot_chime.wav"

NOTES = [(1318.51, 0.0), (1760.00, 0.22)]  # (frequency Hz, start seconds): E6, A6
DECAY = 5.5          # exponential decay rate per second
HARMONIC = 0.25      # level of the second harmonic
FADE_IN = 0.005      # seconds
PEAK = 0.55          # overall level, leaves headroom


def sample(t):
    total = 0.0
    for freq, start in NOTES:
        dt = t - start
        if dt < 0:
            continue
        env = math.exp(-DECAY * dt) * min(1.0, dt / FADE_IN)
        total += env * (math.sin(2 * math.pi * freq * dt) + HARMONIC * math.sin(4 * math.pi * freq * dt))
    return total


def main():
    n = int(RATE * DURATION)
    values = [sample(i / RATE) for i in range(n)]
    scale = PEAK * 32767 / max(abs(v) for v in values)
    # Short linear tail so the last samples reach zero.
    tail = int(0.02 * RATE)
    frames = bytearray()
    for i, v in enumerate(values):
        gain = min(1.0, (n - 1 - i) / tail)
        frames += struct.pack("<h", int(v * scale * gain))
    with wave.open(OUT, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(bytes(frames))


if __name__ == "__main__":
    main()
