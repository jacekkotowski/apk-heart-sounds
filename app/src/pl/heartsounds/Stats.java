package pl.heartsounds;

import java.util.Arrays;
import java.util.Random;

/**
 * Statistics of a recording whose beats were found by Analysis. Describes, never judges. The detector does not use any of this.
 * Loudness curves run LAG seconds late, and so do the beat times from Analysis; places in the sound itself are LAG earlier.
 */
final class Stats {
    static final double LAG = 0.025, MS = 0.001;
    static final int F0 = 20, F1 = 300, FSTEP = 5, MAP_LO = 20, MAP_HI = 400, SHUFFLES = 400;

    /** Beat times to the millisecond, beat lengths in seconds (0 when the gap is unusual or disturbed). */
    double[] at = new double[0], len = new double[0];
    /** Loudness of the first and second sound of each beat, in dB against the usual first sound. NaN when a knock covers the beat. */
    double[] loud1 = new double[0], loud2 = new double[0];
    /** Gap from the first to the second sound of each beat in seconds. */
    double[] gap = new double[0];
    /** Standard deviation of beat lengths, root mean square of the change from beat to beat, share of changes above 50 ms, usual beat length. */
    double sd = Double.NaN, rms = Double.NaN, over50 = Double.NaN, mid = Double.NaN;
    /** Slow wave in the beat length: times per minute and its size in seconds from shortest to longest. NaN when it is not clearer than chance. */
    double wave = Double.NaN, waveSize = Double.NaN;
    /** Strength per frequency of the two sounds and of the quiet part, dB below the strongest, F0 to F1 Hz. Strongest frequency and duration at half height of each sound. */
    double[] spec1 = new double[0], spec2 = new double[0], spec0 = new double[0]; double pitch1 = Double.NaN, pitch2 = Double.NaN, dur1 = Double.NaN, dur2 = Double.NaN;
    /** Typical beat as a picture: rows of frequency from low to high, columns every 10 ms from 0.15 s before the first sound; 0 to 99 over 40 dB. */
    int[][] map = new int[0][]; double mapStep;
    /** How alike the beats are: middle likeness of each beat to the average of the others, 1 is identical. */
    double alike = Double.NaN;

    static double pct(double[] a, double p) {
        double[] c = Arrays.stream(a).filter(v -> !Double.isNaN(v)).sorted().toArray(); if (c.length == 0) return Double.NaN;
        double q = p * (c.length - 1); int i = (int) q; return i + 1 < c.length ? c[i] + (q - i) * (c[i + 1] - c[i]) : c[i];
    }

    static Stats run(Analysis a, float[] x, double fs) {
        Stats s = new Stats(); int nb = a.s1.length; if (!a.reliable || nb < 6) return s;
        int k = Math.max(1, (int) Math.round(fs * MS)); double step = k / fs;
        Biquad[] hp = Biquad.butter(true, 4, fs, 40), lp = Biquad.butter(false, 4, fs, 200); Envelope en = new Envelope(fs, 20); double[] e = new double[x.length / k];
        for (int i = 0; i < e.length * k; i++) e[i / k] += en.put(Biquad.run(lp, Biquad.run(hp, x[i]))) / k;
        boolean[] knock = new boolean[nb]; for (int i = 0; i < nb; i++) knock[i] = a.beatOdd[i] == 2;
        s.at = align(e, step, a.s1, knock); double[] two = align(e, step, a.s2, knock);
        s.gap = new double[nb]; s.loud1 = new double[nb]; s.loud2 = new double[nb]; double[] d1 = new double[nb], d2 = new double[nb];
        for (int i = 0; i < nb; i++) {
            int p = peak(e, s.at[i] / step, (int) (0.02 / step)), q = peak(e, two[i] / step, (int) (0.02 / step));
            s.gap[i] = knock[i] ? Double.NaN : two[i] - s.at[i];
            s.loud1[i] = knock[i] ? Double.NaN : 20 * Math.log10(e[p] + 1e-9); s.loud2[i] = knock[i] ? Double.NaN : 20 * Math.log10(e[q] + 1e-9);
            d1[i] = knock[i] ? Double.NaN : width(e, p, step); d2[i] = knock[i] ? Double.NaN : width(e, q, step);
        }
        double ref = pct(s.loud1, 0.5); for (int i = 0; i < nb; i++) { s.loud1[i] -= ref; s.loud2[i] -= ref; }
        s.dur1 = pct(d1, 0.5); s.dur2 = pct(d2, 0.5);
        s.lengths(a); if (a.rhythm) s.breath(); else s.sd = s.rms = s.over50 = Double.NaN; // in that much noise they measure the noise
        s.spectra(a, x, fs, knock); s.picture(a, x, fs, knock);
        return s;
    }

