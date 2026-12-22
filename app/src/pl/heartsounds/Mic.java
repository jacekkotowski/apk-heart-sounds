package pl.heartsounds;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.MicrophoneInfo;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.util.Log;

/** Opens the microphone with as little processing as the phone allows. Used for listening and for recording. */
final class Mic {
    final AudioRecord rec; final int rate; final String info;

    static boolean unprocessedSupported(Context c) {
        return "true".equals(c.getSystemService(AudioManager.class).getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
    }
    private static String sourceName(int s) {
        return s == MediaRecorder.AudioSource.UNPROCESSED ? "unprocessed" : s == MediaRecorder.AudioSource.VOICE_RECOGNITION ? "voice recognition" : s == MediaRecorder.AudioSource.MIC ? "microphone" : s == MediaRecorder.AudioSource.CAMCORDER ? "camcorder" : "source " + s;
    }
    /** The phone's bottom microphone, when Android names it. Many phones do not, and then Android picks the microphone. */
    private static AudioDeviceInfo bottomMic(Context c) {
        for (AudioDeviceInfo d : c.getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_INPUTS))
            if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC && d.getAddress() != null && d.getAddress().toLowerCase(java.util.Locale.ROOT).contains("bottom")) return d;
        return null;
    }

    Mic(Context c, int source, int device) {
        // Unprocessed first, then sources that Android also leaves mostly untouched. 48 kHz first, 44.1 kHz as fallback.
        int[] sources = {source, MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC}; int used = -1, r = 0; AudioRecord rec = null;
        for (int s = 0; s < sources.length && rec == null; s++) {
            if (s > 0 && sources[s] == source) continue;
            if (sources[s] == MediaRecorder.AudioSource.UNPROCESSED && !unprocessedSupported(c)) continue;
            for (int tryRate : new int[]{48000, 44100}) {
                int min = AudioRecord.getMinBufferSize(tryRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (min <= 0) continue;
                AudioRecord a = null;
                try { a = new AudioRecord(sources[s], tryRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, tryRate)); } catch (Exception ignored) {}
                if (a != null && a.getState() == AudioRecord.STATE_INITIALIZED) { rec = a; r = tryRate; used = sources[s]; break; }
                if (a != null) a.release();
            }
        }
        if (rec == null) throw new IllegalStateException("the microphone did not start");
        this.rec = rec; rate = r;
        try {
            // Switch off any automatic gain, noise suppression and echo cancelling attached to this recording.
            StringBuilder fx = new StringBuilder(); int sid = rec.getAudioSessionId();
            try { if (AutomaticGainControl.isAvailable()) { AutomaticGainControl e = AutomaticGainControl.create(sid); if (e != null) { if (e.getEnabled()) { e.setEnabled(false); fx.append(" AGC off"); } e.release(); } } } catch (Exception ignored) {}
            try { if (NoiseSuppressor.isAvailable()) { NoiseSuppressor e = NoiseSuppressor.create(sid); if (e != null) { if (e.getEnabled()) { e.setEnabled(false); fx.append(" NS off"); } e.release(); } } } catch (Exception ignored) {}
            try { if (AcousticEchoCanceler.isAvailable()) { AcousticEchoCanceler e = AcousticEchoCanceler.create(sid); if (e != null) { if (e.getEnabled()) { e.setEnabled(false); fx.append(" AEC off"); } e.release(); } } } catch (Exception ignored) {}
            AudioDeviceInfo want = null;
            if (device == 0) want = bottomMic(c);
            else for (AudioDeviceInfo d : c.getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_INPUTS)) if (d.getId() == device) want = d;
            if (want != null) rec.setPreferredDevice(want);
            rec.startRecording();
            if (rec.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IllegalStateException("another app may be using the microphone");
            StringBuilder mics = new StringBuilder();
            try { for (MicrophoneInfo m : rec.getActiveMicrophones()) { String ad = m.getAddress(); mics.append(mics.length() > 0 ? "+" : "").append(ad == null || ad.isEmpty() ? m.getDescription() : ad); } } catch (Exception ignored) {}
            AudioDeviceInfo rd = rec.getRoutedDevice();
            info = (r / 1000.0) + " kHz · " + sourceName(used) + (used != source ? " (fallback)" : "") + (mics.length() > 0 ? " · mic " + mics : rd != null ? " · " + MainActivity.micName(rd) : "") + fx;
            Log.i("HeartSounds", "microphone: " + info + ", requested source " + sourceName(source) + ", preferred device " + (want == null ? "none" : MainActivity.micName(want)));
        } catch (RuntimeException e) { rec.release(); throw e; }
    }
    /** Fills the buffer. Returns false when run turned false first. */
    boolean read(short[] pcm, java.util.function.BooleanSupplier run) {
        int got = 0;
        while (got < pcm.length && run.getAsBoolean()) { int k = rec.read(pcm, got, pcm.length - got); if (k < 0) throw new IllegalStateException("read error " + k); got += k; }
        return got == pcm.length;
    }
    void close() { try { rec.stop(); } catch (Exception ignored) {} rec.release(); }
    /** Loudest sample as 0 to 1 on a 60 dB scale. */
    static float level(int peak) { return (float) Math.max(0, Math.min(1, 1 + 20 * Math.log10(Math.max(peak, 1) / 32767.0) / 60)); }
}
