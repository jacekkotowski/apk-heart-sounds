package pl.heartsounds;

import de.sciss.jump3r.mp3.*;
import java.io.IOException;
import java.io.OutputStream;

/**
 * MP3 writer for heart sounds, on top of jump3r (LAME in Java, LGPL, app/libs). Android has no MP3 encoder of its own.
 * LAME normally throws away what people barely hear, which starts with the lowest notes, so that is switched off.
 */
final class Mp3 {
    static final int KBPS = 32;

    /** Raises the sample rate by a whole number with a windowed-sinc filter. */
    static float[] upsample(float[] x, int k) {
        int half = 16 * k; double[] h = new double[2 * half + 1];
        for (int i = -half; i <= half; i++) { double t = i / (double) k; h[i + half] = (i == 0 ? 1 : Math.sin(Math.PI * t) / (Math.PI * t)) * (0.5 + 0.5 * Math.cos(Math.PI * i / (half + 1.0))); }
        float[] y = new float[x.length * k];
        for (int i = 0; i < y.length; i++) { double s = 0; for (int j = Math.max(0, (i - half + k - 1) / k); j <= Math.min(x.length - 1, (i + half) / k); j++) s += x[j] * h[i - j * k + half]; y[i] = (float) s; }
        return y;
    }

    /** Writes 16-bit-scale samples at about 4 kHz as a mono MP3 at 16 kHz (22.05 kHz for 44.1 kHz recordings). */
    static void write(float[] x, int fs, String title, OutputStream o) throws IOException {
        int up = fs == 4410 ? 5 : 16000 / fs, rate = fs * up; if (rate != 16000 && rate != 22050) throw new IOException("this sample rate can't be saved as MP3");
        float[] y = upsample(x, up);
        // jump3r wants its parts wired together by hand.
        Lame lame = new Lame(); GainAnalysis ga = new GainAnalysis(); BitStream bs = new BitStream(); Presets p = new Presets(); QuantizePVT qp = new QuantizePVT(); Quantize qu = new Quantize();
        VBRTag vbr = new VBRTag(); Version ver = new Version(); ID3Tag id3 = new ID3Tag(); Reservoir rv = new Reservoir(); Takehiro tak = new Takehiro(); de.sciss.jump3r.mpg.MPGLib mpg = new de.sciss.jump3r.mpg.MPGLib();
        lame.setModules(ga, bs, p, qp, qu, vbr, ver, id3, mpg); bs.setModules(ga, mpg, ver, vbr); id3.setModules(bs, ver); p.setModules(lame); qu.setModules(bs, rv, qp, tak);
        qp.setModules(tak, rv, lame.enc.psy); rv.setModules(bs); tak.setModules(qp); vbr.setModules(lame, bs, ver);
        LameGlobalFlags g = lame.lame_init();
        g.num_channels = 1; g.in_samplerate = rate; g.out_samplerate = rate; g.mode = MPEGMode.MONO; g.brate = KBPS; g.quality = 2;
        g.noATH = true; g.ATHtype = 0; g.lowpassfreq = -1; g.highpassfreq = -1; g.bWriteVbrTag = false; g.write_id3tag_automatic = true;
        id3.id3tag_init(g); id3.id3tag_set_title(g, title); id3.id3tag_set_artist(g, "Heart Sounds");
        if (lame.lame_init_params(g) < 0) throw new IOException("the MP3 encoder did not start");
        byte[] out = new byte[1 << 16]; int[] l = new int[1152];
        for (int i = 0; i < y.length; i += l.length) {
            int n = Math.min(l.length, y.length - i); for (int j = 0; j < n; j++) l[j] = Math.round(Math.max(-32767, Math.min(32767, y[i + j])) * 65536);
            int k = lame.lame_encode_buffer_int(g, l, l, n, out, 0, out.length); if (k < 0) throw new IOException("MP3 error " + k); o.write(out, 0, k);
        }
        int k = lame.lame_encode_flush(g, out, 0, out.length); if (k > 0) o.write(out, 0, k);
    }
}