    private static int peak(double[] e, double c, int r) { int b = (int) Math.max(0, Math.min(e.length - 1, Math.round(c))); for (int i = Math.max(0, (int) c - r); i <= Math.min(e.length - 1, (int) c + r); i++) if (e[i] > e[b]) b = i; return b; }
    /** Time above half the peak, in seconds. */
    private static double width(double[] e, int p, double step) { int l = p, r = p; while (l > 0 && e[l] > e[p] / 2) l--; while (r < e.length - 1 && e[r] > e[p] / 2) r++; double w = (r - l) * step; return w > 0.25 ? Double.NaN : w; }

    /** Moves each time by up to 20 ms to where the loudness around it matches the average of all of them best. */
    private static double[] align(double[] e, double step, double[] t, boolean[] skip) {
        int h = (int) (0.06 / step), r = (int) (0.02 / step), nb = t.length; int[] c = new int[nb]; double[] o = new double[nb]; for (int i = 0; i < nb; i++) c[i] = (int) Math.round(t[i] / step);
        int[] at = c.clone(); double[] frac = new double[nb];
        for (int pass = 0; pass < 3; pass++) {
            double[] m = new double[2 * h + 1];
            for (int i = 0; i < nb; i++) { if (skip[i] || at[i] - h < 0 || at[i] + h >= e.length) continue; double z = 1e-12; for (int j = -h; j <= h; j++) z += e[at[i] + j]; for (int j = -h; j <= h; j++) m[j + h] += e[at[i] + j] / z; }
            for (int i = 0; i < nb; i++) {
                if (skip[i] || c[i] - h - r - 1 < 0 || c[i] + h + r + 1 >= e.length) continue;
                double[] q = new double[2 * r + 3]; int b = 1; for (int d = 0; d < q.length; d++) { q[d] = corr(e, c[i] + d - r - 1 - h, m); if (d > 0 && d < q.length - 1 && q[d] > q[b]) b = d; }
                at[i] = c[i] + b - r - 1; double den = q[b - 1] - 2 * q[b] + q[b + 1]; frac[i] = den < 0 ? Math.max(-0.5, Math.min(0.5, 0.5 * (q[b - 1] - q[b + 1]) / den)) : 0;
            }
        }
        for (int i = 0; i < nb; i++) o[i] = (at[i] + frac[i]) * step; return o;
    }
    private static double corr(double[] e, int from, double[] m) {
        int n = m.length; double sx = 0, sy = 0, sxx = 0, syy = 0, sxy = 0; for (int j = 0; j < n; j++) { double u = e[from + j], v = m[j]; sx += u; sy += v; sxx += u * u; syy += v * v; sxy += u * v; }
        return (n * sxy - sx * sy) / Math.sqrt(Math.max(1e-30, (n * sxx - sx * sx) * (n * syy - sy * sy)));
    }

    private void lengths(Analysis a) {
        int nb = at.length; len = new double[nb];
        for (int i = 0; i + 1 < nb; i++) {
            // A gap counts when Analysis measured it and neither end is a knock, an early beat or a pause.
            boolean plain = i < a.beatLen.length && a.beatLen[i] > 0 && a.beatOdd[i] != 1 && a.beatOdd[i] != 2 && a.beatOdd[i] != 4 && a.beatOdd[i + 1] != 1 && a.beatOdd[i + 1] != 2;
            if (plain) len[i] = at[i + 1] - at[i];
        }
        double[] v = Arrays.stream(len).filter(l -> l > 0).toArray(); if (v.length < 5) return;
        mid = pct(v, 0.5); double m = Arrays.stream(v).average().orElse(0), q = 0; for (double l : v) q += (l - m) * (l - m); sd = Math.sqrt(q / (v.length - 1));
        int n = 0, big = 0; q = 0; for (int i = 0; i + 1 < nb; i++) if (len[i] > 0 && len[i + 1] > 0) { double d = len[i + 1] - len[i]; q += d * d; n++; if (Math.abs(d) > 0.05) big++; }
        if (n >= 4) { rms = Math.sqrt(q / n); over50 = big / (double) n; }
    }

