#!/usr/bin/env python3
"""Generate Family Chat's original app tones.

Every sound is synthesized here from scratch (sine partials, Karplus-Strong
plucks, filtered noise) -- no sampled or copyrighted audio. Output is mono
22050 Hz OGG Vorbis in app/src/main/res/raw/ (ffmpeg required for encoding;
the synthesis itself is Python stdlib only).

Usage: python3 tools/generate_tones.py
"""
import math
import os
import random
import struct
import subprocess
import sys
import tempfile
import wave

SR = 22050
OUT_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                       "..", "app", "src", "main", "res", "raw")


def note_freq(name):
    """'A4' / 'F#5' -> Hz."""
    semis = {"C": 0, "C#": 1, "D": 2, "D#": 3, "E": 4, "F": 5, "F#": 6,
             "G": 7, "G#": 8, "A": 9, "A#": 10, "B": 11}
    if name[1] == "#":
        key, octave = name[:2], int(name[2:])
    else:
        key, octave = name[:1], int(name[1:])
    midi = 12 * (octave + 1) + semis[key]
    return 440.0 * 2 ** ((midi - 69) / 12)


class Track:
    """Float sample buffer, mixed additively, normalized on write."""

    def __init__(self, seconds):
        self.buf = [0.0] * int(seconds * SR)
        self.seconds = seconds

    def add(self, samples, start_s, gain=1.0):
        start = int(start_s * SR)
        for i, s in enumerate(samples):
            idx = start + i
            if 0 <= idx < len(self.buf):
                self.buf[idx] += s * gain

    def fold_tail(self, tail_s):
        """Wrap the decay tail past the loop point back onto the start so
        the file loops seamlessly (caller renders seconds+tail first)."""
        loop_n = int(self.seconds * SR)
        head, tail = self.buf[:loop_n], self.buf[loop_n:]
        for i, s in enumerate(tail[:loop_n]):
            head[i] += s
        self.buf = head
        return self


def bell(freq, seconds=1.6, decay=3.2):
    """Struck bell / chime: inharmonic partials, exponential decay."""
    n = int(seconds * SR)
    partials = [(1.0, 1.0), (2.76, 0.45), (5.40, 0.18), (8.93, 0.06)]
    out = []
    for i in range(n):
        t = i / SR
        env = math.exp(-decay * t) * min(1.0, t / 0.004)
        out.append(env * sum(a * math.sin(2 * math.pi * freq * m * t)
                             for m, a in partials) / 1.7)
    return out


def piano(freq, seconds=1.8):
    """Piano-like: harmonic partials, higher ones decay faster."""
    n = int(seconds * SR)
    partials = [(1, 1.0, 2.2), (2, 0.55, 3.4), (3, 0.28, 5.0),
                (4, 0.14, 7.0), (5, 0.06, 9.0)]
    out = []
    for i in range(n):
        t = i / SR
        attack = min(1.0, t / 0.003)
        out.append(attack * sum(
            a * math.exp(-d * t) * math.sin(2 * math.pi * freq * m * t)
            for m, a, d in partials) / 1.9)
    return out


def marimba(freq, seconds=0.7):
    """Marimba: strong fundamental + 4x partial, fast woody decay."""
    n = int(seconds * SR)
    out = []
    for i in range(n):
        t = i / SR
        attack = min(1.0, t / 0.002)
        out.append(attack * (
            math.exp(-9.0 * t) * math.sin(2 * math.pi * freq * t)
            + 0.35 * math.exp(-22.0 * t) * math.sin(2 * math.pi * freq * 4 * t)
            + 0.12 * math.exp(-16.0 * t) * math.sin(2 * math.pi * freq * 9.8 * t)
        ) / 1.45)
    return out


def pluck(freq, seconds=1.4, brightness=0.996):
    """Karplus-Strong plucked string (saung/harp-like)."""
    period = max(2, int(round(SR / freq)))
    rng = random.Random(int(freq * 10))
    ring = [rng.uniform(-1.0, 1.0) for _ in range(period)]
    # Soften the excitation burst so it sounds like a fingertip, not a pick.
    for _ in range(2):
        ring = [(ring[i] + ring[(i + 1) % period]) / 2 for i in range(period)]
    out = []
    idx = 0
    for _ in range(int(seconds * SR)):
        cur = ring[idx]
        nxt = ring[(idx + 1) % period]
        ring[idx] = brightness * 0.5 * (cur + nxt)
        out.append(cur)
        idx = (idx + 1) % period
    peak = max(0.001, max(abs(s) for s in out))
    return [s / peak * 0.9 for s in out]


