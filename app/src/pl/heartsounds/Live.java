package pl.heartsounds;

/**
 * What the microphone hears right now, while listening or recording: feeds the graph and, once a second, looks for
 * a heartbeat in the last 10 seconds with the same analysis that measures a saved recording.
 */
final class Live {
    static final int SECONDS = 10;
    /** Beats per minute, or 0 while no heartbeat is found. */
    static volatile double rate;
    /** Graph positions of the first and second heart sounds in the last 10 seconds, for since() of Scope. */
    static volatile String marks = "[],[]";

    private final HeartChain chain; private final Envelope env; private final float[] ring; private long n; private volatile boolean on = true;
    private final double fs; private final int per, late;

    Live(int inRate, Cfg c) {
        chain = new HeartChain(inRate, c); fs = chain.fs; env = new Envelope(fs); ring = new float[(int) (SECONDS * fs)]; per = (int) Math.round(fs / 100);
        late = c.raw() || c.floor >= 1 ? 0 : PcgDenoiser.N; // noise reduction delays the graph by this many samples
        Scope.reset(per); rate = 0; marks = "[],[]";
        Thread t = new Thread(() -> { while (on) { try { Thread.sleep(1000); } catch (InterruptedException e) { return; } if (on) detect(); } }, "detect"); t.setPriority(Thread.MIN_PRIORITY); t.start();
    }
    void put(short v) {
        if (!chain.put(v)) return;
        Scope.push(chain.out, env.put(chain.out));
        synchronized (ring) { ring[(int) (n++ % ring.length)] = (float) chain.plain; }
    }
    void detect() {
        float[] x; long end;
        synchronized (ring) { end = n; int k = (int) Math.min(n, ring.length); x = new float[k]; for (int i = 0; i < k; i++) x[i] = ring[(int) ((n - k + i) % ring.length)]; }
        Analysis a = Analysis.run(x, fs); if (!on) return;
        rate = a.reliable ? a.rate : 0;
        marks = a.reliable ? at(a.s1, end - x.length) + "," + at(a.s2, end - x.length) : "[],[]";
    }
    private String at(double[] t, long start) {
        StringBuilder s = new StringBuilder("["); for (double v : t) { if (s.length() > 1) s.append(','); s.append(Math.round((start + v * fs + late) / per)); } return s.append(']').toString();
    }
    void stop() { on = false; rate = 0; marks = "[],[]"; }
}
