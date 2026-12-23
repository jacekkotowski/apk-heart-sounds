# Validation

Last updated: 2026-12-23, version 0.5.0 (the detector is unchanged since 0.4.0)

## What was tested

The heartbeat detector (`Analysis.java`) on the CirCor DigiScope dataset, version 1.0.3, from PhysioNet (Open Data Commons Attribution License v1.0): 1,757 recordings from 509 patients, with heart sounds annotated. These are stethoscope recordings at 4 kHz, mostly of children. No dataset file is in this repo.

Because the app listens through a phone, each recording was also tested "through a phone": bass cut at 60 Hz, room-like noise that swells and fades, as strong as the heart sounds (0 dB, 40–200 Hz), and a knock about every 6 seconds. Noise alone, without a heart, shows how often the detector is fooled. The phone version is a simulation, not a phone.

The weights of the "is this a heartbeat" rule were fitted on patients with even numbers. The results below are from the 869 recordings of patients with odd numbers. The other constants were chosen while looking at all recordings.

## Results

| 869 recordings | 0.2.1 | 0.4.0 |
|---|---|---|
| Clean: heartbeat found and rate within 5 per minute | 80% | 86% |
| Clean: rate shown but wrong by more than 10% | 4% | 2% |
| Clean: first heart sound marked in the right place | 70% | 83% |
| Clean: first and second sound swapped | 10% | 9% |
| Through a phone: found and rate within 5 | 44% * | 52% |
| Through a phone: rate shown but wrong by more than 10% | 8% * | 1% |
| Noise only: shows a rate | 13% | 0% |

\* 0.2.1 crashed on some noisy recordings, which stopped that run after 738 of 869. The crash is fixed.

Live detector, which hears 10 seconds at a time (0.4.0 only): clean 79% found and right, 4% wrong; through a phone 35% found and right, 1% wrong. Over all 3,514 noise-only runs, long and short, 2 showed a rate.

## Rhythm

Real recordings with at least 14 annotated beats in a row (1,076 of them) were cut at the beats and put together again with a known rhythm (`tests/Irregular.java`). The limits were chosen on a quarter of these recordings; the numbers are for all of them.

| Rhythm made | Rhythm judged | Found | Wrong marks per minute |
|---|---|---|---|
| Every 8th beat 30% early | 91% of recordings | 86% of 599 early beats | 0.6 early, 0.4 pauses |
| Every 8th beat missing | 89% | 77% of 3,197 pauses | 0.8 early, 0.2 pauses |
| Every beat a different length | 62% | 91% of these called irregular throughout | |
| As recorded | 92% | 45% of 95 early beats and 57% of 21 pauses in the annotation | 0.4 early, 0.2 pauses; none in 93% of recordings |
| As recorded, with phone noise at 6 dB | 78% | 42% of 53 and 41% of 17 | 1.1 early, 0.3 pauses; none in 78% of recordings |

3% of recordings as recorded were called irregular throughout. In the fastest hearts there was no room to move a beat 30% earlier, so those had no early beats made. When the beats are not clear enough the app says that it cannot judge the rhythm.

## Statistics

`Stats.java` works on the beats that the detector found. The detector does not use it.

- **Beat lengths**, 40 synthetic recordings per noise level: typical error 0.2 to 1.7 ms from light to heavy noise. The detector alone, which works in 5 ms steps, is 2.0 to 2.6 ms off.
- **Pitch and loudness**, same recordings: pitch right to 5 Hz, second sound against the first right to 0.4 dB.
- **Slow wave in the rate**: found in 20 of 20 recordings at every noise level, within 0.3 a minute. In 300 random rhythms one was named twice.
- **Real recordings, clean against the same with phone noise** (half of the recordings). Where the rhythm could be judged, the beat-to-beat change matched the clean value with a correlation of 0.6 to 0.7 and read high: 43 ms where the clean recordings gave 31 (6 dB). Where it could not be judged the correlation was 0.2 to 0.3, so these numbers are not shown then. Loudness of the second sound was 1 to 1.5 dB off, and the pitch of the first sound was within 10 Hz in about half.

## Beat-locked filter

Signal-to-noise ratio in the 20–200 Hz band against the clean recording, for recordings where beats were found (every third recording of a quarter of the set, middle value):

| Noise | Recordings | Band-pass only | Medium noise reduction | Beat-locked |
|---|---|---|---|---|
| 12 dB | 123 | 2.3 dB | 1.7 dB | 3.3 dB |
| 6 dB | 115 | 0.7 dB | 0.3 dB | 2.3 dB |
| 0 dB | 86 | -2.7 dB | -3.2 dB | 0.5 dB |

The knocks are included, which is why the ratios are lower than the noise level suggests. The ordinary noise reduction helps against steady hiss (see `tests/run.sh`) but not against noise that comes and goes.

## Not tested

- Real phone recordings with a reference, and adults. One 30-second phone recording of an adult was measured with 0.2.1 only.
- The "sounds different" and "knock" marks, and the accuracy of single beat times. Beat times have a step of 5 ms, so a change from beat to beat of a few ms is at the limit.
- People with an irregular rhythm. The irregular recordings above were made from regular ones.

## Reproduce

Download the recordings (`training_data`, wav and tsv) into a folder, then:

```
bash tests/run.sh
C=out/test:app/libs/jump3r-1.0.5.jar
java -cp $C pl.heartsounds.Eval <folder> clean > clean.csv        # or 0 for the phone at 0 dB, none for noise only
java -cp $C pl.heartsounds.Eval <folder> clean 10 > live.csv      # 10 seconds, as the live detector hears it
python3 tests/score.py --odd clean.csv
java -cp $C pl.heartsounds.Irregular <folder> early > early.csv   # or pause, random, even
```

The patients are all with a murmur and 330 chosen at random from those without. Another choice of 330 changes the numbers slightly.

## Removed in 0.3.0

The murmur-like-sound flag. The level it was based on is shown again since 0.3.1, as a plain number. Its evaluation is in the git history of this file.
