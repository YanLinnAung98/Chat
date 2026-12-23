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
    # 3ms fade-in: the raw Karplus burst starts non-zero and clicks,
    # audibly so at a ringtone loop seam.
    fade = max(1, int(0.003 * SR))
    return [s / peak * 0.9 * min(1.0, i / fade) for i, s in enumerate(out)]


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


def soft_synth(freq, seconds=1.2, decay=2.6):
    """Modern soft synth: sine + triangle-ish odd harmonics, gentle attack.
    The 'international social app' voice: clean, warm, never harsh."""
    n=int(seconds*SR); out=[]
    partials=[(1,1.0,1.0),(2,0.28,1.6),(3,0.10,2.4),(4,0.04,3.2)]
    for i in range(n):
        t=i/SR
        env=min(1.0,t/0.012)*math.exp(-decay*t)
        out.append(env*sum(a*math.exp(-decay*(d-1)*t)*math.sin(2*math.pi*freq*m*t)
                           for m,a,d in partials)/1.42)
    return out

def pad(freq, seconds=2.4):
    """Warm sustained pad note: slow attack, soft harmonics, gentle release."""
    n=int(seconds*SR); out=[]
    for i in range(n):
        t=i/SR
        env=min(1.0,t/0.35)*min(1.0,max(0.0,(seconds-t)/0.5))
        vib=1.0+0.0015*math.sin(2*math.pi*4.5*t)
        out.append(env*(math.sin(2*math.pi*freq*vib*t)
                        +0.35*math.sin(2*math.pi*freq*2*vib*t)
                        +0.12*math.sin(2*math.pi*freq*3*vib*t))/1.47)
    return out

def sub(freq, seconds=0.5, decay=5.0):
    """Soft sub-bass thump under UI pops."""
    n=int(seconds*SR); out=[]
    for i in range(n):
        t=i/SR
        env=min(1.0,t/0.006)*math.exp(-decay*t)
        out.append(env*math.sin(2*math.pi*freq*t))
    return out

def glass(freq, seconds=1.0, decay=4.2):
    """Clean glassy chime: fundamental + octave shimmer."""
    n=int(seconds*SR); out=[]
    for i in range(n):
        t=i/SR
        env=min(1.0,t/0.004)*math.exp(-decay*t)
        out.append(env*(math.sin(2*math.pi*freq*t)
                        +0.45*math.exp(-3.0*t)*math.sin(2*math.pi*freq*2*t)
                        +0.10*math.exp(-6.0*t)*math.sin(2*math.pi*freq*4*t))/1.55)
    return out

def bubble_pop(f0=520.0, f1=980.0, seconds=0.16, click=0.35):
    """Original bubble 'bloop': sine pitch sweep (fast rise, soft settle)
    with a tiny filtered click transient -- the social-app UI pop, made
    from scratch. Pitch contour: f0 -> f1 peak at 55% -> slight fall."""
    n=int(seconds*SR); out=[]; phase=0.0
    rng=random.Random(7); smoothed=0.0
    for i in range(n):
        t=i/SR; frac=i/max(1,n-1)
        if frac<0.55:
            freq=f0*(f1/f0)**(frac/0.55)
        else:
            freq=f1*(0.82)**((frac-0.55)/0.45)
        phase+=2*math.pi*freq/SR
        env=min(1.0,t/0.006)*math.exp(-9.0*t)
        smoothed+=0.45*(rng.uniform(-1,1)-smoothed)
        click_env=math.exp(-260.0*t)
        out.append(env*(math.sin(phase)+0.18*math.sin(2*phase))
                   +click*click_env*smoothed)
    return out

# ---------------------------------------------------------------- ringtones
def ringtone_aurora():
    """Default 'Pop Melody': upbeat friendly social-app style loop --
    bright marimba/pluck motif over warm bass, original melody, 6.4s."""
    loop, tail = 6.4, 0.9
    tr = Track(loop + tail)
    motif=[("E5",0.0),("G5",0.3),("C6",0.6),("B5",1.0),
           ("A5",1.6),("G5",1.9),("E5",2.2),("G5",2.6),
           ("A5",3.2),("C6",3.5),("D6",3.8),("C6",4.2),
           ("B5",4.8),("A5",5.1),("G5",5.4),("E5",5.72)]
    for name,at in motif:
        tr.add(marimba(note_freq(name)),at,0.85)
        tr.add(pluck(note_freq(name),seconds=0.8,brightness=0.994),at,0.34)
        tr.add(soft_synth(note_freq(name),seconds=0.65,decay=4.2),at,0.30)
    for name,at in [("C4",0.0),("G3",1.6),("A3",3.2),("F3",4.8)]:
        tr.add(marimba(note_freq(name)),at,0.55)
        tr.add(sub(note_freq(name)/2,seconds=0.9,decay=3.0),at,0.30)
    for name,at in [("C5",0.6),("E5",2.2),("F5",3.8),("G5",5.2)]:
        tr.add(glass(note_freq(name),decay=4.0),at,0.14)
    tr.seconds=loop
    return tr.fold_tail(tail)


def ringtone_classic():
    """Classic modern chime: clean glass two-tone phrases."""
    loop, tail = 6.0, 1.4
    tr = Track(loop + tail)
    pattern=[("G5",0.0),("E5",0.42),("C5",0.84),("E5",1.26),
             ("A5",2.2),("G5",2.62),("E5",3.04),("D5",3.46),
             ("E5",4.4),("G5",4.82),("C6",5.24)]
    for name,at in pattern:
        tr.add(glass(note_freq(name),decay=3.8),at,0.60)
    for name,at in [("C4",0.0),("F4",2.2),("C4",4.4)]:
        tr.add(pad(note_freq(name),seconds=2.0),at,0.14)
    tr.seconds=loop
    return tr.fold_tail(tail)


