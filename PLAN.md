# Heart Sounds plan

Last updated: 2026-12-23

A heart recorder and heartbeat detector. Record, measure, send. Nothing else.

## Status

| Part | State |
|---|---|
| Record raw WAV, timed stop | Worked on the owner's phone in 0.1 |
| Countdown, buzzes, screen-off recording, unprocessed source, bottom microphone, play, rename, save | Built, not confirmed on a phone |
| Listening before recording, live rate and S1/S2 marks (0.3.0) | Detector tested on 1,757 stethoscope recordings cut to 10 s. Listening itself not run on a phone |
| New detector (0.3.0) | Tested on stethoscope recordings, clean and with simulated phone noise, see docs/validation.md |
| Beat-locked filter (0.3.0) | Tested on stethoscope recordings with added noise. Not heard on a phone |
| MP3, 32 kbit/s (0.3.0) | Decoded with ffmpeg: coding error 70 dB below the sound, 120 kB for 30 s. Works on the owner's phone (0.4.1) |
| Send, bulk send, bulk delete (0.3.0) | Sending works on the owner's phone (0.4.1). Bulk actions tested in a headless browser |
| Measurements and graphs (0.3.0) | Tested on synthetic beats and in a headless browser |
| Early beats, pauses, irregular rhythm (0.4.0) | Tested on real recordings cut and rejoined with a known rhythm, see docs/validation.md. Not tested on a person with an irregular heart |
| Statistics pages, history, chest map (0.5.0) | Tested on synthetic beats, real stethoscope recordings and in a headless browser. Not run on a phone |
| Recordings marked with their spot, clearest spot (0.6.0) | Tested in a headless browser. Not run on a phone |
| Heartbeat picture sent with the MP3 (0.7.0) | Tested in a headless browser. Not run on a phone; which messengers take a picture and a sound together is unknown |
| Sound between S1 and S2, as a number in dB | Back in 0.3.1 without the flag. Tested on synthetic beats |

## Found on the owner's phone (one 30 s recording, 2026-11-11)

- Unprocessed source at 48 kHz, no clipping, heart sounds at about 100 to 300 of 32767.
- The microphone cuts off steeply below about 50 Hz; most energy is at 60 to 150 Hz. This is why the detector searches several bands.
- 81 beats per minute with 0.2.1. No reference measurement was taken.

## Next: phone test of 0.7.0

1. Open the app: it asks for the microphone once, then the graph moves. Android shows its microphone dot while the app is open.
2. Phone on the chest: does the heart light up within 10 seconds, and does the rate match a pulse count?
3. REC, countdown, one buzz, 30 s, double buzz. The recording opens with its measurements.
4. PLAY on the phone speaker: is the raised pitch clear? Compare beat-locked with medium under SETTINGS.
5. SEND HEARTBEAT to a messenger: do both the picture and the sound arrive? If not, SEND PICTURE ONLY and SEND MP3 ONLY are under MORE. For the sound: does it play for the other person, and is the rate in the message?
6. SELECT several, SEND MP3, then DELETE.
7. Leave the app: the microphone dot goes away. Record with the screen off: it continues.
8. How long does making the MP3 take?
9. Press ?: is the chest map readable? Tap spot 1, record, then 2, 3 and 4. History: which is clearest, and does it sound that way?
10. Open History: are the older recordings measured one after another?

## Ideas for more sensitivity, not built

- Two microphones: many phones have a second one at the top that hears the room but not the chest. Subtracting it could remove voices. Needs a phone that gives apps both at once.
- Start recording by itself once the heartbeat is steady, so pressing REC does not move the phone.
- Keep the last seconds heard before REC.
- A better way to tell the first from the second sound in fast heartbeats. The pitch difference between them was tried: swaps went from 11% to 10%, not worth it.
