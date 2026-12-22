package pl.heartsounds;

import java.util.Arrays;
import java.util.Locale;

/**
 * Finds the heartbeat in a recording at about 4 kHz and measures it. Used on saved recordings and, on the last 10 seconds,
 * while listening. Pure calculation, no Android, so the same code runs in the tests. How well it works: docs/validation.md.
 */
final class Analysis {
    static final double STEP = 0.005; // work at 200 points per second

    boolean reliable; String why = "";
    double seconds, cycle, rate, s1s2, spread, strength, fit, found;
    int beats;
    double[] s1 = new double[0], s2 = new double[0];
    /** Typical beat: middle value, lower and upper quartile of the loudness curve, from avgPre seconds before the first sound. */
    float[] avg = new float[0], avgLo = new float[0], avgHi = new float[0]; double avgPre = 0.15;
    /** Slowest and fastest beat (5% and 95% of beats), usual change from one beat to the next in seconds, how far beats stand above the quiet moments in dB, strongest frequency of the beats in Hz. */
    double slow, fast, change, above, pitch;
    /** Sound at 150-600 Hz between S1 and S2 compared with the gap after S2, in dB: middle value over the beats. */
    double between = Double.NaN;
    /** Loudness over the whole recording, 100 points per second from traceAt seconds, 999 is full height. */
    int[] trace = new int[0]; double traceAt;
    /** Every beat: time of its first sound, length to the next (0 when unknown), and what is unusual (0 nothing, 1 came early, 2 knock or loud noise, 3 sounds different, 4 long pause after it). */
    double[] beatT = new double[0], beatLen = new double[0]; int[] beatOdd = new int[0];
    /** Beats that came early, pauses, and the share of beats whose length jumps by more than 12% from the one before. */
    int early, pauses; double swing;
    /** Whether the beats were clear enough to judge the rhythm. */
    boolean rhythm;

    private static double[] blockMean(double[] x, int k) { double[] o = new double[x.length / k]; for (int i = 0; i < o.length; i++) { double s = 0; for (int j = 0; j < k; j++) s += x[i * k + j]; o[i] = s / k; } return o; }
    private static double pct(double[] a, double p) { if (a.length == 0) return 0; double[] c = a.clone(); Arrays.sort(c); return c[(int) Math.round(p * (c.length - 1))]; }
    private static int argmax(double[] e, int from, int to) { from = Math.max(0, from); to = Math.min(e.length - 1, to); int b = from; for (int i = from; i <= to; i++) if (e[i] > e[b]) b = i; return from > to ? -1 : b; }

    /** Bands searched for beats, in Hz. Which one carries the heart depends on the phone and the chest, so each is weighted by how clearly it repeats. */
    private static final double[][] BANDS = {{40, 80}, {60, 120}, {90, 200}, {40, 200}};
    /** The shortest repeat this close to the best one is the beat length. */
    private static final double SHORT = 0.85;
    private static final int GAP_MAX = (int) (0.42 / STEP); // longest gap between the two sounds
    /** A short repeat is the gap between the two sounds when it matches less than TWICE at double its length and a longer repeat reaches LONGER of it. */
    private static final double LONGER = 0.35, TWICE = 0.6;
    /** Cost of a beat that is much shorter or longer than usual. */
    private static final double TIGHT = 80;
    /** Weights fitted on half of the test patients: offset, likeness of beats, repeat strength, spread, share found, number of beats. */
    private static final double[] SURE = {-8.86, 5.86, 1.19, -1.38, 3.64, 1.86}; private static final double SURE_MIN = 1;
    static final int LO = (int) (0.30 / STEP), HI = (int) (1.6 / STEP); // beat lengths searched: 37 to 200 per minute

