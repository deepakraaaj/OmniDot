# Turns text into a sound file with the Kokoro voices. Run by OmniDot with the Python that install-voice.sh sets up.
import os, sys, wave
import numpy as np
from kokoro_onnx import Kokoro

folder, voice, out, text = sys.argv[1:]
kokoro = Kokoro(os.path.join(folder, "model.onnx"), os.path.join(folder, "voices.bin"))
sound, rate = kokoro.create(text, voice=voice, speed=1.0, lang="en-gb" if voice.startswith("b") else "en-us")
sound = np.concatenate([sound * min(1.0, 0.9 / max(abs(sound).max(), 1e-6)), np.zeros(rate // 5, dtype=sound.dtype)])
with wave.open(out + ".part", "wb") as f:
    f.setnchannels(1)
    f.setsampwidth(2)
    f.setframerate(rate)
    f.writeframes((sound * 32767).astype("<i2").tobytes())
os.replace(out + ".part", out)