def digital(freq, seconds=0.35):
    """Soft square-ish digital blip with a short gated envelope."""
    n = int(seconds * SR)
    out = []
    for i in range(n):
        t = i / SR
        env = min(1.0, t / 0.005) * math.exp(-6.0 * t)
        wave_sum = (math.sin(2 * math.pi * freq * t)
                    + 0.33 * math.sin(2 * math.pi * freq * 3 * t)
                    + 0.12 * math.sin(2 * math.pi * freq * 5 * t))
        out.append(env * wave_sum / 1.45)
    return out


def sine_tone(freq, seconds, decay=0.0, attack=0.01, release=0.05):
    n = int(seconds * SR)
    out = []
    for i in range(n):
        t = i / SR
        env = min(1.0, t / attack, max(0.0, (seconds - t) / release))
        if decay:
            env *= math.exp(-decay * t)
        out.append(env * math.sin(2 * math.pi * freq * t))
    return out


def chirp(f0, f1, seconds, decay=4.0):
    n = int(seconds * SR)
    out, phase = [], 0.0
    for i in range(n):
        t = i / SR
        frac = i / max(1, n - 1)
        freq = f0 * (f1 / f0) ** frac
        phase += 2 * math.pi * freq / SR
        env = min(1.0, t / 0.008) * math.exp(-decay * t)
        out.append(env * math.sin(phase))
    return out


# ---------------------------------------------------------------- ringtones
def ringtone_burmese():
    """Default: original pentatonic melody, plucked harp + soft bells."""
    loop, tail = 7.2, 1.6
    tr = Track(loop + tail)
    # D major pentatonic phrase (original), gentle and unhurried.
    melody = [("D5", 0.0), ("F#5", 0.45), ("A5", 0.9), ("F#5", 1.35),
              ("E5", 1.8), ("D5", 2.25), ("B4", 2.7), ("D5", 3.6),
              ("E5", 4.05), ("F#5", 4.5), ("A5", 4.95), ("B5", 5.4),
              ("A5", 5.85), ("F#5", 6.3), ("E5", 6.75)]
    for name, at in melody:
        tr.add(pluck(note_freq(name)), at, 0.55)
    for name, at in [("D4", 0.0), ("A4", 1.8), ("B3", 3.6), ("A4", 5.4)]:
        tr.add(pluck(note_freq(name), seconds=2.0), at, 0.35)
    for name, at in [("A5", 0.9), ("D6", 4.95)]:
        tr.add(bell(note_freq(name), decay=4.5), at, 0.16)
    tr.seconds = loop
    return tr.fold_tail(tail)


def ringtone_classic():
    """Classic two-tone chime, alternating bells."""
    loop, tail = 6.0, 1.4
    tr = Track(loop + tail)
    pattern = [("E5", 0.0), ("C5", 0.5), ("E5", 1.0), ("C5", 1.5),
               ("G5", 2.5), ("E5", 3.0), ("C5", 3.5), ("E5", 4.0)]
    for name, at in pattern:
        tr.add(bell(note_freq(name), decay=3.6), at, 0.6)
    tr.add(bell(note_freq("C4"), decay=2.6), 0.0, 0.25)
    tr.add(bell(note_freq("G4"), decay=2.6), 2.5, 0.25)
    tr.seconds = loop
    return tr.fold_tail(tail)


def ringtone_piano():
    """Gentle piano-like arpeggio (original progression)."""
    loop, tail = 7.2, 1.8
    tr = Track(loop + tail)
    chords = [(0.0, ["C4", "E4", "G4", "C5", "E5", "G4"]),
              (1.8, ["A3", "C4", "E4", "A4", "C5", "E4"]),
              (3.6, ["F3", "A3", "C4", "F4", "A4", "C4"]),
              (5.4, ["G3", "B3", "D4", "G4", "B4", "D4"])]
    for start, notes in chords:
        for i, name in enumerate(notes):
            tr.add(piano(note_freq(name)), start + i * 0.3,
                   0.5 if i else 0.42)
    tr.seconds = loop
    return tr.fold_tail(tail)