    /** Loudness curve with slow swells removed, middle at zero and unit size, so voices rising and falling count less than short thumps. */
    static double[] flatten(double[] e) {
        int n = e.length, h = (int) (0.25 / STEP); double[] sum = new double[n + 1], o = new double[n]; for (int i = 0; i < n; i++) sum[i + 1] = sum[i] + e[i];
        double v = 0; for (int i = 0; i < n; i++) { int f = Math.max(0, i - h), t = Math.min(n, i + h + 1); double m = (sum[t] - sum[f]) / (t - f); o[i] = m > 0 ? (e[i] - m) / m : 0; v += o[i] * o[i]; }
        double cap = 2.5 * Math.sqrt(v / n); v = 0; for (int i = 0; i < n; i++) { o[i] = Math.min(o[i], cap); v += o[i] * o[i]; } // a knock cannot outweigh the beats
        double g = v > 0 ? 1 / Math.sqrt(v / n) : 0; for (int i = 0; i < n; i++) o[i] *= g;
        return o;
    }
    private static double[] unit(double[] c) { double v = 1e-12; for (double u : c) v += u * u; double g = 1 / Math.sqrt(v / c.length); double[] o = new double[c.length]; for (int i = 0; i < o.length; i++) o[i] = c[i] * g; return o; }
    /** How well a flattened curve matches itself at each shift: 1 is a perfect repeat. */
    static double[] repeat(double[] c, int maxLag) {
        int n = c.length; double[] ac = new double[maxLag + 2]; double z = 1e-12; for (double v : c) z += v * v;
        for (int l = LO - 1; l < ac.length && l < n; l++) { double s = 0; for (int i = 0; i + l < n; i++) s += c[i] * c[i + l]; ac[l] = s / z * n / (n - l); }
        return ac;
    }
    /** Shift of the shortest clear repeat, not a multiple of it, or 0. best[0] receives the strongest match. */
    static int period(double[] ac, int hi, double[] best) {
        double b = 0; for (int l = LO; l <= hi; l++) if (ac[l] > ac[l - 1] && ac[l] >= ac[l + 1] && ac[l] > b) b = ac[l];
        best[0] = b;
        int t = 0; for (int l = LO; l <= hi && b > 0 && t == 0; l++) if (ac[l] > ac[l - 1] && ac[l] >= ac[l + 1] && ac[l] >= SHORT * b) t = l;
        // The gap from the first to the second heart sound stays the same while the beat length varies with breathing, so it can
        // repeat more cleanly than the beat. A real fast heartbeat repeats again at twice its length; the gap does not.
        if (t > 0 && t < GAP_MAX && 2 * t + 5 < ac.length) {
            double twice = -1; for (int l = 2 * t - 4; l <= 2 * t + 4; l++) twice = Math.max(twice, ac[l]);
            int u = 0; for (int l = (int) (1.3 * t); l <= hi; l++) if (ac[l] > ac[l - 1] && ac[l] >= ac[l + 1] && (u == 0 || ac[l] > ac[u])) u = l;
            if (twice < TWICE * ac[t] && u > 0 && ac[u] >= LONGER * ac[t]) t = u;
        }
        return t;
    }
    /** The path of beats about T apart that together score highest. The beat length may drift, but a jump costs. */
    static int[] track(double[] c, int T) {
        int n = c.length, a = (int) (0.7 * T), b = (int) (1.4 * T); double[] d = new double[n], cost = new double[b + 1]; int[] from = new int[n];
        for (int l = a; l <= b; l++) { double q = Math.log(l / (double) T); cost[l] = TIGHT * q * q; }
        for (int i = 0; i < n; i++) {
            double best = 0; from[i] = -1; for (int l = a; l <= b && l <= i; l++) if (d[i - l] - cost[l] > best) { best = d[i - l] - cost[l]; from[i] = i - l; }
            d[i] = c[i] + best;
        }
        int e = argmax(d, n - T, n - 1), k = 0; for (int i = e; i >= 0; i = from[i]) k++;
        int[] o = new int[k]; for (int i = e; i >= 0; i = from[i]) o[--k] = i;
        return o;
    }
    /** Average over the beats of a curve, leaving out beat number skip, from pre points before each beat to len - pre after. */
    private static double[] typical(double[] c, int[] at, int pre, int len, int skip) {
        double[] o = new double[len];
        for (int j = 0; j < len; j++) { int k = 0; double s = 0; for (int i = 0; i < at.length; i++) { int q = at[i] - pre + j; if (i != skip && q >= 0 && q < c.length) { k++; s += c[q]; } } o[j] = k == 0 ? 0 : s / k; }
        return o;
    }
    private static double corr(double[] c, int from, double[] t) {
        double sx = 0, sy = 0, sxx = 0, syy = 0, sxy = 0; int k = 0;
        for (int j = 0; j < t.length; j++) { int q = from + j; if (q < 0 || q >= c.length) continue; double u = c[q], v = t[j]; k++; sx += u; sy += v; sxx += u * u; syy += v * v; sxy += u * v; }
        return k < 10 ? 0 : (k * sxy - sx * sy) / Math.sqrt(Math.max(1e-12, (k * sxx - sx * sx) * (k * syy - sy * sy)));
    }

