package pl.heartsounds;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.FrameLayout;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQ_PERM = 1;
    private static final int BG = Color.rgb(27, 36, 48);
    private WebView web;
    private volatile int source = MediaRecorder.AudioSource.UNPROCESSED, device = 0, durSec = 30;
    private volatile double shiftHz = 250;
    private volatile Cfg cfg = new Cfg(20, 200, 0, 0.2, true);
    private boolean pending;
    private volatile Thread player;
    private volatile boolean playStop, busy, rendering;
    private volatile String playName, notice;
    private volatile double playPos, playDur, seekTo = -1;
    private final java.util.concurrent.ConcurrentLinkedQueue<String> analysis = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private volatile Listener listener; private volatile boolean visible, asked; private volatile long recAsked;
    private volatile float listenLevel; private volatile long listenClip; private volatile String listenInfo = "";

    static String micName(AudioDeviceInfo d) {
        int t = d.getType(); String kind;
        if (t == AudioDeviceInfo.TYPE_BUILTIN_MIC) kind = "Phone microphone";
        else if (t == AudioDeviceInfo.TYPE_USB_DEVICE || t == AudioDeviceInfo.TYPE_USB_HEADSET) kind = "USB";
        else if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET) kind = "Wired headset";
        else return null;
        String addr = d.getAddress() == null ? "" : d.getAddress();
        return kind + (addr.isEmpty() ? "" : " (" + addr + ")") + " #" + d.getId();
    }

    static File dir(Context c) { File d = new File(c.getExternalFilesDir(null), "recordings"); d.mkdirs(); return d; }
    private static String jq(String s) { return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""; }
    private File named(String name) { return new File(dir(this), new File(name).getName()); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        web = new WebView(this);
        web.setBackgroundColor(BG);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setBlockNetworkLoads(true);
        web.addJavascriptInterface(new Bridge(), "Android");
        // A WebView ignores its own padding, so the system-bar insets go on a parent layout.
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((View v, WindowInsets i) -> {
                android.graphics.Insets p = i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
                v.setPadding(p.left, p.top, p.right, p.bottom);
                return WindowInsets.CONSUMED;
            });
        } else root.setFitsSystemWindows(true);
        setContentView(root);
        web.loadUrl("file:///android_asset/index.html");
    }

    /** Runs the microphone for the graph and the heartbeat search only. Nothing is saved. Stops when the app leaves the screen. */
    private final class Listener extends Thread {
        volatile boolean on = true; private final int src = source, dev = device; private final Cfg c = cfg;
        Listener() { super("listen"); }
        @Override public void run() {
            Mic mic = null; Live live = null;
            try {
                mic = new Mic(MainActivity.this, src, dev); listenInfo = mic.info; live = new Live(mic.rate, c); short[] pcm = new short[mic.rate / 50];
                while (mic.read(pcm, () -> on)) {
                    int pk = 0; for (short v : pcm) { pk = Math.max(pk, Math.abs((int) v)); live.put(v); }
                    listenLevel = Mic.level(pk); if (pk >= 32000) listenClip = System.currentTimeMillis() + 1000;
                }
            } catch (Exception e) {
                if (on) { notice = "Can't listen: " + e.getMessage(); try { sleep(3000); } catch (InterruptedException ignored) {} } // then the screen asks again
            } finally {
                if (live != null) live.stop(); if (mic != null) mic.close(); listenLevel = 0;
                synchronized (MainActivity.this) { if (listener == this) listener = null; }
            }
        }
    }
    private void stopListening() {
        Listener l; synchronized (this) { l = listener; listener = null; }
        if (l == null) return;
        l.on = false; l.interrupt(); try { l.join(1500); } catch (InterruptedException ignored) {}
    }
    @Override protected void onResume() { super.onResume(); visible = true; }
    @Override protected void onPause() { visible = false; stopListening(); super.onPause(); }

    private void startRecording() {
        recAsked = System.currentTimeMillis(); stopListening(); stopPlayback();
        String stamp = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(new Date());
        Cfg c = cfg;
        Intent i = new Intent(this, RecService.class).putExtra("source", source).putExtra("device", device).putExtra("dur", durSec).putExtra("delay", 3)
                .putExtra("lo", c.lo).putExtra("hi", c.hi).putExtra("hum", c.hum).putExtra("floor", c.floor).putExtra("path", new File(dir(this), stamp + ".wav").getPath());
        try { startForegroundService(i); } catch (Exception e) { notice = "Can't start recording: " + e.getMessage(); }
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code != REQ_PERM) return;
        for (int k = 0; k < perms.length; k++) {
            if (Manifest.permission.RECORD_AUDIO.equals(perms[k]) && res[k] != PackageManager.PERMISSION_GRANTED) {
                notice = "Listening and recording need the microphone. Allow it in Android Settings > Apps > Heart Sounds > Permissions.";
                pending = false; return;
            }
        }
        if (pending) { pending = false; startRecording(); }
    }

    private void stopPlayback() {
        playStop = true; Thread t = player;
        if (t != null) { try { t.join(1500); } catch (InterruptedException ignored) {} }
        player = null;
    }

    /** Plays a recording through the current filter. The filtered copy is made first, then streamed, and the waveform follows it. */
    private void play(String name) {
        stopPlayback();
        if (RecService.running) return;
        stopListening();
        final File f = named(name), tmp = new File(getCacheDir(), "play.wav"); final Cfg c = cfg; final double shift = shiftHz;
        playStop = false; playName = name; playPos = 0; playDur = 0; seekTo = -1;
        player = new Thread(() -> {
            AudioTrack tr = null;
            try {
                rendering = true; try { Render.wav(f, tmp, c, shift); } finally { rendering = false; }
                try (RandomAccessFile in = new RandomAccessFile(tmp, "r")) {
                    int rate = Wav.rate(tmp); long total = Wav.samples(tmp);
                    if (rate < 0 || total == 0) throw new IllegalStateException("the recording is empty");
                    playDur = total / (double) rate;
                    int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    tr = new AudioTrack.Builder()
                            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                            .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                            .setBufferSizeInBytes(Math.max(min, rate / 5 * 2)).setTransferMode(AudioTrack.MODE_STREAM).build();
                    tr.play();
                    Scope.reset(Math.max(1, rate / 100)); Envelope env = new Envelope(rate);
                    int n = rate / 20; byte[] b = new byte[n * 2]; short[] pcm = new short[n]; long pos = 0;
                    in.seek(Wav.HEADER);
                    while (!playStop) {
                        double s = seekTo; if (s >= 0) { seekTo = -1; pos = (long) (s * total); in.seek(Wav.HEADER + 2 * pos); }
                        int got = in.read(b); if (got < 2) break;
                        int k = got / 2;
                        for (int i = 0; i < k; i++) { pcm[i] = (short) ((b[2 * i] & 255) | (b[2 * i + 1] << 8)); Scope.push(pcm[i], env.put(pcm[i])); }
                        tr.write(pcm, 0, k);
                        pos += k; playPos = pos / (double) rate;
                    }
                    if (!playStop) { tr.stop(); Thread.sleep(300); } // let the last buffer play out
                }
            } catch (Exception e) {
                notice = "Can't play: " + e.getMessage();
            } finally {
                if (tr != null) { try { tr.pause(); tr.flush(); } catch (Exception ignored) {} tr.release(); }
                if (Thread.currentThread() == player) { player = null; playName = null; }
            }
        }, "play");
        player.start();
    }

    private void toDownloads(String display, String mime, File src) throws Exception {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, display);
        v.put(MediaStore.Downloads.MIME_TYPE, mime);
        v.put(MediaStore.Downloads.RELATIVE_PATH, "Download/HeartSounds");
        ContentResolver r = getContentResolver();
        Uri u = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (u == null) throw new IllegalStateException("Android refused to create the file");
        try (OutputStream o = r.openOutputStream(u); InputStream in = new FileInputStream(src)) {
            byte[] buf = new byte[1 << 16]; int k;
            while ((k = in.read(buf)) > 0) o.write(buf, 0, k);
        }
    }
    private interface Job { void run(File tmp) throws Exception; }
    /** Makes an export in a temporary file, then copies it to Download/HeartSounds. */
    private void export(String display, String mime, Job job) {
        work("Save failed", none -> {
            File tmp = new File(getCacheDir(), "export.tmp");
            try { job.run(tmp); toDownloads(display, mime, tmp); notice = "Saved to Download/HeartSounds: " + display; } finally { tmp.delete(); }
        });
    }

    private File shareDir() { File d = new File(getCacheDir(), "share"); d.mkdirs(); return d; }
    /** One recording at a time; the lambda runs off the main thread. */
    private void work(String what, Job job) {
        if (busy) { notice = "Still working on the last request."; return; }
        busy = true;
        new Thread(() -> { try { job.run(null); } catch (Throwable e) { notice = what + ": " + (e.getMessage() == null ? e.toString() : e.getMessage()); } finally { busy = false; } }, "work").start();
    }
    /** Shares the picture of one recording, a PNG made by the screen, alone or together with its MP3. */
    private void sendPicture(String name, byte[] png) {
        work("Can't send", tmp -> { ArrayList<Uri> u = new ArrayList<>(); u.add(picture(name, png)); share(u, "image/png", null, "Send picture"); });
    }
    private Uri picture(String name, byte[] png) throws java.io.IOException {
        File f = new File(shareDir(), Render.base(new File(name).getName()) + ".png"); try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { o.write(png); } return uri("share", f.getName());
    }
    /** Makes an MP3 of each recording with the current filter and pitch, then opens the share sheet. One recording with a measured rate gets it in the message. */
    private void sendMp3(String[] names, byte[] png) {
        final Cfg c = cfg; final double shift = shiftHz;
        work("Can't send", tmp -> {
            File[] old = shareDir().listFiles(); // the receiving app may still be reading a recent one
            if (old != null) for (File f : old) if (f.lastModified() < System.currentTimeMillis() - 3600_000L) f.delete();
            ArrayList<Uri> uris = new ArrayList<>();
            for (String n : names) { File out = new File(shareDir(), Render.base(n) + ".mp3"); Render.mp3(named(n), out, c, shift, Render.base(n)); uris.add(uri("share", out.getName())); }
            if (png != null) uris.add(0, picture(names[0], png));
            String text = null;
            if (names.length == 1) { int[] fs = {0}; Analysis a = Analysis.run(Render.plain(named(names[0]), fs), fs[0]); if (a.reliable) text = "My heartbeat: " + Math.round(a.rate) + " beats per minute."; }
            share(uris, png == null ? "audio/mpeg" : "*/*", text, names.length == 1 ? "Send heartbeat" : "Send " + names.length + " heartbeats");
        });
    }
    private static Uri uri(String kind, String name) { return new Uri.Builder().scheme("content").authority("pl.heartsounds.files").appendPath(kind).appendPath(name).build(); }
    private void share(ArrayList<Uri> uris, String type, String text, String title) {
        Intent i = new Intent(uris.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE).setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (uris.size() == 1) i.putExtra(Intent.EXTRA_STREAM, uris.get(0)); else i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        if (text != null) i.putExtra(Intent.EXTRA_TEXT, text);
        ClipData clip = ClipData.newRawUri("", uris.get(0)); for (int k = 1; k < uris.size(); k++) clip.addItem(new ClipData.Item(uris.get(k))); i.setClipData(clip); // passes the read permission on
        runOnUiThread(() -> { try { startActivity(Intent.createChooser(i, title)); } catch (Exception e) { notice = "Can't share: " + e.getMessage(); } });
    }

    class Bridge {
        @JavascriptInterface public String status() {
            String n = notice; notice = null;
            String err = RecService.error; RecService.error = null;
            String rn = RecService.notice; RecService.notice = null;
            String msg = err != null ? err : (rn != null ? rn : n);
            boolean rec = RecService.running, lis = listener != null; long now = System.currentTimeMillis();
            return "{\"rec\":" + rec + ",\"count\":" + RecService.countdown + ",\"secs\":" + (rec ? RecService.samples / (double) RecService.rate : 0) + ",\"limit\":" + RecService.limitSec
                    + ",\"listen\":" + lis + ",\"level\":" + (rec ? RecService.level : listenLevel) + ",\"clip\":" + (now < (rec ? RecService.clipUntil : listenClip)) + ",\"rate\":" + Live.rate + ",\"marks\":[" + Live.marks + "]"
                    + ",\"info\":" + jq(rec ? RecService.info : lis ? listenInfo : "") + ",\"busy\":" + (busy || rendering)
                    + ",\"play\":" + (playName == null ? "null" : jq(playName)) + ",\"pos\":" + playPos + ",\"dur\":" + playDur
                    + ",\"msg\":" + (msg == null ? "null" : jq(msg)) + "}";
        }
        @JavascriptInterface public String wave(double since) { return Scope.since((long) since); }
        @JavascriptInterface public String list() {
            File[] fs = dir(MainActivity.this).listFiles();
            if (fs == null) return "[]";
            Arrays.sort(fs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            StringBuilder s = new StringBuilder("[");
            for (File f : fs) {
                if (RecService.running && f.getPath().equals(RecService.file)) continue;
                int rate = Wav.rate(f); if (rate < 0) continue;
                if (s.length() > 1) s.append(',');
                s.append("{\"name\":").append(jq(f.getName())).append(",\"rate\":").append(rate).append(",\"secs\":").append(Wav.samples(f) / (double) rate)
                        .append(",\"bytes\":").append(f.length()).append('}');
            }
            return s.append(']').toString();
        }
        @JavascriptInterface public void startRec() {
            runOnUiThread(() -> {
                boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
                boolean nt = Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
                if (mic && (nt || getSharedPreferences("p", 0).getBoolean("asked", false))) { startRecording(); return; }
                pending = true;
                getSharedPreferences("p", 0).edit().putBoolean("asked", true).apply();
                requestPermissions(Build.VERSION.SDK_INT >= 33 ? new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS} : new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERM);
            });
        }
        /** Called by the screen whenever nothing is recorded or played. Asks for the microphone once; after a refusal only REC asks again. */
        @JavascriptInterface public void listen() {
            runOnUiThread(() -> {
                if (!visible || RecService.running || player != null || listener != null || System.currentTimeMillis() < recAsked + 2000) return; // the recording service takes a moment to start
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    if (!asked) { asked = true; requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_PERM); }
                    return;
                }
                synchronized (MainActivity.this) { listener = new Listener(); listener.start(); }
            });
        }
        @JavascriptInterface public void stopRec() { RecService.running = false; }
        @JavascriptInterface public boolean unprocessed() { return Mic.unprocessedSupported(MainActivity.this); }
        @JavascriptInterface public String microphones() {
            StringBuilder s = new StringBuilder("[");
            for (AudioDeviceInfo d : getSystemService(AudioManager.class).getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                String nm = micName(d); if (nm == null) continue;
                if (s.length() > 1) s.append(',');
                s.append("{\"id\":").append(d.getId()).append(",\"name\":").append(jq(nm)).append('}');
            }
            return s.append(']').toString();
        }
        @JavascriptInterface public void config(int src, int dev, double lo, double hi, double hum, double floor, int dur, double shift) {
            boolean same = src == source && dev == device && lo == cfg.lo && hi == cfg.hi && hum == cfg.hum && Math.abs(floor) == cfg.floor;
            shiftHz = shift; source = src; device = dev; durSec = dur; cfg = new Cfg(lo, hi, hum, Math.abs(floor), floor < 0); // below zero: beat-locked
            if (!same) runOnUiThread(MainActivity.this::stopListening); // the screen starts it again with the new settings
        }
        /** Keeps the screen on while recording, so the timed recording can be watched. */
        @JavascriptInterface public void keepOn(boolean on) {
            runOnUiThread(() -> { if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); });
        }
        @JavascriptInterface public void play(String name) { runOnUiThread(() -> MainActivity.this.play(name)); }
        @JavascriptInterface public void stopPlay() { runOnUiThread(MainActivity.this::stopPlayback); }
        @JavascriptInterface public void seek(double fraction) { seekTo = Math.max(0, Math.min(0.999, fraction)); }
        /** Names come one per line. Returns how many files could not be deleted. */
        @JavascriptInterface public int remove(String names) {
            int left = 0;
            for (String n : names.split("\n")) { if (n.equals(playName)) { playStop = true; } if (!named(n).delete()) left++; }
            return left;
        }
        @JavascriptInterface public boolean rename(String name, String to) {
            String clean = to.trim().replaceAll("[^\\p{L}\\p{N} _.-]", "_");
            if (clean.isEmpty()) return false;
            if (!clean.endsWith(".wav")) clean += ".wav";
            File dst = named(clean);
            return !dst.exists() && named(name).renameTo(dst);
        }
        /** Names come one per line. */
        @JavascriptInterface public void send(String names) { sendMp3(names.split("\n"), null); }
        /** png is base64. With mp3 the picture and the sound go together, otherwise only the picture. */
        @JavascriptInterface public void sendPicture(String name, String png, boolean mp3) {
            byte[] b = android.util.Base64.decode(png, android.util.Base64.DEFAULT); if (mp3) sendMp3(new String[]{name}, b); else MainActivity.this.sendPicture(name, b);
        }
        @JavascriptInterface public void saveMp3(String name) {
            final Cfg c = cfg; final double shift = shiftHz; export(Render.base(name) + ".mp3", "audio/mpeg", tmp -> Render.mp3(named(name), tmp, c, shift, Render.base(name)));
        }
        @JavascriptInterface public void shareRaw(String name) { ArrayList<Uri> u = new ArrayList<>(); u.add(uri("raw", new File(name).getName())); share(u, "audio/wav", null, "Share raw recording"); }
        @JavascriptInterface public void saveRaw(String name) {
            new Thread(() -> {
                try { toDownloads(name, "audio/wav", named(name)); notice = "Saved to Download/HeartSounds: " + name; }
                catch (Exception e) { notice = "Save failed: " + e.getMessage(); }
            }).start();
        }
        @JavascriptInterface public void saveFiltered(String name) {
            final Cfg c = cfg; if (c.raw()) { notice = "Choose Heart sounds or Wide first. Raw is saved with SAVE RAW WAV."; return; }
            export(Render.base(name) + "_" + c.tag() + ".wav", "audio/wav", tmp -> Render.wav(named(name), tmp, c, 0));
        }
        /** Finds the beats in a recording and measures them. The result is read with analysis(). */
        @JavascriptInterface public void analyse(String name) {
            new Thread(() -> {
                try { int[] fs = {0}; float[] x = Render.plain(named(name), fs); Analysis a = Analysis.run(x, fs[0]); analysis.add("{\"name\":" + jq(name) + ",\"a\":" + a.json() + ",\"x\":" + Stats.run(a, x, fs[0]).json() + "}"); }
                catch (Throwable e) { notice = "Can't measure: " + e.getMessage(); analysis.add("{\"name\":" + jq(name) + ",\"a\":null}"); }
            }, "analyse").start();
        }
        @JavascriptInterface public String analysis() { String a = analysis.poll(); return a == null ? "null" : a; }
        @JavascriptInterface public void saveCsv(String name) {
            final Cfg c = cfg; if (c.raw()) { notice = "Choose Heart sounds or Wide first. The CSV holds the filtered signal."; return; }
            export(Render.base(name) + "_" + c.tag() + ".csv", "text/csv", tmp -> Render.csv(named(name), tmp, c));
        }
    }

    @Override protected void onDestroy() { stopListening(); stopPlayback(); web.destroy(); super.onDestroy(); }
}