    /** Looks for one slow wave, 6 to 30 times a minute, in the beat lengths. It counts only when fewer than 1 in 100 shuffled copies show one as strong. */
    private void breath() {
        int n = 0; double[] t = new double[len.length], v = new double[len.length]; for (int i = 0; i < len.length; i++) if (len[i] > 0) { t[n] = at[i]; v[n++] = len[i]; }
        if (n < 16 || t[n - 1] - t[0] < 15) return;
        t = Arrays.copyOf(t, n); v = Arrays.copyOf(v, n); double mt = 0, mv = 0; for (int i = 0; i < n; i++) { mt += t[i] / n; mv += v[i] / n; } double a = 0, b = 1e-12; for (int i = 0; i < n; i++) { a += (t[i] - mt) * (v[i] - mv); b += (t[i] - mt) * (t[i] - mt); }
        for (int i = 0; i < n; i++) v[i] -= mv + a / b * (t[i] - mt); // a steady drift is not a wave
        double lo = Math.max(0.1, 2.5 / (t[n - 1] - t[0])), hi = Math.min(0.5, 0.45 / mv); int m = (int) ((hi - lo) / 0.005) + 1; if (m < 5) return;
        double[][] c = new double[m][n], s = new double[m][n]; for (int f = 0; f < m; f++) for (int i = 0; i < n; i++) { double w = 2 * Math.PI * (lo + f * 0.005) * t[i]; c[f][i] = Math.cos(w); s[f][i] = Math.sin(w); }
        double[] best = strongest(v, c, s); Random r = new Random(7); int above = 0; double[] w = v.clone();
        for (int k = 0; k < SHUFFLES; k++) { for (int i = n - 1; i > 0; i--) { int j = r.nextInt(i + 1); double u = w[i]; w[i] = w[j]; w[j] = u; } if (strongest(w, c, s)[1] >= best[1]) above++; }
        if (above < SHUFFLES / 100) { wave = 60 * (lo + best[0] * 0.005); waveSize = 2 * best[2]; }
    }
    /** Index of the strongest wave, its share of the variation, and its amplitude. */
    private static double[] strongest(double[] v, double[][] c, double[][] s) {
        double z = 1e-15; for (double u : v) z += u * u; double[] o = {0, 0, 0};
        for (int f = 0; f < c.length; f++) {
            double cc = 0, ss = 0, cs = 0, vc = 0, vs = 0; for (int i = 0; i < v.length; i++) { double p = c[f][i], q = s[f][i]; cc += p * p; ss += q * q; cs += p * q; vc += v[i] * p; vs += v[i] * q; }
            double d = cc * ss - cs * cs; if (d < 1e-9) continue; double A = (vc * ss - vs * cs) / d, B = (vs * cc - vc * cs) / d, share = (A * vc + B * vs) / z; if (share > o[1]) { o[0] = f; o[1] = share; o[2] = Math.hypot(A, B); }
        }
        return o;
    }

    private static double[] power(float[] x, int mid, int w, int N) {
        if (mid - w / 2 < 0 || mid - w / 2 + w > x.length) return null; double[] re = new double[N], im = new double[N], p = new double[N / 2];
        for (int i = 0; i < w; i++) { double h = Math.sin(Math.PI * (i + 0.5) / w); re[i] = x[mid - w / 2 + i] * h * h; } PcgDenoiser.fft(re, im, false); for (int i = 0; i < p.length; i++) p[i] = re[i] * re[i] + im[i] * im[i]; return p;
    }
    private void spectra(Analysis a, float[] x, double fs, boolean[] knock) {
        int N = 4096, w = (int) (0.12 * fs), m = (F1 - F0) / FSTEP + 1, nb = at.length; double[][][] all = new double[3][nb][]; double usual = pct(gap, 0.5);
        for (int i = 0; i < nb; i++) {
            if (knock[i]) continue; double end = i + 1 < nb ? at[i + 1] : at[i] + a.cycle;
            all[0][i] = power(x, (int) ((at[i] - LAG) * fs), w, N); all[1][i] = power(x, (int) ((at[i] + gap[i] - LAG) * fs), w, N); if (end - at[i] - usual > 0.24) all[2][i] = power(x, (int) (((at[i] + gap[i] + end) / 2 - LAG) * fs), w, N);
        }
        double[][] o = new double[3][m]; double top = 1e-12;
        for (int q = 0; q < 3; q++) for (int f = 0; f < m; f++) { int b = (int) Math.round((F0 + f * FSTEP) * N / fs); double[] v = new double[nb]; for (int i = 0; i < nb; i++) v[i] = all[q][i] == null ? Double.NaN : all[q][i][b]; o[q][f] = pct(v, 0.5); if (q < 2 && o[q][f] > top) top = o[q][f]; }
        for (double[] r : o) for (int f = 0; f < m; f++) r[f] = Math.max(-60, 10 * Math.log10((r[f] + 1e-15) / top));
        spec1 = o[0]; spec2 = o[1]; if (!Double.isNaN(o[2][0])) spec0 = o[2]; pitch1 = strong(spec1); pitch2 = strong(spec2);
    }
    /** Strongest frequency from 30 Hz up. */
    private static double strong(double[] v) { int b = 2; for (int i = 2; i < v.length; i++) if (v[i] > v[b]) b = i; return F0 + b * FSTEP; }