    private static double mean(double[] e, int from, int to) { double s = 0; for (int i = from; i <= to; i++) s += e[i]; return s / (to - from + 1); }
    /** Loudness curve of one band, 200 points per second. */
    private static double[] loudness(float[] x, double fs, double lo, double hi, int skip, int k) {
        Biquad[] hp = Biquad.butter(true, 4, fs, lo), lp = Biquad.butter(false, 4, fs, hi); Envelope en = new Envelope(fs, 20); double[] e = new double[x.length - skip];
        for (int i = 0; i < x.length; i++) { double v = en.put(Biquad.run(lp, Biquad.run(hp, x[i]))); if (i >= skip) e[i - skip] = v; }
        return blockMean(e, k);
    }

    static Analysis run(float[] x, double fs) {
        Analysis a = new Analysis(); a.seconds = x.length / fs;
        int k = (int) Math.round(fs * STEP), skip = (int) (0.3 * fs);
        if (x.length < 6 * fs) { a.why = "the recording is shorter than 6 seconds"; return a; }
        // Loudness curves, one per search band. The last is the whole heart-sound band.
        int nb = BANDS.length; double[][] curve = new double[nb][];
        for (int b = 0; b < nb; b++) {
            curve[b] = loudness(x, fs, BANDS[b][0], BANDS[b][1], skip, k);
        }
        double[] e = curve[nb - 1]; int n = e.length; double t0 = skip / fs;
        double cap = pct(e, 0.97); if (cap <= 0) { a.why = "the recording is silent"; return a; }
        a.traceAt = t0; a.trace = new int[n / 2]; for (int i = 0; i < n / 2; i++) a.trace[i] = (int) Math.min(999, 999 * (e[2 * i] + e[2 * i + 1]) / 2 / (1.4 * cap));

        // Weight each band by how clearly it repeats, then find the beat length in the sum.
        int hi = Math.min(HI, n / 3); double[] c = new double[n], ec = new double[n], best = {0};
        for (int b = 0; b < nb; b++) {
            double[] fl = flatten(curve[b]); period(repeat(fl, hi), hi, best); double w = best[0] * best[0], mean = 1e-12; for (double v : curve[b]) mean += v / n;
            double top = pct(curve[b], 0.97); for (int i = 0; i < n; i++) { c[i] += w * fl[i]; ec[i] += w * Math.min(curve[b][i], top) / mean; }
        }
        c = unit(c); double med = pct(ec, 0.5);
        double[] ac = repeat(c, hi); int T = period(ac, hi, best); a.strength = best[0];
        if (T == 0) { a.why = "no regular beat was found"; return a; }

        // Follow the beats, learn what one beat looks like, then follow them again by that shape.
        int[] seq = track(c, T); if (seq.length < 5) { a.why = "too few beats were found"; return a; }
        int half = (int) (0.12 / STEP);
        for (int pass = 0; pass < 2; pass++) {
            double[] t = typical(c, seq, half, T, -1), s = new double[n]; double z = 1e-12;
            for (int i = 0; i < n; i++) { double q = 0; for (int j = Math.max(0, half - i); j < T && i - half + j < n; j++) q += t[j] * c[i - half + j]; s[i] = q; z += q * q; }
            z = Math.sqrt(z / n); for (int i = 0; i < n; i++) s[i] /= z;
            int[] q = track(s, T); if (q.length >= 5) seq = q;
        }
        // Settle on the loudest point close to each beat.
        for (int i = 0; i < seq.length; i++) seq[i] = argmax(ec, seq[i] - half / 3, seq[i] + half / 3);
        int cnt = seq.length; boolean[] ok = new boolean[cnt]; for (int i = 0; i < cnt; i++) ok[i] = ec[seq[i]] > 1.2 * med;
        // Does each beat look like all the others? Noise does not.
        double fit = 0; for (int i = 0; i < cnt; i++) fit += corr(c, seq[i] - half, typical(c, seq, half, T, i)); a.fit = fit / cnt;

        // The other heart sound sits at a steady place inside each beat. The shorter gap is S1 to S2.
        int gap = (int) (0.12 / STEP); double[] ty = typical(ec, seq, 0, T, -1); int o2 = argmax(ty, gap, T - gap);
        if (o2 < 0) { a.why = "the second heart sound was not found"; return a; }
        double f = o2 / (double) T; boolean firstIsS1 = f < 0.5;
        int[] p1 = new int[cnt], p2 = new int[cnt]; boolean[] both = new boolean[cnt]; int nc = 0;
        for (int i = 0; i + 1 < cnt; i++) {
            int len = seq[i + 1] - seq[i], at = firstIsS1 ? seq[i] + o2 : seq[i + 1] - (T - o2), r = (int) (0.05 / STEP), b = argmax(ec, Math.max(seq[i] + gap / 2, at - r), Math.min(seq[i + 1] - gap / 2, at + r));
            boolean good = ok[i] && ok[i + 1] && b >= 0 && ec[b] > 1.1 * med; if (b < 0) b = Math.max(seq[i] + 1, Math.min(seq[i + 1] - 1, at));
            if (firstIsS1) { p1[nc] = seq[i]; p2[nc] = b; both[nc++] = good; }
            else { p1[nc] = b; p2[nc] = seq[i + 1]; both[nc++] = good; }
        }
        // Whole beats: S1, S2 and the next S1 all found.
        double[] iv = new double[nc], sg = new double[nc], ch = new double[nc], sys = new double[nc], mid = loudness(x, fs, 150, 600, skip, k); int ni = 0, nd = 0, nm = 0, goodBeats = 0, in = (int) (0.07 / STEP), out = (int) (0.06 / STEP); boolean prev = false;
        for (int i = 0; i < nc; i++) {
            if (both[i]) goodBeats++;
            boolean whole = i + 1 < nc && both[i] && both[i + 1]; int len = whole ? p1[i + 1] - p1[i] : 0; whole &= len >= 0.7 * T && len <= 1.4 * T;
            if (whole) { iv[ni] = len * STEP; sg[ni++] = (p2[i] - p1[i]) * STEP; if (prev) ch[nd++] = Math.abs(iv[ni - 1] - iv[ni - 2]); }
            prev = whole; if (!whole) continue;
            int sA = p1[i] + in, sB = p2[i] - out, dA = p2[i] + in, dB = p1[i + 1] - out;
            if (sB - sA >= 3 && dB - dA >= 3) sys[nm++] = 20 * Math.log10((mean(mid, sA, sB) + 1e-9) / (mean(mid, dA, dB) + 1e-9));
        }
        a.found = goodBeats / (double) nc; a.beats = ni;
        a.s1 = new double[nc]; a.s2 = new double[nc]; for (int i = 0; i < nc; i++) { a.s1[i] = t0 + p1[i] * STEP; a.s2[i] = t0 + p2[i] * STEP; }
        if (ni < 5) { a.why = "too few clean beats (" + ni + ")"; return a; }
        double[] ivs = Arrays.copyOf(iv, ni);
        a.cycle = pct(ivs, 0.5); a.rate = 60 / a.cycle; a.spread = (pct(ivs, 0.75) - pct(ivs, 0.25)) / a.cycle; a.s1s2 = pct(Arrays.copyOf(sg, ni), 0.5);
        a.slow = 60 / pct(ivs, 0.95); a.fast = 60 / pct(ivs, 0.05); a.change = nd == 0 ? Double.NaN : pct(Arrays.copyOf(ch, nd), 0.5);
        if (nm >= 5) a.between = pct(Arrays.copyOf(sys, nm), 0.5);
        a.above = 20 * Math.log10((pct(e, 0.95) + 1e-9) / (pct(e, 0.2) + 1e-9)); a.pitch = pitch(x, fs, a.s1);

        // Typical beat: line the beats up on S1 and take the middle value at each moment, so knocks and noise drop out.
        int pre = (int) Math.round(a.avgPre / STEP), len = pre + (int) Math.round(a.cycle / STEP) + (int) Math.round(0.12 / STEP), rows = 0; double[][] seg = new double[nc][];
        for (int i = 0; i < nc; i++) if (both[i] && p1[i] - pre >= 0 && p1[i] - pre + len <= n) seg[rows++] = Arrays.copyOfRange(e, p1[i] - pre, p1[i] - pre + len);
        if (rows >= 4) {
            a.avg = new float[len]; a.avgLo = new float[len]; a.avgHi = new float[len]; double[] col = new double[rows];
            for (int j = 0; j < len; j++) { for (int r = 0; r < rows; r++) col[r] = seg[r][j]; a.avg[j] = (float) pct(col, 0.5); a.avgLo[j] = (float) pct(col, 0.25); a.avgHi[j] = (float) pct(col, 0.75); }
        }
        // Chance that this is a heartbeat at the right rate, from recordings with a known rate and from noise (docs/validation.md).
        double sure = SURE[0] + SURE[1] * a.fit + SURE[2] * Math.log(Math.max(a.strength, 0.01)) + SURE[3] * a.spread + SURE[4] * a.found + SURE[5] * Math.log(Math.max(1, a.beats));
        if (a.spread > 0.5) a.why = "the beat length varies too much";
        else if (sure < SURE_MIN) a.why = "the beats are too faint or too noisy";
        else a.reliable = true;
        a.beatT = a.s1; a.beatLen = new double[nc]; a.beatOdd = new int[nc];
        for (int i = 0; i < nc; i++) { if (i + 1 < nc && both[i] && both[i + 1]) a.beatLen[i] = (p1[i + 1] - p1[i]) * STEP; int pk = argmax(e, p1[i], Math.min(n - 1, p1[i] + T)); if (e[pk] > 4 * cap) a.beatOdd[i] = 2; }
        // An irregular heart fails the check above, which expects an even beat. It still passes when the beats sound alike with quiet between them.
        a.rhythm(c, ec, e, cap, Arrays.copyOf(p1, nc), T, (int) Math.round(a.s1s2 / STEP), t0, !a.reliable);
        return a;
    }