def ringtone_marimba():
    """Bright marimba bounce (original melody)."""
    loop, tail = 6.4, 0.8
    tr = Track(loop + tail)
    melody = [("C5", 0.0), ("E5", 0.4), ("G5", 0.8), ("E5", 1.2),
              ("A5", 1.6), ("G5", 2.0), ("E5", 2.4), ("D5", 2.8),
              ("C5", 3.2), ("E5", 3.6), ("F5", 4.0), ("E5", 4.4),
              ("D5", 4.8), ("B4", 5.2), ("C5", 5.6)]
    for name, at in melody:
        tr.add(marimba(note_freq(name)), at, 0.62)
    for name, at in [("C4", 0.0), ("F4", 1.6), ("G4", 3.2), ("G4", 4.8)]:
        tr.add(marimba(note_freq(name)), at, 0.4)
    tr.seconds = loop
    return tr.fold_tail(tail)


def ringtone_digital():
    """Clean digital arpeggio, soft square waves."""
    loop, tail = 6.0, 0.6
    tr = Track(loop + tail)
    arp = ["A4", "C#5", "E5", "A5", "E5", "C#5",
           "B4", "D5", "F#5", "B5", "F#5", "D5"]
    for i, name in enumerate(arp):
        tr.add(digital(note_freq(name), seconds=0.42), i * 0.5, 0.5)
    tr.seconds = loop
    return tr.fold_tail(tail)


def ringback():
    """Soft ringback: 1.1s gentle 425 Hz tone, 1.9s silence, loops."""
    loop = 3.0
    tr = Track(loop)
    tone = sine_tone(425, 1.1, attack=0.03, release=0.08)
    harmonic = sine_tone(850, 1.1, attack=0.03, release=0.08)
    tr.add(tone, 0.0, 0.34)
    tr.add(harmonic, 0.0, 0.05)
    return tr


# --------------------------------------------------------------- short tones
def message_sent():
    """Gentle whoosh-pop: filtered noise sweep + rising chirp."""
    seconds = 0.25
    tr = Track(seconds)
    rng = random.Random(42)
    noise, smoothed = [], 0.0
    for i in range(int(seconds * SR)):
        t = i / SR
        # One-pole lowpass whose cutoff rises: a soft "whoosh".
        alpha = 0.04 + 0.5 * (t / seconds)
        smoothed += alpha * (rng.uniform(-1, 1) - smoothed)
        env = math.sin(math.pi * min(1.0, t / seconds)) ** 1.5
        noise.append(env * smoothed)
    tr.add(noise, 0.0, 0.85)
    tr.add(chirp(620, 1240, 0.16, decay=7.0), 0.05, 0.35)
    return tr


def message_received():
    tr = Track(0.45)
    tr.add(bell(note_freq("E5"), decay=7.0), 0.0, 0.5)
    tr.add(bell(note_freq("A5"), decay=6.0), 0.13, 0.55)
    return tr


def message_tone_bell():
    tr = Track(0.65)
    tr.add(bell(note_freq("A5"), decay=5.0), 0.0, 0.6)
    tr.add(bell(note_freq("E6"), decay=6.5), 0.02, 0.18)
    return tr


def message_tone_marimba():
    tr = Track(0.5)
    tr.add(marimba(note_freq("D5")), 0.0, 0.6)
    tr.add(marimba(note_freq("F#5")), 0.14, 0.6)
    return tr


def message_tone_digital():
    tr = Track(0.35)
    tr.add(digital(note_freq("A5"), seconds=0.22), 0.0, 0.45)
    tr.add(digital(note_freq("E6"), seconds=0.24), 0.11, 0.45)
    return tr


def reaction_pop():
    tr = Track(0.18)
    tr.add(chirp(520, 980, 0.15, decay=9.0), 0.0, 0.55)
    return tr


def call_connected():
    tr = Track(0.55)
    tr.add(bell(note_freq("C5"), decay=5.5), 0.0, 0.45)
    tr.add(bell(note_freq("G5"), decay=5.0), 0.16, 0.5)
    return tr


