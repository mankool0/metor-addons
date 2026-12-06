package com.mankool.addon.highway;

import java.util.function.DoublePredicate;

/** A tick of a steered glide in plain numbers. */
public final class Steer {

    private Steer() {}

    /**
     * The flat step {dx, dz} on the line (ox, oz) + t(ux, uz): at most {@code speed}, up to {@code pull} of it first
     * across to the column {@code offset} right of the line; not past {@code stop} along it (NaN: no stop).
     */
    public static double[] step(double x, double z, double ox, double oz, double ux, double uz,
                                double offset, double speed, double stop, double pull) {
        double t = (x - ox) * ux + (z - oz) * uz;
        // Across is (-uz, ux).
        double off = (z - oz) * ux - (x - ox) * uz - offset;
        double reach = Math.min(pull, speed);
        double across = Math.max(-reach, Math.min(reach, -off));
        double along = Math.sqrt(Math.max(0.0, speed * speed - across * across));
        if (!Double.isNaN(stop)) along = Math.min(along, stop - t);
        along = Math.max(0.0, along);
        return new double[] {ux * along - uz * across, uz * along + ux * across};
    }

    /** Wider than the rounding of a move's axes anywhere inside the world border (an ulp of 30,000,000 is 4e-9). */
    public static final double ORDER_GAP = 1e-6;

    /**
     * The flat move {dx, dz} with its two axes far enough apart that the server sorts them as the client does.
     * Minecraft moves along the longer axis first (x on a tie), and the server works the move out again as the new
     * position less the old one, rounded: on a diagonal a tie can come out the other way there, and the other order is
     * another path, which may run into the side of the road. Only the axis moved second is shortened, so the path is
     * within the one checked.
     */
    public static double[] settle(double dx, double dz) {
        double ax = Math.abs(dx), az = Math.abs(dz);
        if (ax < az) {
            if (az - ax < ORDER_GAP) dx = Math.copySign(Math.max(0.0, az - ORDER_GAP), dx);
        } else if (ax - az < ORDER_GAP) {
            dz = Math.copySign(Math.max(0.0, ax - ORDER_GAP), dz);
        }
        return new double[] {dx, dz};
    }

    /** The longest step up to {@code length} that {@code clear} lets through, to within length / 2^rounds. */
    public static double longest(double length, DoublePredicate clear, int rounds) {
        if (clear.test(length)) return length;
        double lo = 0.0;
        double hi = length;
        for (int i = 0; i < rounds; i++) {
            double mid = (lo + hi) / 2.0;
            if (clear.test(mid)) lo = mid;
            else hi = mid;
        }
        return lo;
    }

    /** The game's yaw for a flat direction: 0 south, 90 west. */
    public static float yaw(double dx, double dz) {
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }
}
