#!/usr/bin/env python3
"""
Generates the original audio cues used by Hawk Eye 3.0.

All sounds are synthesised here (no third party audio), so the project ships
only self-made assets. Run: python3 tools/generate_audio.py
"""
import math
import os
import random
import struct
import wave

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "app/src/main/res/raw")
RATE = 22050


def save(name, samples):
    os.makedirs(OUT, exist_ok=True)
    path = os.path.join(OUT, name)
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        data = b"".join(struct.pack("<h", max(-32767, min(32767, int(s * 32767)))) for s in samples)
        w.writeframes(data)
    print("wrote", os.path.relpath(path, ROOT), len(samples) / RATE, "s")


def shot():
    n = int(RATE * 0.45)
    out = []
    for i in range(n):
        t = i / RATE
        env = math.exp(-t * 18)
        body = math.sin(2 * math.pi * 85 * t) * math.exp(-t * 9)
        noise = (random.random() * 2 - 1) * env
        out.append(0.55 * noise + 0.45 * body)
    return out


def hit():
    n = int(RATE * 0.18)
    return [0.4 * math.sin(2 * math.pi * 1150 * (i / RATE)) * math.exp(-(i / RATE) * 26) for i in range(n)]


def civilian_hit():
    n = int(RATE * 0.6)
    out = []
    for i in range(n):
        t = i / RATE
        base = math.sin(2 * math.pi * 160 * t) * 0.5
        mod = 0.5 + 0.5 * math.sin(2 * math.pi * 14 * t)
        out.append(0.5 * base * mod * math.exp(-t * 4))
    return out


def tap():
    n = int(RATE * 0.07)
    out = []
    for i in range(n):
        t = i / RATE
        out.append(0.35 * math.sin(2 * math.pi * 1400 * t) * math.exp(-t * 60))
    return out


def ambient(seconds=8.0):
    n = int(RATE * seconds)
    out = []
    low = 0.0
    for i in range(n):
        white = random.random() * 2 - 1
        low = low * 0.97 + white * 0.03
        gust = 0.55 + 0.45 * math.sin(2 * math.pi * 0.11 * (i / RATE))
        out.append(low * 2.4 * gust)
    # fade edges so the loop is seamless
    fade = int(RATE * 0.5)
    for i in range(fade):
        out[i] *= i / fade
        out[-1 - i] *= i / fade
    return out


if __name__ == "__main__":
    save("sfx_shot.wav", shot())
    save("sfx_hit.wav", hit())
    save("sfx_civilian.wav", civilian_hit())
    save("sfx_ui.wav", tap())
    save("amb_wind.wav", ambient())