def call_ended():
    tr = Track(0.55)
    tr.add(bell(note_freq("G4"), decay=5.5), 0.0, 0.42)
    tr.add(bell(note_freq("E4"), decay=5.0), 0.17, 0.42)
    return tr


def missed_call():
    tr = Track(0.85)
    for name, at in [("A4", 0.0), ("F#4", 0.22), ("D4", 0.44)]:
        tr.add(bell(note_freq(name), decay=4.5), at, 0.45)
    return tr


def error_tone():
    tr = Track(0.45)
    tr.add(digital(220, seconds=0.2), 0.0, 0.4)
    tr.add(digital(185, seconds=0.26), 0.19, 0.4)
    return tr


def tap():
    tr = Track(0.07)
    tr.add(sine_tone(1250, 0.06, decay=55.0, attack=0.002, release=0.02),
           0.0, 0.16)
    return tr


TONES = {
    "ringtone_incoming": ringtone_burmese,   # default, Burmese-inspired
    "ringtone_classic": ringtone_classic,
    "ringtone_piano": ringtone_piano,
    "ringtone_marimba": ringtone_marimba,
    "ringtone_digital": ringtone_digital,
    "ringback_outgoing": ringback,
    "message_sent": message_sent,
    "message_received": message_received,    # default message tone
    "message_tone_bell": message_tone_bell,
    "message_tone_marimba": message_tone_marimba,
    "message_tone_digital": message_tone_digital,
    "reaction_pop": reaction_pop,
    "call_connected": call_connected,
    "call_ended": call_ended,
    "missed_call": missed_call,
    "error_tone": error_tone,
    "tap": tap,
}

PEAK = 0.85


def write_ogg(track, path):
    peak = max(0.001, max(abs(s) for s in track.buf))
    scale = PEAK / peak
    # Short fade at both ends of non-looping files is baked into the
    # envelopes; looping files are seamless via fold_tail.
    frames = b"".join(
        struct.pack("<h", int(max(-1.0, min(1.0, s * scale)) * 32767))
        for s in track.buf)
    with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as tmp:
        wav_path = tmp.name
    try:
        with wave.open(wav_path, "wb") as wav:
            wav.setnchannels(1)
            wav.setsampwidth(2)
            wav.setframerate(SR)
            wav.writeframes(frames)
        subprocess.run(
            ["ffmpeg", "-y", "-v", "error", "-i", wav_path,
             "-c:a", "libvorbis", "-q:a", "4", "-ar", str(SR), "-ac", "1",
             path],
            check=True)
    finally:
        os.unlink(wav_path)


def write_wav(track, path):
    peak = max(0.001, max(abs(s) for s in track.buf))
    scale = PEAK / peak
    frames = b"".join(
        struct.pack("<h", int(max(-1.0, min(1.0, s * scale)) * 32767))
        for s in track.buf)
    with wave.open(path, "wb") as wav:
        wav.setnchannels(1)
        wav.setsampwidth(2)
        wav.setframerate(SR)
        wav.writeframes(frames)


def main():
    # CI generates WAV (stdlib only, no ffmpeg/binary in repo):
    #   python3 tools/generate_tones.py --format wav --out-dir <dir>
    fmt = "ogg"
    out_dir = OUT_DIR
    args = sys.argv[1:]
    while args:
        a = args.pop(0)
        if a == "--format":
            fmt = args.pop(0)
        elif a == "--out-dir":
            out_dir = args.pop(0)
    os.makedirs(out_dir, exist_ok=True)
    total = 0
    for name, make in TONES.items():
        track = make()
        path = os.path.join(out_dir, name + "." + fmt)
        (write_wav if fmt == "wav" else write_ogg)(track, path)
        size = os.path.getsize(path)
        total += size
        print(f"{name:24s} {len(track.buf) / SR:5.2f}s  {size:7d} bytes")
    print(f"{'TOTAL':24s} {'':5s}   {total:7d} bytes")
    if fmt == "ogg" and total > 1_500_000:
        sys.exit("tone pack exceeds 1.5MB budget")


if __name__ == "__main__":
    main()
