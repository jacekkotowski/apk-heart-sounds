package pl.heartsounds;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Random;

/** Computer-side checks of the heart-sound path. Run with tests/run.sh. Exits with 1 if any check fails. */
public class DspTest {
    static int fails;
    static int argmaxF(float[] v) { int b = 0; for (int i = 0; i < v.length; i++) if (v[i] > v[b]) b = i; return b; }
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS  " : "FAIL  ") + what); if (!ok) fails++; }

    /** Gain in dB of the chain without noise reduction for a sine at f. */
    static double gainDb(int rate, Cfg c, double f) {
        HeartChain ch = new HeartChain(rate, c); double s = 0; int n = 0; int total = rate * 6;
        for (int i = 0; i < total; i++) if (ch.put(1000 * Math.sin(2 * Math.PI * f * i / rate)) && i > rate * 3) { s += ch.out * ch.out; n++; }
        return 20 * Math.log10(Math.sqrt(s / n) / (1000 / Math.sqrt(2)) + 1e-12);
    }

    /** Synthetic heart sounds: S1 and S2 bursts at the given rate. Not a model of a real heart, only a known signal. */
    static double[] beats(int rate, double secs, double bpm, double amp) {
        double[] x = new double[(int) (rate * secs)]; double period = 60 / bpm;
        for (double t0 = 0.4; t0 < secs - 0.6; t0 += period) {
            burst(x, rate, t0, 0.030, amp, 45, 80);
            burst(x, rate, t0 + 0.30, 0.020, 0.7 * amp, 60, 110);
        }
        return x;
    }
    static void burst(double[] x, int rate, double t0, double width, double amp, double f1, double f2) {
        for (int i = (int) ((t0 - 4 * width) * rate); i < (t0 + 4 * width) * rate; i++) {
            if (i < 0 || i >= x.length) continue; double t = i / (double) rate - t0, e = Math.exp(-0.5 * t * t / (width * width));
            x[i] += amp * e * (0.7 * Math.sin(2 * Math.PI * f1 * t) + 0.3 * Math.sin(2 * Math.PI * f2 * t));
        }
    }
    static double[] run(int rate, Cfg c, double[] x) {
        HeartChain ch = new HeartChain(rate, c); double[] o = new double[x.length / ch.D + 1]; int n = 0;
        for (double v : x) if (ch.put(v)) o[n++] = ch.out;
        return java.util.Arrays.copyOf(o, n);
    }
    static void writeWav(File f, int rate, double[] x) throws Exception {
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(Wav.header(rate, x.length * 2L));
            byte[] b = new byte[x.length * 2];
            for (int i = 0; i < x.length; i++) { int s = (int) Math.max(-32768, Math.min(32767, Math.round(x[i]))); b[2 * i] = (byte) s; b[2 * i + 1] = (byte) (s >> 8); }
            o.write(b);
        }
    }

    public static void main(String[] a) throws Exception {
        Cfg heart = new Cfg(20, 200, 0, 1), wide = new Cfg(20, 600, 0, 1);
        System.out.println("== Frequency response, no noise reduction (dB)");
        System.out.println("   Hz    heart 48k   wide 48k   heart 44.1k");
        double[] fr = {2, 5, 10, 20, 30, 50, 100, 150, 200, 300, 400, 600, 1000, 2000};
        for (double f : fr) System.out.printf("%6.0f %10.1f %10.1f %12.1f%n", f, gainDb(48000, heart, f), gainDb(48000, wide, f), gainDb(44100, heart, f));
        check("divisors: 48 kHz -> 4000 Hz, 44.1 kHz -> 4410 Hz", HeartChain.divisor(48000) == 12 && HeartChain.divisor(44100) == 10);
        check("heart preset flat within 1 dB from 30 to 150 Hz", Math.abs(gainDb(48000, heart, 30)) < 1 && Math.abs(gainDb(48000, heart, 50)) < 1 && Math.abs(gainDb(48000, heart, 150)) < 1);
        check("heart preset -3 dB at 20 and 200 Hz", Math.abs(gainDb(48000, heart, 20) + 3) < 0.5 && Math.abs(gainDb(48000, heart, 200) + 3) < 0.5);
        check("heart preset rejects 5 Hz movement by more than 40 dB", gainDb(48000, heart, 5) < -40);
        check("heart preset rejects 1 kHz by more than 50 dB", gainDb(48000, heart, 1000) < -50);
        check("wide preset flat within 1 dB from 30 to 400 Hz", Math.abs(gainDb(48000, wide, 30)) < 1 && Math.abs(gainDb(48000, wide, 400)) < 1);
        check("wide preset -3 dB at 600 Hz", Math.abs(gainDb(48000, wide, 600) + 3) < 0.7);
        double al1 = gainDb(48000, wide, 3900), al2 = gainDb(48000, wide, 3500), al3 = gainDb(44100, wide, 4310);
        System.out.printf("   alias of 3900 Hz onto 100 Hz: %.1f dB, 3500 onto 500: %.1f dB, 44.1k 4310 onto 100: %.1f dB%n", al1, al2, al3);
        check("aliases into the pass band are below -60 dB", al1 < -60 && al2 < -60 && al3 < -60);
        Cfg hum = new Cfg(20, 200, 50, 1);
        System.out.printf("   50 Hz notch: 50 Hz %.1f dB, 45 Hz %.1f dB, 55 Hz %.1f dB, 100 Hz %.1f dB%n", gainDb(48000, hum, 50), gainDb(48000, hum, 45), gainDb(48000, hum, 55), gainDb(48000, hum, 100));
        check("hum filter removes 50 and 100 Hz by more than 40 dB and costs under 1 dB at 45 and 55 Hz", gainDb(48000, hum, 50) < -40 && gainDb(48000, hum, 100) < -40 && gainDb(48000, hum, 45) > -1 && gainDb(48000, hum, 55) > -1);

        System.out.println("== Noise reduction on synthetic beats (72 per minute, 48 kHz, 30 s)");
        int rate = 48000; double secs = 30; Random R = new Random(7);
        double[] clean = beats(rate, secs, 72, 300);
        double[] ref = run(rate, heart, clean);
        System.out.println("   noise        strength  in-band SNR before -> after   quiet-gap noise   beat size kept");
        boolean allOk = true, lightOk = false;
        for (String kind : new String[]{"light hiss", "white hiss", "hiss + drift + 1 kHz tone", "pink-like"}) {
            double[] noisy = clean.clone(); double lp = 0;
            for (int i = 0; i < noisy.length; i++) {
                double g = R.nextGaussian(), v;
                if (kind.equals("light hiss")) v = 150 * g;
                else if (kind.equals("white hiss")) v = 900 * g;
                else if (kind.startsWith("hiss +")) v = 600 * g + 3000 * Math.sin(2 * Math.PI * 1.5 * i / rate) + 500 * Math.sin(2 * Math.PI * 1000 * i / rate);
                else { lp = 0.995 * lp + 0.005 * g * 1500; v = lp; }
                noisy[i] += v;
            }
            double[] bp = run(rate, heart, noisy);
            for (double floor : new double[]{0.4, 0.2, 0.1}) {
                double[] dn = run(rate, new Cfg(20, 200, 0, floor), noisy);
                int d = PcgDenoiser.N, from = 4000 * 4; // skip the first seconds while the noise estimate forms
                double sp = 0, e0 = 0, e1 = 0, q0 = 0, q1 = 0, pkRef = 0, num = 0, den = 0;
                for (double r : ref) pkRef = Math.max(pkRef, Math.abs(r));
                for (int i = from; i + d < ref.length; i++) {
                    double r = ref[i]; sp += r * r; e0 += (bp[i] - r) * (bp[i] - r); e1 += (dn[i + d] - r) * (dn[i + d] - r);
                    if (Math.abs(r) < 0.5) { q0 += bp[i] * bp[i]; q1 += dn[i + d] * dn[i + d]; }
                    if (Math.abs(r) > 0.2 * pkRef) { num += dn[i + d] * r; den += r * r; } // how much of the beat itself comes through
                }
                double snr0 = 10 * Math.log10(sp / e0), snr1 = 10 * Math.log10(sp / e1), quiet = 10 * Math.log10(q1 / q0);
                System.out.printf("   %-26s %.1f   %5.1f dB -> %5.1f dB          %6.1f dB        %3.0f%%%n", kind, floor, snr0, snr1, quiet, 100 * num / den);
                if (floor == 0.2 && kind.equals("light hiss")) lightOk = snr1 > snr0 + 2 && quiet < -8 && num / den > 0.9 && num / den < 1.05;
                else if (floor == 0.2 && !(snr1 > snr0 + 4 && quiet < -8 && num / den > 0.6 && num / den < 1.05)) allOk = false;
            }
        }
        check("medium strength, light noise: SNR up by more than 2 dB, quiet gaps down by more than 8 dB, beats keep over 90% of their size", lightOk);
        check("medium strength, noise as loud as the beats: SNR up by more than 4 dB, quiet gaps down by more than 8 dB, beats keep over 60%", allOk);
        double[] silent = run(rate, new Cfg(20, 200, 0, 0.2), new double[rate * 3]); double mx = 0; for (double v : silent) mx = Math.max(mx, Math.abs(v));
        check("silence in gives silence out", mx == 0);
        double[] pass = run(rate, new Cfg(20, 200, 0, 0.9999), clean); double err = 0, pw = 0;
        for (int i = 8000; i + PcgDenoiser.N < ref.length; i++) { err += Math.pow(pass[i + PcgDenoiser.N] - ref[i], 2); pw += ref[i] * ref[i]; }
        System.out.printf("   clean signal through noise reduction: error %.1f dB below the signal%n", -10 * Math.log10(err / pw));
        check("a clean signal passes noise reduction almost unchanged (error below -25 dB)", 10 * Math.log10(err / pw) < -25);

        System.out.println("== Files");
        File dir = new File(a.length > 0 ? a[0] : "."), raw = new File(dir, "t_raw.wav"), out = new File(dir, "t_out.wav"), csv = new File(dir, "t.csv");
        double[] rec = clean.clone(); for (int i = 0; i < rec.length; i++) rec[i] = rec[i] / 10 + 20 * R.nextGaussian(); // quiet recording: beats 30 units
        for (int i = rate * 10; i < rate * 10 + 200; i++) rec[i] += 20000; // one knock on the phone
        writeWav(raw, rate, rec);
        check("WAV header: rate and length read back", Wav.rate(raw) == rate && Wav.samples(raw) == rec.length);
        long t0 = System.nanoTime(); double g = Render.wav(raw, out, new Cfg(20, 200, 0, 0.2), 0); double ms = (System.nanoTime() - t0) / 1e6;
        byte[] ob = java.nio.file.Files.readAllBytes(out.toPath());
        int pk = 0, big = 0; for (int i = Wav.HEADER; i + 1 < ob.length; i += 2) { int v = Math.abs((short) ((ob[i] & 255) | (ob[i + 1] << 8))); pk = Math.max(pk, v); if (v > 8000) big++; }
        System.out.printf("   filtered listening file: %d Hz, gain %.0fx, peak %d, %d samples above 8000, rendered 30 s in %.0f ms%n", Wav.rate(out), g, pk, big, ms);
        check("filtered file is 4000 Hz and never exceeds the limiter ceiling", Wav.rate(out) == 4000 && pk <= Render.CEILING);
        check("a knock does not set the level: quiet beats are raised above 8000", g > 100 && big > 500);
        check("rendering 30 s takes under 3 s on this computer", ms < 3000);
        double g2 = Render.wav(raw, out, new Cfg(0, 0, 0, 1), 0);
        check("raw listening file keeps the original rate and length", Wav.rate(out) == rate && Wav.samples(out) == rec.length && g2 > 1);
        Render.csv(raw, csv, new Cfg(20, 200, 0, 0.2));
        java.util.List<String> lines = java.nio.file.Files.readAllLines(csv.toPath());
        check("CSV has a header and one row per filtered sample, with the smooth trace", lines.get(0).equals("time_s,pcg_heart20-200,smooth_trace") && lines.get(4001).split(",").length == 3 && lines.size() == rec.length / 12 + 1 && lines.get(4001).startsWith("1.00000,"));
        byte[] before = java.nio.file.Files.readAllBytes(raw.toPath()); Render.wav(raw, out, new Cfg(20, 600, 50, 0.1), 250);
        check("the raw recording is unchanged by rendering", java.util.Arrays.equals(before, java.nio.file.Files.readAllBytes(raw.toPath())));

        System.out.println("== Smooth trace");
        Envelope ev = new Envelope(4000); double[] tr = new double[ref.length]; for (int i = 0; i < ref.length; i++) tr[i] = ev.put(ref[i]);
        int humps = 0; double tmax = 0; for (double v : tr) tmax = Math.max(tmax, v);
        for (int i = 1; i + 1 < tr.length; i++) if (tr[i] > 0.25 * tmax && tr[i] >= tr[i - 1] && tr[i] > tr[i + 1]) humps++;
        int expect = 0; for (double tb = 0.4; tb < secs - 0.6; tb += 60 / 72.0) expect += 2;
        System.out.printf("   humps in the smooth trace: %d, heart sounds in the signal: %d%n", humps, expect);
        check("smooth trace has exactly one hump per heart sound", humps == expect);
        System.out.println("== Beat analysis (synthetic)");
        double[] c4 = beats(4000, 30, 72, 300); int L = c4.length; float[] plain = new float[L], noiseOnly = new float[L], knock = new float[L], loud = new float[L];
        for (int i = 0; i < L; i++) { plain[i] = (float) (c4[i] + 6 * R.nextGaussian()); noiseOnly[i] = (float) (40 * R.nextGaussian()); knock[i] = plain[i]; loud[i] = (float) (c4[i] + 300 * R.nextGaussian()); }
        for (int i = 4000 * 9; i < 4000 * 9 + 60; i++) knock[i] += 15000;
        Analysis an = Analysis.run(plain, 4000), ao = Analysis.run(noiseOnly, 4000), ak = Analysis.run(knock, 4000), al = Analysis.run(loud, 4000);
        System.out.printf("   plain beats: reliable %b, rate %.1f (%.0f-%.0f), S1-S2 %.3f s, change %.0f ms, beats %d, main pitch %.0f Hz, %.0f dB above quiet%n", an.reliable, an.rate, an.slow, an.fast, an.s1s2, 1000 * an.change, an.beats, an.pitch, an.above);
        System.out.printf("   noise only: reliable %b (%s);  with a knock: rate %.1f;  in loud noise: reliable %b, rate %.1f%n", ao.reliable, ao.why, ak.rate, al.reliable, al.rate);
        check("72 beats per minute is measured within 1, S1-S2 gap within 20 ms", an.reliable && Math.abs(an.rate - 72) < 1 && Math.abs(an.s1s2 - 0.30) < 0.02);
        check("steady beats: slowest and fastest within 2 of 72, change under 11 ms, main pitch near 45 Hz", an.slow > 70 && an.fast < 74 && an.change < 0.011 && Math.abs(an.pitch - 45) < 8);
        float[] hiss = plain.clone(); for (double tb = 0.4; tb < 29.4; tb += 60 / 72.0) for (int i = (int) ((tb + 0.08) * 4000); i < (tb + 0.23) * 4000; i++) hiss[i] += 25 * R.nextGaussian();
        Analysis ah = Analysis.run(hiss, 4000); System.out.printf("   sound between S1 and S2: plain %.1f dB, with hiss added there %.1f dB%n", an.between, ah.between);
        check("sound between S1 and S2 is near 0 dB for plain beats and clearly higher with hiss added there", Math.abs(an.between) < 2 && ah.between > 5);
        check("noise without beats gives no rate", !ao.reliable);
        check("a knock on the phone does not change the rate", ak.reliable && Math.abs(ak.rate - 72) < 1);
        check("beats in noise twelve times stronger than in the plain test still give the rate", al.reliable && Math.abs(al.rate - 72) < 2);
        check("typical beat is as loud at S1 as at its highest point (which may be the next S1)", an.avg.length > 100 && an.avg[(int) Math.round(an.avgPre / Analysis.STEP)] > 0.97 * an.avg[argmaxF(an.avg)]);
        check("result converts to JSON with 100 trace points per second", an.json().startsWith("{\"reliable\":true") && Math.abs(an.trace.length - 2970) < 5);
        boolean crash = false; int found = 0;
        for (int t = 0; t < 300; t++) { float[] v = new float[4000 * (6 + t % 9)]; for (int i = 0; i < v.length; i++) v[i] = (float) (R.nextGaussian() * (t % 3 == 0 ? 1 + 5 * Math.pow(Math.sin(i / 900.0 + t), 8) : 1)); try { if (Analysis.run(v, 4000).reliable && t % 3 != 0) found++; } catch (RuntimeException e) { crash = true; } }
        System.out.printf("   200 short stretches of steady noise: %d taken for a heartbeat%n", found);
        check("short noisy recordings never crash the analysis and at most 2 of 200 pass for a heartbeat", !crash && found <= 2);
        int oddPlain = 0, oddKnock = 0; boolean knockAt9 = false;
        for (int o : an.beatOdd) if (o != 0) oddPlain++;
        for (int i = 0; i < ak.beatOdd.length; i++) if (ak.beatOdd[i] != 0) { oddKnock++; if (ak.beatOdd[i] == 2 && Math.abs(ak.beatT[i] - 9) < 1) knockAt9 = true; }
        System.out.printf("   unusual beats: plain %d of %d, with knock %d of %d%n", oddPlain, an.beatOdd.length, oddKnock, ak.beatOdd.length);
        check("plain beats have no unusual beat; the knock is marked as a knock and nothing else is", oddPlain == 0 && knockAt9 && oddKnock <= 2);
        check("export names drop .wav", Render.base("2026-11-20_08-00-00.wav").equals("2026-11-20_08-00-00") && Render.base("a.b").equals("a.b"));
        System.out.println("== Statistics");
        double[] bw = new double[4000 * 40]; float[] bf = new float[bw.length]; java.util.List<Double> bt = new java.util.ArrayList<>();
        for (double t = 0.6; t < 39; t += 0.85 + 0.03 * Math.sin(2 * Math.PI * 0.25 * t)) { bt.add(t); burst(bw, 4000, t, 0.02, 300, 60, 60); burst(bw, 4000, t + 0.3, 0.013, 150, 90, 90); }
        for (int i = 0; i < bf.length; i++) bf[i] = (float) (bw[i] + 20 * R.nextGaussian());
        Analysis as = Analysis.run(bf, 4000); Stats st = Stats.run(as, bf, 4000); double worst = 0; int plainBeats = 0;
        for (int i = 0; i < st.len.length; i++) if (st.len[i] > 0) { plainBeats++; double near = 9; for (int j = 0; j + 1 < bt.size(); j++) if (Math.abs(bt.get(j) + 0.03 - st.at[i]) < 0.1) near = Math.abs(bt.get(j + 1) - bt.get(j) - st.len[i]); worst = Math.max(worst, near); }
        System.out.printf("   %d beat lengths, worst error %.1f ms; wave %.1f a minute, %.0f ms; second sound %.1f dB; pitch %.0f and %.0f Hz; lasting %.0f and %.0f ms; alike %.2f%n", plainBeats, 1000 * worst, st.wave, 1000 * st.waveSize, Stats.pct(st.loud2, 0.5), st.pitch1, st.pitch2, 1000 * st.dur1, 1000 * st.dur2, st.alike);
        check("beat lengths are right within 2 ms", plainBeats > 35 && worst < 0.002);
        check("the slow wave made (15 a minute, 60 ms) is found", Math.abs(st.wave - 15) < 0.7 && Math.abs(st.waveSize - 0.06) < 0.012);
        check("pitch and loudness of both sounds", Math.abs(st.pitch1 - 60) <= 5 && Math.abs(st.pitch2 - 90) <= 5 && Math.abs(Stats.pct(st.loud2, 0.5) + 6) < 1 && st.dur1 > st.dur2 && st.alike > 0.95);
        check("no wave in an even rhythm, no statistics without a heartbeat", Double.isNaN(Stats.run(an, plain, 4000).wave) && Stats.run(ao, noiseOnly, 4000).at.length == 0);
        check("statistics are valid JSON without NaN", !st.json().contains("NaN") && !Stats.run(ao, noiseOnly, 4000).json().contains("NaN") && st.map.length > 40);
        System.out.println("== Rhythm");
        float[] ect = new float[4000 * 40], af = new float[4000 * 40]; double tb1 = 0.5, tb2 = 0.5; double[] w1 = new double[ect.length], w2 = new double[ect.length]; int made = 0, beatsMade = 0;
        for (int i = 0; tb1 < 39; i++) { burst(w1, 4000, tb1, 0.03, 300, 45, 80); burst(w1, 4000, tb1 + 0.3, 0.02, 210, 60, 110); tb1 += i % 10 == 5 ? 0.58 : i % 10 == 6 ? 1.08 : i == 22 ? 1.66 : 0.83; if (i % 10 == 5 && tb1 < 39) made++; }
        for (int i = 0; tb2 < 39; i++) { burst(w2, 4000, tb2, 0.03, 300, 45, 80); burst(w2, 4000, tb2 + 0.28, 0.02, 210, 60, 110); beatsMade++; tb2 += 0.55 + 0.6 * R.nextDouble(); }
        for (int i = 0; i < ect.length; i++) { ect[i] = (float) (w1[i] + 8 * R.nextGaussian()); af[i] = (float) (w2[i] + 8 * R.nextGaussian()); }
        Analysis ae = Analysis.run(ect, 4000), aa = Analysis.run(af, 4000);
        System.out.printf("   %d early beats and 1 pause made: %d and %d found, jumps %.0f%%;  random rhythm: found %b, %d beats of %d, jumps %.0f%%;  steady: %d and %d%n", made, ae.early, ae.pauses, 100 * ae.swing, aa.reliable, aa.s1.length, beatsMade, 100 * aa.swing, an.early, an.pauses);
        check("every early beat and the pause are found, and nothing else", ae.reliable && ae.early == made && ae.pauses == 1);
        check("a random rhythm is found, called irregular throughout, and counted within 2 beats", aa.reliable && aa.swing >= Analysis.UNEVEN && Math.abs(aa.s1.length - beatsMade) <= 2);
        check("a steady rhythm has no early beats, pauses or jumps", an.early == 0 && an.pauses == 0 && an.swing == 0);
        System.out.println("== Beat-locked noise reduction");
        float[] noisyBeats = new float[L]; for (int i = 0; i < L; i++) noisyBeats[i] = (float) (c4[i] + 60 * R.nextGaussian()); for (int i = 0; i < 240; i++) noisyBeats[4000 * 12 + i] += 3000 * Math.sin(2 * Math.PI * 110 * i / 4000.0);
        Analysis ab = Analysis.run(noisyBeats, 4000); float[] fb = BeatFilter.run(noisyBeats, 4000, ab.s1, 0.1); double e0 = 0, e1 = 0, kn = 0, bp = 0, bq = 0;
        for (int i = 8000; i < L - 8000; i++) { boolean k = Math.abs(i - 48120) < 400; if (k) kn = Math.max(kn, Math.abs(fb[i])); else { e0 += Math.pow(noisyBeats[i] - c4[i], 2); e1 += Math.pow(fb[i] - c4[i], 2); bp += fb[i] * c4[i]; bq += c4[i] * c4[i]; } }
        System.out.printf("   noise %.1f dB lower, beats keep %.0f%%, a knock of 3000 comes out at %.0f%n", 10 * Math.log10(e0 / e1), 100 * bp / bq, kn);
        check("beat-locked: noise down by more than 8 dB, beats keep over 85%, a knock is cut to under a third", e0 / e1 > 6.3 && bp / bq > 0.85 && kn < 1000);
        System.out.println("== MP3");
        float[] tone1 = new float[4000 * 10]; for (int i = 0; i < tone1.length; i++) tone1[i] = (float) c4[i] * 40;
        java.io.ByteArrayOutputStream mo = new java.io.ByteArrayOutputStream(); Mp3.write(tone1, 4000, "Test", mo); byte[] mb = mo.toByteArray();
        int at = mb[0] == 'I' ? 10 + (mb[6] << 21 | mb[7] << 14 | mb[8] << 7 | mb[9]) : 0;
        System.out.printf("   10 s: %d bytes, %.0f times smaller than the raw recording%n", mb.length, 960000.0 / mb.length);
        check("10 s make 38 to 44 kB of MPEG-2 Layer III", mb.length > 38000 && mb.length < 44000 && (mb[at] & 255) == 255 && (mb[at + 1] & 0xFE) == 0xF2);
        float[] uq = Mp3.upsample(tone1, 4); double du = 0; for (int i = 100; i < tone1.length - 100; i++) du = Math.max(du, Math.abs(uq[4 * i] - tone1[i])); check("raising the sample rate keeps the original samples", du < 1);
        System.out.println("== Live detector");
        Live lv = new Live(48000, new Cfg(20, 200, 0, 0.2)); for (int i = 0; i < 48000 * 12; i++) lv.put((short) (clean[i] / 4 + 10 * R.nextGaussian())); lv.detect();
        System.out.printf("   12 s of quiet beats: rate %.1f, marks %s%n", Live.rate, Live.marks);
        check("the live detector finds 72 per minute in the last 10 seconds and marks beats inside them", Math.abs(Live.rate - 72) < 1.5 && Live.marks.matches("\\[\\d+(,\\d+){6,}\\],\\[\\d+(,\\d+){6,}\\]"));
        lv.stop(); check("stopping clears the live rate", Live.rate == 0);
        System.out.println("== Raised-pitch playback");
        float[] tone = new float[4000 * 4]; for (int i = 0; i < tone.length; i++) tone[i] = (float) (1000 * Math.sin(2 * Math.PI * 100 * i / 4000.0) * (i % 4000 < 400 ? 1 : 0.05));
        float[] up = Render.shiftUp(tone, 4000, 250);
        double p350 = 0, p150 = 0, p100 = 0, q350 = 0, q150 = 0, q100 = 0, eIn = 0, eOut = 0;
        for (int i = 0; i < up.length; i++) { double t = i / 4000.0; p350 += up[i] * Math.cos(2 * Math.PI * 350 * t); q350 += up[i] * Math.sin(2 * Math.PI * 350 * t); p150 += up[i] * Math.cos(2 * Math.PI * 150 * t); q150 += up[i] * Math.sin(2 * Math.PI * 150 * t); p100 += up[i] * Math.cos(2 * Math.PI * 100 * t); q100 += up[i] * Math.sin(2 * Math.PI * 100 * t); }
        for (int i = 0; i < 400; i++) { eIn += tone[i] * tone[i]; eOut += up[i] * up[i]; }
        double a350 = Math.hypot(p350, q350), a150 = Math.hypot(p150, q150), a100 = Math.hypot(p100, q100);
        System.out.printf("   100 Hz bursts raised 250 Hz: 350 Hz %.0f, 150 Hz %.1f dB below, 100 Hz %.1f dB below, burst energy kept %.0f%%%n", a350, 20 * Math.log10(a350 / (a150 + 1e-9)), 20 * Math.log10(a350 / (a100 + 1e-9)), 100 * eOut / eIn);
        check("100 Hz moves to 350 Hz with nothing left at 100 or 150 Hz (over 40 dB down), and bursts stay in place", a350 / (a150 + 1e-9) > 100 && a350 / (a100 + 1e-9) > 100 && eOut / eIn > 0.9 && eOut / eIn < 1.1);
        System.out.println("== Scope");
        Scope.reset(40); for (int i = 0; i < 4000; i++) Scope.push(i % 40 == 0 ? -5 : 3, 1.5);
        String s = Scope.since(98);
        check("scope returns only new buckets", s.equals("{\"n\":100,\"d\":[-5.0,3.0,1.5,-5.0,3.0,1.5]}"));
        raw.delete(); out.delete(); csv.delete();
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
