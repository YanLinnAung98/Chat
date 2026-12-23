# Sound credits

All Family Chat sounds come from files provided by Yan (2026-12-23),
stored base64-encoded here (`*.mp3.b64`, push tooling is text-only),
processed by `tools/process_sounds.py` (trim / normalize / fade) into
base64 files in `app/src/main/sounds/` (decoded to res/raw at build
time) and `web/sounds/` (decoded at runtime).

| Source file here | Original file | Author |
| --- | --- | --- |
| happy-pop-1.mp3 | floraphonic-happy-pop-1-185286.mp3 | floraphonic |
| happy-pop-2.mp3 | floraphonic-happy-pop-2-185287.mp3 | floraphonic |
| new-notification-040.mp3 | universfield-new-notification-040-493469.mp3 | universfield |
| new-notification-051.mp3 | universfield-new-notification-051-494246.mp3 | universfield |
| ringtone-023.mp3 | universfield-ringtone-023-376906.mp3 | universfield |
| ringtone-030.mp3 | universfield-ringtone-030-437513.mp3 | universfield |
| ringtone-055.mp3 | universfield-ringtone-055-494939.mp3 | universfield |
| ringtone-058.mp3 | universfield-ringtone-058-495412.mp3 | universfield |
| ringtone-091.mp3 | universfield-ringtone-091-496417.mp3 | universfield |
| mobile-ringtone.mp3 | soundreality-mobile-ringtone-542006.mp3 | soundreality |

Assignment: ringtones 1–6 = ringtone-023/030/055/058/091 + mobile-ringtone
(first 10s loop); message tone default = new-notification-040, options
051 + both happy pops; sent = happy-pop-1, reaction/tap/error from the
pops, connected/missed = new-notification-051, ended = 040 pitched down,
ringback = soft opening segment of ringtone-023.
