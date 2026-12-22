package pl.heartsounds;

/** Filter settings. lo of 0 means Raw: no band-pass and no noise reduction. */
final class Cfg {
    final double lo, hi, hum, floor;
    /** Playback and listening files use BeatFilter when the beats are found. The live graph and the CSV use the ordinary noise reduction. */
    final boolean beat;
    Cfg(double lo, double hi, double hum, double floor) { this(lo, hi, hum, floor, false); }
    Cfg(double lo, double hi, double hum, double floor, boolean beat) { this.lo = lo; this.hi = hi; this.hum = hum; this.floor = floor; this.beat = beat; }
    boolean raw() { return lo <= 0; }
    String tag() { return raw() ? "raw" : "heart" + Math.round(lo) + "-" + Math.round(hi); }
}
