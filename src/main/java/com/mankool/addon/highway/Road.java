package com.mankool.addon.highway;

/**
 * One road of the network: a centre line from {@code t0} to {@code t1}, and what each stretch of it is.
 *
 * <p>A road's point at {@code t} is {@code (cx, cz) + t * (hx, hz)}. On a straight or 45 degree road the heading is
 * the road's direction; on an angled one it is the slice pattern's mean heading, which stays within a block of the
 * staircase the corridor is built on.
 */
public final class Road {

    public enum Stretch {
        /** Dug or paved end to end. */
        OPEN('o', 1.0),
        /** Nothing observed, or a range nobody models (the spawn plaza). Usually open. */
        UNSEEN('u', 1.25),
        /** A tunnel a player can get through, not the whole corridor. */
        NARROW('n', 3.0),
        /** Work outstanding: some of the corridor still stands. */
        BLOCKED('b', 12.0);

        public final char code;
        /** What a block of it costs a route, against a block of open road. */
        public final double weight;

        Stretch(char code, double weight) {
            this.code = code;
            this.weight = weight;
        }

        static Stretch of(char code) {
            for (Stretch s : values()) {
                if (s.code == code) return s;
            }
            return UNSEEN;
        }
    }

    public final String id;
    public final double cx, cz;
    public final double hx, hz;
    /** Blocks of travel per unit of t. */
    public final double blocksPerT;
    /** Half the corridor's thickness across the road, rails included. */
    public final double halfWidth;
    public final double t0, t1;

    private final double[] runStart, runEnd;
    private final Stretch[] runKind;

    public Road(String id, double cx, double cz, int dx, int dz, String pattern, int width, double t0, double t1,
                double[] runStart, double[] runEnd, Stretch[] runKind) {
        this.id = id;
        this.cx = cx;
        this.cz = cz;
        double[] h = heading(dx, dz, pattern);
        this.hx = h[0];
        this.hz = h[1];
        this.blocksPerT = Math.hypot(hx, hz);
        // The width is counted along an axis: across a diagonal it is that over the direction's length.
        this.halfWidth = width / Math.hypot(dx, dz) / 2.0;
        this.t0 = t0;
        this.t1 = t1;
        this.runStart = runStart;
        this.runEnd = runEnd;
        this.runKind = runKind;
    }

    /** A pattern's heading per slice: its X and Z steps over its length, signed by the direction. */
    static double[] heading(int dx, int dz, String pattern) {
        if (pattern == null || pattern.isEmpty()) return new double[] {dx, dz};
        int nx = 0, nz = 0;
        for (char c : pattern.toUpperCase().toCharArray()) {
            if (c == 'X') nx++;
            else if (c == 'Z') nz++;
        }
        int n = nx + nz;
        if (n == 0 || nx == 0 || nz == 0 || nx == nz) return new double[] {dx, dz};
        return new double[] {dx * (double) nx / n, dz * (double) nz / n};
    }

    public double x(double t) {
        return cx + hx * t;
    }

    public double z(double t) {
        return cz + hz * t;
    }

    /** The t of the centre-line point nearest (x, z), not clamped to the road. */
    public double tOf(double x, double z) {
        return ((x - cx) * hx + (z - cz) * hz) / (blocksPerT * blocksPerT);
    }

    /** Blocks from the centre line to (x, z), positive to the right of the heading. */
    public double across(double x, double z) {
        return ((z - cz) * hx - (x - cx) * hz) / blocksPerT;
    }

    public double clamp(double t) {
        return Math.max(t0, Math.min(t1, t));
    }

    /** What the road is at t. */
    public Stretch at(double t) {
        int lo = 0, hi = runStart.length - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (t < runStart[mid]) hi = mid - 1;
            else if (t >= runEnd[mid]) lo = mid + 1;
            else return runKind[mid];
        }
        return Stretch.UNSEEN;
    }

    /** Blocks of each stretch kind between a and b, by {@link Stretch#ordinal()}. */
    public double[] blocks(double a, double b) {
        double lo = Math.min(a, b), hi = Math.max(a, b);
        double[] out = new double[Stretch.values().length];
        double covered = 0.0;
        for (int i = 0; i < runStart.length; i++) {
            double s = Math.max(lo, runStart[i]), e = Math.min(hi, runEnd[i]);
            if (e > s) {
                out[runKind[i].ordinal()] += (e - s) * blocksPerT;
                covered += e - s;
            }
        }
        // Past the runs (a little over either end at a junction): unseen.
        out[Stretch.UNSEEN.ordinal()] += Math.max(0.0, (hi - lo) - covered) * blocksPerT;
        return out;
    }

    /** What flying from a to b costs a route. */
    public double cost(double a, double b) {
        double[] blocks = blocks(a, b);
        double c = 0.0;
        for (Stretch s : Stretch.values()) c += blocks[s.ordinal()] * s.weight;
        return c;
    }

    @Override
    public String toString() {
        return id;
    }
}
