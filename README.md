# Heart Sounds

**Send your loved ones a heartbeat.** Press your phone to your chest, watch your heart appear on the screen, record it, and send it as a small MP3 that plays on any phone.

An offline Android app that turns the phone's own microphone into a heart recorder and heartbeat detector. No stethoscope, no account, no internet permission, no ads.

## What it does

- **Listens before you record.** Open the app and it draws what the microphone hears. When it finds a heartbeat, the heart lights up with your rate and marks both heart sounds, so you know you have the right spot before you press REC.
- **Sends a heartbeat.** One button makes an MP3 (about 120 kB for 30 seconds, 24 times smaller than the recording) and opens the share sheet with your rate in the message. The pitch is raised so the beat can be heard on a phone speaker; switch to true pitch for headphones.
- **Measures it.** Every recording gets its rate, slowest and fastest beat, change from beat to beat, the time between the two heart sounds and between beats, main pitch, how far the beats stand above the quiet, and how much sound there is between the two heart sounds. The newest one is open when you start the app; STATS opens the others.
- **Finds irregular beats.** Early beats and pauses are named, counted and marked; tap one to hear it. A plot of each beat against the next shows at a glance whether the rhythm is steady, slips now and then, or is irregular throughout.
- **Sends a picture too.** SEND HEARTBEAT shares the MP3 with a picture of your heartbeat: your rate, your typical beat and a few seconds of the rhythm. Either one can be sent alone under MORE.
- **Four pages of statistics for every recording.** Overview, Rhythm (spread, beat-to-beat change, beat lengths, breathing wave), Sounds (pitch, length and loudness of both heart sounds, a picture of your typical heartbeat) and History (all your recordings side by side).
- **Shows where to press.** The ? button opens a chest map with four spots and how to hold the phone. Tap a spot and new recordings are marked with it; History shows which spot gives the clearest heartbeat.
- **Shows it.** The whole recording with both sounds marked (tap to play from there), every beat stacked as a heat map where your rhythm bends the lines, your typical beat, and your rate over time.
- **Filters it.** The beat-locked filter learns what your heartbeat looks like and lowers everything that does not repeat with it: hiss, background sound, knocks.
- **Handles many at once.** Mark recordings, then send or delete them together.

Everything stays on the phone until you share it.

Current version: 0.7.0. Test status and roadmap: [PLAN.md](PLAN.md). How well the detector works: [docs/validation.md](docs/validation.md).

## How to get a good recording

1. Quiet room, bare skin, phone case off if it covers the microphone.
2. Press the phone's bottom edge just left of the breastbone, between the ribs.
3. Move it slowly until the heart lights up. It needs 6 to 10 seconds in one place.
4. Press REC, hold still. One buzz marks the start, a double buzz the end. It keeps recording with the screen off.

## Settings

| Setting | Choices |
|---|---|
| Graph | Smooth trace (loudness) or waveform |
| Filter | Heart 20–200 Hz, Wide 20–600 Hz, Raw |
| Length | 15, 30, 60 s, or until STOP (5 minutes at most) |
| Pitch, played and sent | Raised by 250 Hz, or true |
| Noise reduction | Beat-locked, strong, medium, gentle, off |
| Mains hum filter | Off, 50 Hz, 60 Hz |
| Audio source, microphone | Unprocessed and bottom microphone when the phone has them |

MORE on a recording: save MP3, raw WAV, filtered WAV or graph CSV to Download/HeartSounds, share the raw WAV, rename, delete.

## How it works

`microphone 48 kHz → low-pass and reduce to 4 kHz → band-pass → optional hum notch → noise reduction → graph, playback, MP3`

- The saved recording is always the raw 16-bit microphone signal: no automatic level, no gate, no noise reduction. Filters apply to the graph, playback and exports.
- **Detector** (`Analysis.java`): loudness curves in four bands, each weighted by how clearly it repeats; beat length from how well the sum matches itself when shifted; the best path of beats through the recording; then a second pass with the learned shape of one beat. A rate is shown only when the beats look enough alike. While listening, the same code runs once a second on the last 10 seconds.
- **Rhythm** (also `Analysis.java`): a second pass finds each beat by its sound alone, with hardly any opinion on when it should come. A beat is early when its gap is under 78% of the gaps around it, and there is a pause when the gap is over 140%. The rhythm is irregular throughout when at least half of the beats jump in length by more than 12%.
- **Statistics** (`Stats.java`): lines the beats up to the millisecond, then measures lengths, loudness, pitch and likeness. A slow wave in the rate is named only when fewer than 1 in 100 shuffled copies show one as strong.
- **Beat-locked filter** (`BeatFilter.java`): lays all beats on top of each other and takes the middle value for each moment and frequency. What repeats is kept, a level that never changes is lowered, and anything far louder than usual at that moment is pulled down. It makes beats look more alike, so measurements never use it. When no reliable beats are found, and on the live graph, a filter that only knows steady noise is used.
- **MP3** (`Mp3.java`): mono, 16 kHz, 32 kbit/s, made by [jump3r](https://central.sonatype.com/artifact/de.sciss/jump3r), LAME in Java. LAME's hearing threshold is switched off because it discards the lowest notes first.

## Build

Needs Android SDK build-tools 36.0.0 and platforms;android-36, JDK 17 or newer, zip. No NDK and no Gradle. Tested on Linux only.

Copy `heartsounds.keystore` and `signing.env` from the `apk-heart-sounds` folder of the private `apk-signing-keys` repository into the project folder. Neither file is in git here. From 0.2.1 on, new versions install over old ones.

```
export ANDROID_SDK_ROOT=...
bash build.sh        # writes HeartSounds.apk and prints its SHA-256
```

## Tests

- `bash tests/run.sh`: filters, detector, live detector, beat-locked filter, MP3 and files, on synthetic beats. Needs only a JDK.
- `node tests/ui.js [folder]`: runs the screen in a headless browser with a stand-in for the Android side and saves screenshots. Needs Playwright for Node.
- `tests/Eval.java`, `tests/Irregular.java` and `tests/score.py`: the detector and the rhythm on real recordings, see [docs/validation.md](docs/validation.md).

## Licences

The app uses [jump3r 1.0.5](app/libs/) unmodified under the LGPL 2.1 or later ([text](app/libs/LGPL-2.1.txt), [source](https://git.iem.at/sciss/jump3r)). To use another version, replace the jar and build again. The look-ahead limiter and screen style come from Codec2 Recorder, which builds on Codec2Recorder by tschudin (MIT). Test data from CirCor DigiScope (Open Data Commons Attribution License v1.0) is not in this repo.
