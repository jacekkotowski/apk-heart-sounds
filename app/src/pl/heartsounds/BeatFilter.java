package pl.heartsounds;

/**
 * Noise reduction that knows where the beats are. All beats are laid on top of each other and, for every moment after the
 * first heart sound and every frequency, the middle value over the beats is taken: that is the heart, because it repeats.
 * What stays level through the whole beat is noise and is lowered. A sound far above the usual one at that moment, such as
 * a knock, a word or rubbing, is pulled down to the usual level.
 * It needs beats that were found reliably, and it makes beats look more alike, so measurements never use it.
 */
final class BeatFilter {
    private static final int N = PcgDenoiser.N, HOP = PcgDenoiser.HOP, BINS = PcgDenoiser.BINS;
    /** A moment this many times louder in power than the typical beat is treated as a disturbance. */
    private static final double EXTRA = 6;

    static float[] run(float[] x, double fs, double[] s1, double floor) {
        int frames = x.length / HOP + 4, nb = s1.length; double[] win = new double[N], re = new double[N], im = new double[N];
        for (int i = 0; i < N; i++) win[i] = Math.sin(Math.PI * (i + 0.5) / N);
        float[][] pw = new float[frames][BINS]; // frame f is centred on sample (f - 1) * HOP
        for (int f = 0; f < frames; f++) {
            load(x, f, win, re, im); PcgDenoiser.fft(re, im, false);
            for (int k = 0; k < BINS; k++) pw[f][k] = (float) (re[k] * re[k] + im[k] * im[k]);
        }
        // Place in the beat of every frame: counted from the last first heart sound, but from the next one when that is close.
        double[] iv = new double[nb - 1]; for (int i = 0; i + 1 < nb; i++) iv[i] = s1[i + 1] - s1[i]; java.util.Arrays.sort(iv);
        double cyc = iv[iv.length / 2]; int pre = (int) Math.round(0.12 * fs / HOP), len = pre + (int) Math.ceil(cyc * fs / HOP); int[] at = new int[frames];
        for (int f = 0, b = -1; f < frames; f++) {
            double t = (f - 1) * HOP / fs; while (b + 1 < nb && t >= s1[b + 1]) b++;
            double since = b < 0 ? cyc - (s1[0] - t) % cyc : (t - s1[b]) % (b + 1 < nb ? 1e9 : cyc), until = b + 1 < nb ? s1[b + 1] - t : cyc - since;
            if (b < 0) until = (s1[0] - t) % cyc;
            int q = until < 0.12 ? pre - (int) Math.round(until * fs / HOP) : pre + (int) Math.round(since * fs / HOP); at[f] = Math.max(0, Math.min(len - 1, q));
        }
        double[][] typ = new double[len][BINS]; int[] cnt = new int[len]; for (int q : at) cnt[q]++;
        double[][] col = new double[len][]; for (int q = 0; q < len; q++) col[q] = new double[cnt[q]];
        for (int k = 0; k < BINS; k++) {
            int[] n = new int[len]; for (int f = 0; f < frames; f++) col[at[f]][n[at[f]]++] = pw[f][k];
            for (int q = 0; q < len; q++) { java.util.Arrays.sort(col[q]); typ[q][k] = cnt[q] == 0 ? -1 : col[q][cnt[q] / 2]; }
            for (int q = 1; q < len; q++) if (typ[q][k] < 0) typ[q][k] = typ[q - 1][k];
            if (typ[0][k] < 0) typ[0][k] = 0;
        }
        double[][] gain = new double[len][BINS]; double[] lev = new double[len];
        for (int k = 0; k < BINS; k++) {
            for (int q = 0; q < len; q++) lev[q] = (typ[Math.max(0, q - 1)][k] + 2 * typ[q][k] + typ[Math.min(len - 1, q + 1)][k]) / 4;
            double[] s = lev.clone(); java.util.Arrays.sort(s); double noise = 1.3 * s[len / 4] + 1e-9; // the quiet quarter of the beat
            for (int q = 0; q < len; q++) gain[q][k] = Math.max(floor, 1 - noise / Math.max(lev[q], 1e-9));
        }
        double[] y = new double[x.length + 2 * N]; float[] out = new float[x.length]; double[] g = new double[BINS];
        for (int f = 0; f < frames; f++) {
            int q = at[f]; load(x, f, win, re, im); PcgDenoiser.fft(re, im, false);
            for (int k = 0; k < BINS; k++) {
                double near = Math.max(typ[q][k], Math.max(typ[Math.max(0, q - 1)][k], typ[Math.min(len - 1, q + 1)][k])) * EXTRA + 1e-9; // beats shift a little
                g[k] = gain[q][k] * (pw[f][k] > near ? Math.sqrt(near / pw[f][k]) : 1);
            }
            for (int k = 0; k < BINS; k++) {
                double sm = 0.25 * g[Math.max(0, k - 1)] + 0.5 * g[k] + 0.25 * g[Math.min(BINS - 1, k + 1)]; re[k] *= sm; im[k] *= sm;
                if (k > 0 && k < N / 2) { re[N - k] = re[k]; im[N - k] = -im[k]; }
            }
            PcgDenoiser.fft(re, im, true); int from = (f - 1) * HOP - N / 2 + N;
            for (int i = 0; i < N; i++) if (from + i >= 0 && from + i < y.length) y[from + i] += re[i] * win[i] * 0.5;
        }
        for (int i = 0; i < out.length; i++) out[i] = (float) y[i + N];
        return out;
    }
    private static void load(float[] x, int f, double[] win, double[] re, double[] im) {
        int from = (f - 1) * HOP - N / 2; for (int i = 0; i < N; i++) { int q = from + i; re[i] = q >= 0 && q < x.length ? x[q] * win[i] : 0; im[i] = 0; }
    }
}