def ringtone_piano():
    """Emotional piano arpeggio (original Am-F-C-G progression)."""
    loop, tail = 8.0, 1.8
    tr = Track(loop + tail)
    chords=[(0.0,["A3","E4","A4","C5","E5","C5"]),
            (2.0,["F3","C4","F4","A4","C5","A4"]),
            (4.0,["C4","G4","C5","E5","G5","E5"]),
            (6.0,["G3","D4","G4","B4","D5","B4"])]
    for start,notes in chords:
        for i,name in enumerate(notes):
            tr.add(piano(note_freq(name),seconds=2.2),start+i*0.32,0.46 if i else 0.38)
        tr.add(pad(note_freq(notes[0])*2,seconds=2.4),start,0.10)
    tr.seconds=loop
    return tr.fold_tail(tail)


def ringtone_marimba():
    """Tropical marimba bounce (original melody) with soft shaker ticks."""
    loop, tail = 6.4, 0.8
    tr = Track(loop + tail)
    melody=[("E5",0.0),("G5",0.4),("B5",0.8),("G5",1.2),("A5",1.6),
            ("G5",2.0),("E5",2.4),("D5",2.8),("E5",3.2),("G5",3.6),
            ("A5",4.0),("B5",4.4),("A5",4.8),("G5",5.2),("E5",5.6)]
    for name,at in melody:
        tr.add(marimba(note_freq(name)),at,0.85)
    for name,at in [("E4",0.0),("A3",1.6),("C4",3.2),("D4",4.8)]:
        tr.add(marimba(note_freq(name)),at,0.52)
        tr.add(sub(note_freq(name)/2,seconds=0.6,decay=4.0),at,0.18)
    tr.seconds=loop
    return tr.fold_tail(tail)


def ringtone_digital():
    """Clean electronic arpeggio: soft synth + gentle sub pulse."""
    loop, tail = 6.0, 0.8
    tr = Track(loop + tail)
    arp=["C5","E5","G5","C6","G5","E5","D5","F#5","A5","D6","A5","F#5"]
    for i,name in enumerate(arp):
        tr.add(soft_synth(note_freq(name),seconds=0.55,decay=5.5),i*0.5,0.55)
    for name,at in [("C3",0.0),("C3",1.5),("D3",3.0),("D3",4.5)]:
        tr.add(sub(note_freq(name),seconds=0.5,decay=5.0),at,0.26)
    tr.seconds=loop
    return tr.fold_tail(tail)


def ringback():
    """International ringback: soft 440+480 Hz dual tone, 1s on / 2s off."""
    loop=3.0
    tr=Track(loop)
    for f,g in [(440,0.20),(480,0.20)]:
        tr.add(sine_tone(f,1.0,attack=0.04,release=0.09),0.0,g)
    return tr


# --------------------------------------------------------------- short tones
def message_sent():
    """Bubble pop: one satisfying bloop, pitch sweep up with click."""
    tr=Track(0.20)
    tr.add(bubble_pop(520,1020,0.17,click=0.38),0.0,0.95)
    tr.add(sub(210,seconds=0.10,decay=22.0),0.0,0.22)
    return tr


def message_received():
    """Softer two-tone bubble pop (default message tone)."""
    tr=Track(0.42)
    tr.add(bubble_pop(640,920,0.14,click=0.22),0.0,0.72)
    tr.add(bubble_pop(820,1240,0.16,click=0.22),0.11,0.80)
    return tr


def message_tone_bell():
    tr=Track(0.7)
    tr.add(glass(note_freq("B5"),decay=5.2),0.0,0.55)
    tr.add(glass(note_freq("F#6"),decay=7.0),0.02,0.16)
    return tr


def message_tone_marimba():
    tr=Track(0.5)
    tr.add(marimba(note_freq("E5")),0.0,0.6)
    tr.add(marimba(note_freq("B5")),0.13,0.6)
    return tr


def message_tone_digital():
    tr=Track(0.4)
    tr.add(soft_synth(note_freq("C6"),seconds=0.3,decay=9.0),0.0,0.5)
    tr.add(soft_synth(note_freq("G6"),seconds=0.32,decay=9.0),0.10,0.5)
    return tr


def reaction_pop():
    """Short bright bubble pop."""
    tr=Track(0.16)
    tr.add(bubble_pop(760,1420,0.13,click=0.42),0.0,0.90)
    return tr


def call_connected():
    """Warm rising three-note confirmation."""
    tr=Track(0.65)
    for name,at in [("E5",0.0),("G#5",0.13),("B5",0.26)]:
        tr.add(soft_synth(note_freq(name),seconds=0.6,decay=5.0),at,0.52)
    return tr


def call_ended():
    tr=Track(0.6)
    for name,at in [("B4",0.0),("G#4",0.15),("E4",0.30)]:
        tr.add(soft_synth(note_freq(name),seconds=0.55,decay=5.0),at,0.48)
    return tr


def missed_call():
    tr=Track(0.9)
    for name,at in [("D5",0.0),("B4",0.22),("G4",0.44)]:
        tr.add(glass(note_freq(name),decay=4.6),at,0.48)
    return tr


def error_tone():
    """Soft low two-note error, gentle not alarming."""
    tr=Track(0.45)
    tr.add(soft_synth(233.08,seconds=0.24,decay=8.0),0.0,0.5)
    tr.add(soft_synth(196.0,seconds=0.3,decay=7.0),0.18,0.5)
    return tr


def tap():
    """Subtle bubble tick."""
    tr=Track(0.08)
    tr.add(bubble_pop(900,1250,0.07,click=0.30),0.0,0.35)
    return tr


TONES = {
    "ringtone_incoming": ringtone_aurora,    # default "Pop Melody"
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
