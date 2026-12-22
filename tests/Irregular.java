package pl.heartsounds;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Tests the detection of early beats and pauses. Takes real annotated recordings (CirCor layout), cuts them at the annotated beats and puts them
 * together again with a known rhythm: "even" as recorded, "early" every 8th beat 30% early followed by a longer gap, "pause" every 8th beat missing,
 * "random" every beat a different length. Usage: Irregular folder kind [noise in dB as in Eval]. Prints one CSV row per recording.
 */
public class Irregular {
    public static void main(String[] a) throws Exception {
        File[] fs = new File(a[0]).listFiles((d, n) -> n.endsWith(".wav")); java.util.Arrays.sort(fs); String kind = a[1];
        System.out.println("file,reliable,seconds,beats,trueEarly,gotEarly,falseEarly,truePause,gotPause,falsePause,swing,rate,trueRate");
        for (File f : fs) {
            int[] r = {0}; float[] x = Eval.wav(f, r); int fr = r[0]; List<double[]> ann = new ArrayList<>();
            for (String l : Files.readAllLines(new File(f.getPath().replace(".wav", ".tsv")).toPath())) { String[] p = l.trim().split("\\s+"); if (p.length > 2) ann.add(new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2])}); }
            // Whole beats in a row: S1, systole, S2, diastole.
            List<int[]> beats = new ArrayList<>(), run = new ArrayList<>();
            for (int i = 0; i < ann.size(); i++) {
                boolean ok = i + 3 < ann.size() && ann.get(i)[2] == 1 && ann.get(i + 1)[2] == 2 && ann.get(i + 2)[2] == 3 && ann.get(i + 3)[2] == 4;
                if (ok) { run.add(new int[]{(int) ((ann.get(i)[0] - 0.02) * fr), (int) ((ann.get(i + 2)[1] + 0.03) * fr), (int) ((ann.get(i + 3)[1] - 0.02) * fr)}); i += 3; }
                else { if (run.size() > beats.size()) beats = run; run = new ArrayList<>(); }
            }
            if (run.size() > beats.size()) beats = run; if (beats.size() < 14) continue;
            float[] y = new float[x.length * 3]; int n = 0; Random R = new Random(f.getName().hashCode()); List<Double> early = new ArrayList<>(), pause = new ArrayList<>(), at = new ArrayList<>(); boolean moved = false;
            for (int i = 0; i < beats.size(); i++) {
                int[] b = beats.get(i); int sound = b[1] - b[0], rest = Math.max(1, b[2] - b[1]), len = b[2] - b[0], want = rest; boolean drop = false;
                // Only where the pause between beats is long enough to lose 30% of the beat, which it is not in the fastest hearts.
                if (kind.equals("early") && i % 8 == 5) { moved = rest - 0.3 * len > 0.04 * fr; if (moved) want = (int) (rest - 0.3 * len); }
                if (kind.equals("early") && i % 8 == 6 && moved) { { early.add(n / (double) fr); want = (int) (rest + 0.3 * len); } }
                if (kind.equals("pause") && i % 8 == 5) { drop = true; pause.add(at.get(at.size() - 1)); }
                if (kind.equals("random")) want = Math.max(rest / 5, (int) (rest + len * (0.7 * R.nextDouble() - 0.3)));
                if (!drop) at.add(n / (double) fr); else want += sound;
                if (!drop) { for (int j = b[0]; j < b[1] && j < x.length; j++) y[n++] = x[Math.max(0, j)]; }
                // Diastole of the wanted length: from the recording, played back and forth when more is needed, with the end faded into the next beat's start.
                for (int j = 0; j < want && n < y.length; j++) { int q = j % (2 * rest); if (q >= rest) q = 2 * rest - 1 - q; y[n++] = x[Math.min(x.length - 1, b[1] + q)]; }
            }
            // As recorded, real early beats and pauses can be there too: take them from the annotation by the app's own rule.
            if (kind.equals("even")) for (int i = 0; i + 1 < at.size(); i++) {
                List<Double> near = new ArrayList<>(); for (int j = i - 4; j <= i + 4; j++) if (j != i && j >= 0 && j + 1 < at.size()) near.add(at.get(j + 1) - at.get(j)); java.util.Collections.sort(near);
                double u = near.get(near.size() / 2), v = at.get(i + 1) - at.get(i); if (v < Analysis.EARLY * u) early.add(at.get(i + 1)); else if (v > Analysis.LATE * u) pause.add(at.get(i));
            }
            float[] z = java.util.Arrays.copyOf(y, n); if (a.length > 2) z = Eval.phone(z, fr, a[2], f.getName().hashCode());
            Analysis an = Analysis.run(z, fr); int[] c = new int[4];
            for (int i = 0; i < an.beatOdd.length; i++) if (an.beatOdd[i] == 1) { if (near(early, an.beatT[i])) c[0]++; else c[1]++; } else if (an.beatOdd[i] == 4) { if (near(pause, an.beatT[i])) c[2]++; else c[3]++; }
            System.out.printf(Locale.ROOT, "%s,%b,%.1f,%d,%d,%d,%d,%d,%d,%d,%.2f,%.1f,%.1f%n", f.getName().replace(".wav", ""), an.reliable && an.rhythm, n / (double) fr, at.size(), early.size(), c[0], c[1], pause.size(), c[2], c[3], an.swing, an.rate, 60 * (at.size() - 1) / (at.get(at.size() - 1) - at.get(0)));
        }
    }
    static boolean near(List<Double> l, double t) { for (double v : l) if (Math.abs(v + 0.08 - t) < 0.35) return true; return false; }
}
