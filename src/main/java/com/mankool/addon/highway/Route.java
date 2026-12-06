package com.mankool.addon.highway;

import java.util.List;

/** A way along the roads: legs flown one after the other, each a straight line down one road. */
public final class Route {

    public static final class Leg {
        public final Road road;
        public final double from, to;
        /** Where the leg starts, the way it goes (a unit vector) and how many blocks long it is. */
        public final double sx, sz, ux, uz, length;

        public Leg(Road road, double from, double to) {
            this.road = road;
            this.from = from;
            this.to = to;
            this.sx = road.x(from);
            this.sz = road.z(from);
            double sign = Math.signum(to - from);
            this.ux = sign * road.hx / road.blocksPerT;
            this.uz = sign * road.hz / road.blocksPerT;
            this.length = Math.abs(to - from) * road.blocksPerT;
        }

        /** Blocks along the leg from its start to (x, z); negative before it. */
        public double along(double x, double z) {
            return (x - sx) * ux + (z - sz) * uz;
        }

        /** Blocks from the leg's line to (x, z), positive to the right. */
        public double across(double x, double z) {
            return (z - sz) * ux - (x - sx) * uz;
        }

        /** The road's t at a point this many blocks along the leg. */
        public double tAt(double along) {
            return from + Math.signum(to - from) * along / road.blocksPerT;
        }

        public double endX() {
            return road.x(to);
        }

        public double endZ() {
            return road.z(to);
        }
    }

    public final List<Leg> legs;
    /** The point of the network the route ends on. */
    public final Network.Spot end;
    public final double blocks;
    /** Blocks of each stretch kind, by {@link Road.Stretch#ordinal()}. */
    public final double[] kinds;

    public Route(List<Leg> legs, Network.Spot end) {
        this.legs = List.copyOf(legs);
        this.end = end;
        double total = 0.0;
        double[] k = new double[Road.Stretch.values().length];
        for (Leg leg : legs) {
            total += leg.length;
            double[] b = leg.road.blocks(leg.from, leg.to);
            for (int i = 0; i < k.length; i++) k[i] += b[i];
        }
        this.blocks = total;
        this.kinds = k;
    }

    public double blocksOf(Road.Stretch kind) {
        return kinds[kind.ordinal()];
    }

    /**
     * Blocks a tick a step down a diagonal gets to at most. Minecraft moves a step one axis and then the other, so a
     * diagonal step is an L whose corner sticks out to the side of the line, and the whole L has to fit in the road.
     */
    static final double DIAGONAL_STEP = 7.0, NARROW_DIAGONAL_STEP = 4.5;
    /** Taking off and landing. */
    static final double LAUNCH_SECONDS = 3.0;

    /** About how long the flight takes at `speed` blocks a tick, take-off to landing. */
    public double seconds(double speed) {
        double ticks = 0.0;
        for (Leg leg : legs) {
            if (leg.road.hx == 0.0 || leg.road.hz == 0.0) {
                ticks += leg.length / speed;
                continue;
            }
            double narrow = leg.road.blocks(leg.from, leg.to)[Road.Stretch.NARROW.ordinal()];
            ticks += narrow / Math.min(speed, NARROW_DIAGONAL_STEP)
                + Math.max(0.0, leg.length - narrow) / Math.min(speed, DIAGONAL_STEP);
        }
        return LAUNCH_SECONDS + ticks / 20.0;
    }

    /** Blocks left from (x, z), on leg `index` of this route. */
    public double left(int index, double x, double z) {
        if (index >= legs.size()) return 0.0;
        Leg leg = legs.get(index);
        double left = Math.max(0.0, leg.length - leg.along(x, z));
        for (int i = index + 1; i < legs.size(); i++) left += legs.get(i).length;
        return left;
    }
}
