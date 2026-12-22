package pl.heartsounds;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.MediaRecorder;
import android.os.IBinder;
import android.os.VibrationEffect;
import android.os.Vibrator;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/** Records the raw microphone signal to a WAV file in a foreground service, so it continues with the screen off. */
public class RecService extends Service {
    static final int MAX_SECONDS = 300;
    static volatile boolean running, clipped;
    static volatile int countdown;
    static volatile float level;
    static volatile long samples, clipUntil;
    static volatile int rate = 48000, limitSec;
    static volatile String file, error, notice, info = "";
    private static final String CH = "rec";

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent in, int flags, int id) {
        if (in != null && "stop".equals(in.getAction())) { running = false; return START_NOT_STICKY; }
        if (in == null || running) return START_NOT_STICKY;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH, "Recording", NotificationManager.IMPORTANCE_LOW));
        PendingIntent ps = PendingIntent.getService(this, 1, new Intent(this, RecService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getActivity(this, 2, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CH).setContentTitle("Recording").setContentText("Heart Sounds is recording")
                .setSmallIcon(getResources().getIdentifier("ic", "drawable", getPackageName())).setContentIntent(open).setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Stop", ps).build()).build();
        try {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } catch (Exception e) { error = "Can't record in the background: " + e.getMessage(); stopSelf(); return START_NOT_STICKY; }
        final int source = in.getIntExtra("source", MediaRecorder.AudioSource.UNPROCESSED), device = in.getIntExtra("device", 0), dur = in.getIntExtra("dur", 30), delay = in.getIntExtra("delay", 3);
        final Cfg cfg = new Cfg(in.getDoubleExtra("lo", 20), in.getDoubleExtra("hi", 200), in.getDoubleExtra("hum", 0), in.getDoubleExtra("floor", 0.2));
        final String path = in.getStringExtra("path");
        file = path; error = null; running = true; samples = 0; level = 0; clipped = false; info = "";
        limitSec = dur <= 0 ? MAX_SECONDS : Math.min(dur, MAX_SECONDS); countdown = delay;
        new Thread(() -> loop(path, source, device, delay, cfg), "rec").start();
        return START_NOT_STICKY;
    }

    private void buzz(long... ms) {
        try {
            Vibrator v = getSystemService(Vibrator.class);
            if (v != null) v.vibrate(ms.length == 1 ? VibrationEffect.createOneShot(ms[0], VibrationEffect.DEFAULT_AMPLITUDE) : VibrationEffect.createWaveform(ms, -1));
        } catch (Exception ignored) {}
    }

    private void loop(String path, int source, int device, int delay, Cfg cfg) {
        Mic mic = null; Live live = null; OutputStream out = null; File f = new File(path); int r = 0;
        try {
            mic = new Mic(this, source, device); rate = r = mic.rate; info = mic.info; live = new Live(r, cfg);
            int n = r / 50; short[] pcm = new short[n]; byte[] bytes = new byte[n * 2];
            // Countdown: the graph already runs, but nothing is kept. One buzz marks the start.
            long skip = (long) delay * r, settle = delay > 0 ? r / 2 : 0, seen = 0; boolean buzzed = delay <= 0;
            long limit = (long) limitSec * r, silent = 0; boolean warned = false, clipWarned = false; int sinceFlush = 0;
            while (running && samples < limit) {
                if (!mic.read(pcm, () -> running)) break;
                int pk = 0; for (short v : pcm) { pk = Math.max(pk, Math.abs((int) v)); live.put(v); }
                level = Mic.level(pk);
                seen += n;
                if (seen <= skip + settle) {
                    countdown = (int) Math.max(seen <= skip ? 1 : 0, Math.ceil((skip - seen) / (double) r));
                    if (!buzzed && seen >= skip) { buzzed = true; buzz(120); }
                    continue;
                }
                countdown = 0;
                if (out == null) { out = new BufferedOutputStream(new FileOutputStream(f), 1 << 16); out.write(Wav.header(r, 0)); }
                for (int i = 0; i < n; i++) { bytes[2 * i] = (byte) pcm[i]; bytes[2 * i + 1] = (byte) (pcm[i] >> 8); }
                out.write(bytes); samples += n;
                if (++sinceFlush >= 50) { out.flush(); sinceFlush = 0; }
                if (pk >= 32000) { clipUntil = System.currentTimeMillis() + 1000; clipped = true; if (!clipWarned) { clipWarned = true; notice = "The microphone is overloading. Press more gently, or try another audio source under SETTINGS."; } }
                if (pk <= 1) { silent += n; if (!warned && silent > 3L * r) { warned = true; notice = "No sound from the microphone. A call or another app may be using it."; } } else silent = 0;
            }
        } catch (Exception e) {
            error = "Recording stopped: " + e.getMessage();
        } finally {
            if (live != null) live.stop(); if (mic != null) mic.close();
            try { if (out != null) { out.close(); Wav.finish(f, r); } } catch (Exception e) { error = "Can't finish the file: " + e.getMessage(); }
            if (samples == 0) f.delete(); else buzz(0, 120, 120, 120);
            running = false; level = 0; countdown = 0;
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf();
        }
    }
}
