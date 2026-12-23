#!/usr/bin/env python3
"""Process Yan's provided sound files into app resources.

Sources live base64-encoded in tools/sounds-src/*.mp3.b64 (see
CREDITS.md there; the repo push tooling is text-only). Outputs are
written base64-encoded to app/src/main/sounds/ and web/sounds/ with
identical names; Android decodes at build time, web decodes at runtime.
Requires ffmpeg. Run from the repo root:  python3 tools/process_sounds.py
"""
import base64
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "tools" / "sounds-src"
OUT_DIRS = [ROOT / "app" / "src" / "main" / "sounds", ROOT / "web" / "sounds"]

# output name -> (source file, ffmpeg audio filter chain, extra input args)
# Peak target ~ -1.4 dB (0.85). Ringtones get short fades for clean loops.
JOBS = {
    # Selectable ringtones (ringtone_2 = default)
    "ringtone_1": ("ringtone-023.mp3", "atrim=start=0.28,asetpts=PTS-STARTPTS,volume=2.2dB,afade=t=in:d=0.03,afade=t=out:st=6.35:d=0.3", []),
    "ringtone_2": ("ringtone-030.mp3", "volume=6.6dB,afade=t=in:d=0.03,afade=t=out:st=7.45:d=0.3", []),
    "ringtone_3": ("ringtone-055.mp3", "volume=5.4dB,afade=t=in:d=0.03,afade=t=out:st=7.9:d=0.3", []),
    "ringtone_4": ("ringtone-058.mp3", "volume=2.4dB,afade=t=in:d=0.03,afade=t=out:st=7.35:d=0.3,atrim=end=7.65,asetpts=PTS-STARTPTS", []),
    "ringtone_5": ("ringtone-091.mp3", "volume=6.4dB,afade=t=in:d=0.03,afade=t=out:st=9.8:d=0.3", []),
    # 25.5s file: first 10s is a clean full-energy section, loop that.
    "ringtone_6": ("mobile-ringtone.mp3", "atrim=end=10,asetpts=PTS-STARTPTS,volume=-1.3dB,afade=t=in:d=0.03,afade=t=out:st=9.6:d=0.4", []),
    # Message tones (message_received = default notification 040)
    "message_received": ("new-notification-040.mp3", "atrim=end=0.55,asetpts=PTS-STARTPTS,volume=3.7dB,afade=t=out:st=0.42:d=0.13", []),
    "message_tone_051": ("new-notification-051.mp3", "atrim=end=1.65,asetpts=PTS-STARTPTS,volume=1.3dB,afade=t=out:st=1.45:d=0.2", []),
    "message_tone_pop1": ("happy-pop-1.mp3", "atrim=end=0.35,asetpts=PTS-STARTPTS,volume=-0.5dB,afade=t=out:st=0.22:d=0.13", []),
    "message_tone_pop2": ("happy-pop-2.mp3", "atrim=end=0.35,asetpts=PTS-STARTPTS,volume=-0.9dB,afade=t=out:st=0.22:d=0.13", []),
    # One-shot UI / call tones derived from the same files
    "message_sent": ("happy-pop-1.mp3", "atrim=end=0.35,asetpts=PTS-STARTPTS,volume=-0.5dB,afade=t=out:st=0.22:d=0.13", []),
    "reaction_pop": ("happy-pop-2.mp3", "atrim=end=0.3,asetpts=PTS-STARTPTS,volume=-0.9dB,afade=t=out:st=0.18:d=0.12", []),
    "tap": ("happy-pop-1.mp3", "atrim=end=0.22,asetpts=PTS-STARTPTS,volume=-9dB,afade=t=out:st=0.12:d=0.1", []),
    "call_connected": ("new-notification-051.mp3", "atrim=end=1.1,asetpts=PTS-STARTPTS,volume=1.3dB,afade=t=out:st=0.9:d=0.2", []),
    "call_ended": ("new-notification-040.mp3", "asetrate=44100*0.82,aresample=44100,atrim=end=0.7,asetpts=PTS-STARTPTS,volume=3.7dB,afade=t=out:st=0.5:d=0.2", []),
    "missed_call": ("new-notification-051.mp3", "atrim=end=1.65,asetpts=PTS-STARTPTS,volume=1.3dB,afade=t=out:st=1.45:d=0.2", []),
    "error_tone": ("happy-pop-2.mp3", "asetrate=48000*0.7,aresample=44100,atrim=end=0.45,asetpts=PTS-STARTPTS,volume=-0.9dB,afade=t=out:st=0.3:d=0.15", []),
    # Ringback: soft looped opening segment of ringtone 023 (only-these-files rule)
    "ringback_outgoing": ("ringtone-023.mp3", "atrim=start=0.28:end=3.45,asetpts=PTS-STARTPTS,volume=-6dB,afade=t=in:d=0.05,afade=t=out:st=2.85:d=0.32", []),
}


def main() -> int:
    for d in OUT_DIRS:
        d.mkdir(parents=True, exist_ok=True)
    for name, (src, af, extra) in JOBS.items():
        src_b64 = SRC / f"{src}.b64"
        if not src_b64.exists():
            print(f"missing source: {src_b64}", file=sys.stderr)
            return 1
        with tempfile.TemporaryDirectory() as tmp:
            src_path = Path(tmp) / src
            src_path.write_bytes(base64.b64decode(src_b64.read_text()))
            out_mp3 = Path(tmp) / f"{name}.mp3"
            cmd = [
                "ffmpeg", "-y", "-v", "error", *extra, "-i", str(src_path),
                # -1.5dB: mp3 encode headroom so peaks stay below 0dB
                "-af", af + ",volume=-1.5dB",
                "-ac", "1", "-ar", "44100",
                "-codec:a", "libmp3lame", "-b:a", "96k", str(out_mp3),
            ]
            subprocess.run(cmd, check=True)
            encoded = base64.encodebytes(out_mp3.read_bytes()).decode()
        for out_dir in OUT_DIRS:
            (out_dir / f"{name}.mp3.b64").write_text(encoded)
        print(f"{name}.mp3.b64  <-  {src}.b64")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