    private void picture(Analysis a, float[] x, double fs, boolean[] knock) {
        int N = 512, w = (int) (0.064 * fs), cols = (int) ((0.15 + a.cycle + 0.1) * 100), lo = (int) Math.ceil(MAP_LO * N / fs), hi = (int) (MAP_HI * N / fs), nb = at.length, every = Math.max(1, nb / 100), n = 0;
        double[][][] p = new double[nb][][]; double[][] shape = new double[nb][];
        for (int i = 0; i < nb; i += every) {
            if (knock[i] || i + 1 >= nb || len[i] <= 0) continue; double[][] q = new double[cols][]; boolean ok = true;
            for (int c = 0; c < cols && ok; c++) { q[c] = power(x, (int) ((at[i] - LAG - 0.15 + c * 0.01) * fs), w, N); ok = q[c] != null; }
            if (!ok) continue; double[] g = new double[cols]; for (int c = 0; c < cols; c++) { for (int b = lo; b < 200 * N / fs; b++) g[c] += q[c][b]; g[c] = Math.sqrt(g[c]); } shape[n] = g; p[n++] = q;
        }
        if (n < 4) return; double[][] o = new double[hi - lo + 1][cols]; double top = 1e-12; double[] v = new double[n];
        for (int b = lo; b <= hi; b++) for (int c = 0; c < cols; c++) { for (int i = 0; i < n; i++) v[i] = p[i][c][b]; o[b - lo][c] = pct(v, 0.5); top = Math.max(top, o[b - lo][c]); }
        map = new int[o.length][cols]; mapStep = fs / N; for (int b = 0; b < o.length; b++) for (int c = 0; c < cols; c++) map[b][c] = (int) Math.max(0, Math.min(99, 99 + 99 / 40.0 * 10 * Math.log10((o[b][c] + 1e-15) / top)));
        int one = (int) ((0.15 + a.cycle - 0.08) * 100); double[] sum = new double[one], like = new double[n]; for (int i = 0; i < n; i++) for (int c = 0; c < one; c++) sum[c] += shape[i][c];
        for (int i = 0; i < n; i++) { double[] rest = sum.clone(); for (int c = 0; c < one; c++) rest[c] -= shape[i][c]; like[i] = corr(shape[i], 0, rest); } alike = pct(like, 0.5);
    }

    private static String num(double v, double unit) { return Double.isNaN(v) || Double.isInfinite(v) ? "null" : String.valueOf(Math.round(v / unit) * 1.0 / Math.round(1 / unit)); }
    private static String arr(double[] v, double unit) { StringBuilder b = new StringBuilder("["); for (int i = 0; i < v.length; i++) { if (i > 0) b.append(','); b.append(num(v[i], unit)); } return b.append(']').toString(); }
    String json() {
        return "{\"at\":" + arr(at, 1e-4) + ",\"len\":" + arr(len, 1e-4) + ",\"gap\":" + arr(gap, 1e-4) + ",\"l1\":" + arr(loud1, 0.1) + ",\"l2\":" + arr(loud2, 0.1) + ",\"mid\":" + num(mid, 1e-4) + ",\"sd\":" + num(sd, 1e-4) + ",\"rms\":" + num(rms, 1e-4) + ",\"over50\":" + num(over50, 0.01)
                + ",\"wave\":" + num(wave, 0.1) + ",\"waveSize\":" + num(waveSize, 1e-4) + ",\"p1\":" + num(pitch1, 1) + ",\"p2\":" + num(pitch2, 1) + ",\"d1\":" + num(dur1, 1e-4) + ",\"d2\":" + num(dur2, 1e-4) + ",\"alike\":" + num(alike, 0.01)
                + ",\"f0\":" + F0 + ",\"fs\":" + FSTEP + ",\"sp1\":" + arr(spec1, 0.1) + ",\"sp2\":" + arr(spec2, 0.1) + ",\"sp0\":" + arr(spec0, 0.1) + ",\"map\":" + Arrays.deepToString(map).replace(" ", "") + ",\"mf0\":" + num(Math.ceil(MAP_LO / Math.max(mapStep, 1e-9)) * mapStep, 0.1) + ",\"mf\":" + num(mapStep, 0.01) + "}";
    }
}