    /**
     * Finds every beat again by its sound alone, first and second heart sound together, with hardly any opinion on when it should come,
     * so that early beats and pauses stay where they are. Then compares each gap with the gaps around it.
     */
    private void rhythm(double[] c, double[] ec, double[] e, double cap, int[] p1, int T, int o2, double t0, boolean decide) {
        // Loudness on one scale for the whole recording: in a pause it must stay silent.
        int n = c.length; double avg = 0; for (double v : ec) avg += v / n; c = new double[n]; for (int i = 0; i < n; i++) c[i] = Math.pow(ec[i], POW) ; avg = 0; for (double v : c) avg += v / n; for (int i = 0; i < n; i++) c[i] -= avg;
        int pre = (int) (0.1 / STEP), len = pre + o2 + pre; double[] t = typical(c, p1, pre, len, -1), s = new double[n], at = new double[p1.length];
        for (int i = 0; i < n; i++) { double q = 0; for (int j = Math.max(0, pre - i); j < len && i - pre + j < n; j++) q += t[j] * c[i - pre + j]; s[i] = q; }
        for (int i = 0; i < at.length; i++) at[i] = s[Math.max(0, argmax(s, p1[i] - 6, p1[i] + 6))];
        double ref = Math.max(1e-9, pct(at, 0.5)); int lo = Math.max(o2 + pre / 2, (int) (0.45 * T)), hi = (int) (2.6 * T);
        double[] d = new double[n], cost = new double[hi + 1]; int[] from = new int[n];
        for (int l = lo; l <= hi; l++) { double q = Math.log(l / (double) T); cost[l] = LOOSE * q * q; }
        for (int i = 0; i < n; i++) {
            double best = 0; from[i] = -1; for (int l = lo; l <= hi && l <= i; l++) if (d[i - l] - cost[l] > best) { best = d[i - l] - cost[l]; from[i] = i - l; }
            d[i] = Math.min(1.5, s[i] / ref) - NEED + best;
        }
        int end = argmax(d, 0, n - 1), k = 0; for (int i = end; i >= 0; i = from[i]) k++;
        int[] q = new int[k]; for (int i = end; i >= 0; i = from[i]) q[--k] = i;
        int nb = q.length; double[] s1 = new double[nb], s2 = new double[nb], iv = new double[nb];
        for (int i = 0; i < nb; i++) {
            int two = argmax(ec, q[i] + o2 - 8, q[i] + o2 + 8); s1[i] = t0 + q[i] * STEP; s2[i] = t0 + (two < 0 ? q[i] + o2 : two) * STEP;
            if (i + 1 < nb) iv[i] = (q[i + 1] - q[i]) * STEP;
        }
        // In noise this pass sees jumps that are not there. Then the even beat found before is the better answer, and the rhythm is left open.
        if (nb < 9) return;
        double[] like = new double[nb], rest = new double[nb - 1], gap = Arrays.copyOf(iv, nb - 1), two = new double[nb], step = new double[nb - 2];
        for (int i = 0; i < nb; i++) { like[i] = corr(c, q[i] - pre, typical(c, q, pre, len, i)); two[i] = s2[i] - s1[i]; }
        for (int i = 0; i + 1 < nb; i++) { int b = argmax(ec, q[i] + o2 + pre, q[i + 1] - pre / 2); rest[i] = b < 0 ? 1 : 2 * ec[b] / Math.max(1e-9, ec[q[i]] + ec[Math.min(n - 1, q[i] + o2)]); if (i > 0) step[i - 1] = Math.abs(gap[i] - gap[i - 1]); }
        if (pct(like, 0.5) < ALIKE || pct(rest, 0.5) > QUIET) return;
        rhythm = true; this.s1 = beatT = s1; this.s2 = s2; beatLen = iv; beatOdd = new int[nb];
        if (decide) { reliable = true; why = ""; beats = nb - 1; cycle = pct(gap, 0.5); rate = 60 * (nb - 1) / (s1[nb - 1] - s1[0]); s1s2 = pct(two, 0.5); change = pct(step, 0.5); slow = 60 / pct(gap, 0.95); fast = 60 / pct(gap, 0.05); }
        // Usual gap at each beat: middle of the four before and the four after, so slow changes with breathing do not count.
        int gaps = 0, swings = 0; double[] near = new double[8]; early = pauses = 0;
        for (int i = 0; i + 1 < nb; i++) {
            int m = 0; for (int j = i - 4; j <= i + 4; j++) if (j != i && j >= 0 && j + 1 < nb) near[m++] = iv[j];
            double usual = m < 4 ? cycle : pct(Arrays.copyOf(near, m), 0.5); boolean weak = s[q[i]] < CLEAR * ref || s[q[i + 1]] < CLEAR * ref;
            int pk = argmax(e, q[i], q[i + 1]); boolean knock = e[pk] > 4 * cap;
            if (i > 0) { gaps++; if (Math.abs(iv[i] - iv[i - 1]) > 0.12 * cycle) swings++; }
            if (knock) { if (beatOdd[i] == 0) beatOdd[i] = 2; }
            else if (weak) continue;
            else if (iv[i] < EARLY * usual) { beatOdd[i + 1] = 1; early++; } // the beat that ends a short gap came early
            else if (iv[i] > LATE * usual && beatOdd[i] != 1) { beatOdd[i] = 4; pauses++; } // the longer gap after an early beat belongs to it
        }
        for (int i = 0; i < nb; i++) if (beatOdd[i] == 0 && corr(c, q[i] - pre, t) < 0.15) beatOdd[i] = 3;
        swing = gaps == 0 ? 0 : swings / (double) gaps;
        if (swing >= UNEVEN && nb > 2) rate = 60 * (nb - 1) / (s1[nb - 1] - s1[0]); // no usual beat length, so count
    }
    /** How the sound-only pass weighs things: loudness exponent, cost of an unusual gap, least likeness of a beat, how clear a beat must be to be judged, limits for early and late. */
    static final double POW = 0.7, LOOSE = 0.6, NEED = 0.5, CLEAR = 0.7, EARLY = 0.78, LATE = 1.4;
    /** For an irregular heart: least likeness of the beats, and most sound between them compared with the beats. Noise reaches 0.74 and rarely goes below 0.7. */
    /** From this share of jumps on the rhythm is called irregular throughout. */
    static final double UNEVEN = 0.5;
    private static final double ALIKE = 0.78, QUIET = 0.6;

