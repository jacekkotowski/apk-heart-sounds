# Validation

Last updated: 2026-12-22, version 0.3.0

## What was tested

The heartbeat detector (`Analysis.java`) on the CirCor DigiScope dataset, version 1.0.3, from PhysioNet (Open Data Commons Attribution License v1.0): 1,757 recordings from 509 patients, with heart sounds annotated. These are stethoscope recordings at 4 kHz, mostly of children. No dataset file is in this repo.

Because the app listens through a phone, each recording was also tested "through a phone": bass cut at 60 Hz, room-like noise that swells and fades, as strong as the heart sounds (0 dB, 40–200 Hz), and a knock about every 6 seconds. Noise alone, without a heart, shows how often the detector is fooled. The phone version is a simulation, not a phone.

The weights of the "is this a heartbeat" rule were fitted on patients with even numbers. The results below are from the 869 recordings of patients with odd numbers. The other constants were chosen while looking at all recordings.

## Results

| 869 recordings | 0.2.1 | 0.3.0 |
|---|---|---|
| Clean: heartbeat found and rate within 5 per minute | 80% | 84% |
| Clean: rate shown but wrong by more than 10% | 4% | 3% |
| Clean: first heart sound marked in the right place | 70% | 78% |
| Clean: first and second sound swapped | 10% | 9% |
| Through a phone: found and rate within 5 | 44% * | 52% |
| Through a phone: rate shown but wrong by more than 10% | 8% * | 1% |
| Noise only: shows a rate | 13% | 0% |

\* 0.2.1 crashed on some noisy recordings, which stopped that run after 738 of 869. The crash is fixed.

Live detector, which hears 10 seconds at a time (0.3.0 only): clean 77% found and right, 3% wrong; through a phone 34% found and right, 1% wrong. Over all 3,514 noise-only runs, long and short, 2 showed a rate.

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
- "Unusual" beats, and the accuracy of single beat times. Beat times have a step of 5 ms, so a change from beat to beat of a few ms is at the limit.
- Hearts with an irregular rhythm.

## Reproduce

Download the recordings (`training_data`, wav and tsv) into a folder, then:

```
bash tests/run.sh
C=out/test:app/libs/jump3r-1.0.5.jar
java -cp $C pl.heartsounds.Eval <folder> clean > clean.csv        # or 0 for the phone at 0 dB, none for noise only
java -cp $C pl.heartsounds.Eval <folder> clean 10 > live.csv      # 10 seconds, as the live detector hears it
python3 tests/score.py --odd clean.csv
```

The patients are all with a murmur and 330 chosen at random from those without. Another choice of 330 changes the numbers slightly.

## Removed in 0.3.0

The murmur-like-sound flag. The level it was based on is shown again since 0.3.1, as a plain number. Its evaluation is in the git history of this file.
