"""
Generates View-Once Wi-Fi's UI sounds (app/src/main/res/raw/sfx_*.wav).

Synthesised here (no third-party audio, no licensing): soft mallet/marimba-like tones in
C major pentatonic so every sound belongs to one family. Short, quiet, mono 44.1 kHz 16-bit.
Run:  python tools/make_sounds.py
"""
import math
import os
import random
import struct
import wave

SR = 44100
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "raw")

# Note frequencies (Hz)
C4, D4, E4, G4, A4 = 261.63, 293.66, 329.63, 392.00, 440.00
C5, D5, E5, G5, A5 = 523.25, 587.33, 659.25, 783.99, 880.00
C6, E6 = 1046.50, 1318.51
GS4 = 415.30


def mallet(freq, dur, amp=0.5, decay=6.0, bright=0.35):
    """Marimba-ish note: fundamental + inharmonic 3.93x partial that dies fast, soft attack."""
    n = int(SR * dur)
    out = []
    for i in range(n):
        t = i / SR
        attack = min(1.0, t / 0.004)                      # 4 ms attack, no click
        env = attack * math.exp(-decay * t)
        tone = math.sin(2 * math.pi * freq * t)
        tone += bright * math.exp(-decay * 3 * t) * math.sin(2 * math.pi * freq * 3.93 * t)
        tone += 0.12 * math.sin(2 * math.pi * freq * 2 * t)  # warmth
        out.append(amp * env * tone / (1.0 + bright + 0.12))
    return out


def soft_beep(freq, dur, amp=0.35):
    """Rounded sine beep with smooth in/out (for warnings: clear but not harsh)."""
    n = int(SR * dur)
    out = []
    for i in range(n):
        t = i / SR
        x = i / max(1, n - 1)
        env = math.sin(math.pi * x) ** 0.6
        out.append(amp * env * (math.sin(2 * math.pi * freq * t) + 0.2 * math.sin(2 * math.pi * freq * 2 * t)) / 1.2)
    return out


def click(dur=0.025, amp=0.28):
    """Tiny tactile click: a very short high mallet with a breath of noise."""
    rnd = random.Random(7)
    n = int(SR * dur)
    out = []
    for i in range(n):
        t = i / SR
        env = math.exp(-180 * t)
        out.append(amp * env * (0.7 * math.sin(2 * math.pi * 2400 * t) + 0.3 * (rnd.random() * 2 - 1)))
    return out


def silence(dur):
    return [0.0] * int(SR * dur)


def mix(*tracks):
    """Overlay (offset_seconds, samples) tracks."""
    length = max(int(off * SR) + len(s) for off, s in tracks)
    buf = [0.0] * length
    for off, s in tracks:
        start = int(off * SR)
        for i, v in enumerate(s):
            buf[start + i] += v
    return buf


def write(name, samples, peak=0.6):
    m = max(1e-9, max(abs(v) for v in samples))
    scale = min(1.0, peak / m)
    fade = int(SR * 0.01)  # 10 ms fade-out guarantees no click at the end
    for i in range(fade):
        samples[-1 - i] *= i / fade
    path = os.path.join(OUT, name + ".wav")
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(b"".join(struct.pack("<h", int(max(-1, min(1, v * scale)) * 32767)) for v in samples))
    print(f"{name}.wav  {len(samples) / SR:.2f}s  {os.path.getsize(path) // 1024} KB")


def main():
    os.makedirs(OUT, exist_ok=True)
    # Sharing started: rising arpeggio C-E-G-C (broadcast going out).
    write("sfx_start", mix(
        (0.00, mallet(C5, 0.50, decay=5)), (0.07, mallet(E5, 0.50, decay=5)),
        (0.14, mallet(G5, 0.50, decay=5)), (0.21, mallet(C6, 0.70, decay=4.5)),
    ), peak=0.55)
    # Guest joined: bright upward pop.
    write("sfx_join", mix((0.00, mallet(E5, 0.30, decay=9)), (0.06, mallet(A5, 0.40, decay=8))), peak=0.5)
    # Guest left: the same pair, downward and quieter.
    write("sfx_leave", mix((0.00, mallet(A5, 0.30, decay=10, amp=0.35)), (0.07, mallet(E5, 0.35, decay=9, amp=0.35))), peak=0.32)
    # Kicked: short falling knock with a low body.
    write("sfx_kick", mix((0.00, mallet(G4, 0.22, decay=14, bright=0.5)), (0.06, mallet(C4, 0.30, decay=11, bright=0.2))), peak=0.5)
    # Let back in: short rising pair.
    write("sfx_unkick", mix((0.00, mallet(C5, 0.25, decay=10)), (0.07, mallet(G5, 0.35, decay=8))), peak=0.45)
    # Extend / one more guest: single bright tick.
    write("sfx_tick", mallet(G5, 0.22, decay=14, amp=0.45), peak=0.4)
    # Warning (30 s left, pool 80 %, spike): two gentle beeps.
    write("sfx_warn", soft_beep(A5, 0.13) + silence(0.07) + soft_beep(A5, 0.16), peak=0.45)
    # Restored: warm C major chord, then a sparkle on top.
    write("sfx_done", mix(
        (0.00, mallet(C5, 0.90, decay=3.2, amp=0.35)), (0.00, mallet(E5, 0.90, decay=3.2, amp=0.30)),
        (0.00, mallet(G5, 0.90, decay=3.2, amp=0.28)), (0.18, mallet(C6, 0.70, decay=4)),
        (0.30, mallet(E6, 0.55, decay=5, amp=0.30)),
    ), peak=0.55)
    # Problem (restore failed): low, soft, slightly tense.
    write("sfx_error", mix((0.00, mallet(D4, 0.55, decay=5, amp=0.4)), (0.00, mallet(GS4, 0.55, decay=5, amp=0.3))), peak=0.45)
    # UI tap (copy, select): tiny click.
    write("sfx_tap", click(), peak=0.3)


if __name__ == "__main__":
    main()