    /** Strongest frequency between 30 and 250 Hz in the 128 ms around each first heart sound. */
    private static double pitch(float[] x, double fs, double[] at) {
        int N = 2048, w = (int) (0.128 * fs); double[] sum = new double[N / 2];
        for (double t : at) {
            int from = (int) ((t - 0.025) * fs) - w / 2; if (from < 0 || from + w > x.length) continue; // the loudness curve runs 25 ms late
            double[] re = new double[N], im = new double[N]; for (int i = 0; i < w; i++) re[i] = x[from + i] * Math.sin(Math.PI * i / w);
            PcgDenoiser.fft(re, im, false); double z = 1e-9; for (int k = (int) (30 * N / fs); k < 250 * N / fs; k++) z += re[k] * re[k] + im[k] * im[k];
            for (int k = 0; k < N / 2; k++) sum[k] += (re[k] * re[k] + im[k] * im[k]) / z; // each beat counts the same, so a knock does not decide
        }
        return argmax(sum, (int) Math.ceil(30 * N / fs), (int) (250 * N / fs)) * fs / N;
    }

    private static String arr(float[] v) { StringBuilder s = new StringBuilder("["); for (int i = 0; i < v.length; i++) { if (i > 0) s.append(','); s.append(Math.round(v[i] * 100) / 100.0); } return s.append(']').toString(); }
    private static String arr(double[] v) { StringBuilder s = new StringBuilder("["); for (int i = 0; i < v.length; i++) { if (i > 0) s.append(','); s.append(Math.round(v[i] * 1000) / 1000.0); } return s.append(']').toString(); }
    private static String num(double v) { return Double.isNaN(v) || Double.isInfinite(v) ? "null" : String.format(Locale.ROOT, "%.3f", v); }
    String json() {
        return "{\"reliable\":" + reliable + ",\"why\":\"" + why + "\",\"seconds\":" + num(seconds) + ",\"rate\":" + num(rate) + ",\"cycle\":" + num(cycle) + ",\"s1s2\":" + num(s1s2) + ",\"spread\":" + num(spread)
                + ",\"beats\":" + beats + ",\"found\":" + num(found) + ",\"slow\":" + num(slow) + ",\"fast\":" + num(fast) + ",\"change\":" + num(change) + ",\"above\":" + num(above) + ",\"pitch\":" + num(pitch) + ",\"between\":" + num(between) + ",\"rhythm\":" + rhythm + ",\"early\":" + early + ",\"pauses\":" + pauses + ",\"swing\":" + num(swing) + ",\"uneven\":" + (swing >= UNEVEN) + ",\"traceAt\":" + num(traceAt) + ",\"trace\":" + Arrays.toString(trace).replace(" ", "")
                + ",\"bt\":" + arr(beatT) + ",\"bi\":" + arr(beatLen) + ",\"bo\":" + Arrays.toString(beatOdd).replace(" ", "") + ",\"s1\":" + arr(s1) + ",\"s2\":" + arr(s2) + ",\"step\":" + STEP + ",\"pre\":" + avgPre + ",\"avg\":" + arr(avg) + ",\"lo\":" + arr(avgLo) + ",\"hi\":" + arr(avgHi) + "}";
    }
}
