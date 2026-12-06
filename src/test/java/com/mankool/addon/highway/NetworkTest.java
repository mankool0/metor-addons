package com.mankool.addon.highway;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkTest {

    private static Network net;

    @BeforeAll
    static void load() throws Exception {
        List<Network> all = Network.load();
        assertFalse(all.isEmpty());
        net = all.get(0);
    }

    private static Road road(String id) {
        for (Road r : net.roads) {
            if (r.id.equals(id)) return r;
        }
        throw new AssertionError("no road " + id);
    }

    private static List<String> ids(Route r) {
        List<String> out = new ArrayList<>();
        for (Route.Leg l : r.legs) out.add(l.road.id);
        return out;
    }

    private static Route route(double fromX, double fromZ, double toX, double toZ) {
        Network.Spot here = net.onRoad(fromX, fromZ);
        assertNotNull(here, "not on a road: " + fromX + ", " + fromZ);
        Route r = net.route(here, net.nearest(toX, toZ), null);
        assertNotNull(r);
        return r;
    }

    private static void takes(Route r, double speed, double flown) {
        double guess = r.seconds(speed);
        // Within a fifth: the map does not know how wide every dug tunnel is, so a diagonal one can be slower.
        assertTrue(Math.abs(guess - flown) <= 0.2 * flown, "guessed " + guess + " s at speed " + speed + ", flown in " + flown);
    }

    @Test
    void howLongAFlightTakesIsCloseToHowLongItTook() {
        // Seconds from take-off to landing, flown in game.
        Route diamonds = route(2000.5, -0.5, 0, 8000);
        takes(diamonds, 3.0, 147.8);
        takes(diamonds, 10.0, 55.9);
        Route diagonal = route(-3000.5, -0.5, -9000, -9000);
        takes(diagonal, 3.0, 191.9);
        takes(diagonal, 10.0, 77.5);
        Route straight = route(1000.5, -0.5, 4000, 0);
        takes(straight, 3.0, 50.5);
        Route narrow = route(-3293999.5, 3293999.5, -3295500, 3295499);
        takes(narrow, 3.0, 36.0);
        takes(narrow, 10.0, 25.4);
    }

    @Test
    void theSnapshotIsTheNetherNetworkWithoutClearingLanes() {
        assertEquals("minecraft:the_nether", net.dimension);
        assertTrue(net.roads.size() > 100, "roads: " + net.roads.size());
        for (Road r : net.roads) assertFalse(r.id.startsWith("exc_"), r.id);
        assertTrue(net.junctions() > net.roads.size(), "junctions: " + net.junctions());
    }

    @Test
    void everyRoadReachesEveryOther() {
        Road hub = road("axis_px");
        Network.Spot to = new Network.Spot(hub, net.roads.indexOf(hub), 50_000, 0.0);
        List<String> cut = new ArrayList<>();
        for (int i = 0; i < net.roads.size(); i++) {
            Road r = net.roads.get(i);
            Network.Spot from = new Network.Spot(r, i, (r.t0 + r.t1) / 2.0, 0.0);
            if (net.route(from, to, null) == null) cut.add(r.id);
        }
        assertTrue(cut.isEmpty(), "cut off: " + cut);
    }

    @Test
    void anAngledRoadHeadsAlongItsPattern() {
        double[] h = Road.heading(1, -1, "XXXZXXZXXZ");
        assertEquals(0.7, h[0], 1e-9);
        assertEquals(-0.3, h[1], 1e-9);
        assertEquals(1, Road.heading(1, 0, null)[0], 1e-9);
    }

    @Test
    void aPointInTheCorridorIsOnTheRoad() {
        Network.Spot s = net.onRoad(100_000.3, 1.2);
        assertNotNull(s);
        assertEquals("axis_px", s.road().id);
        assertEquals(100_000.3, s.x(), 1e-6);
        assertEquals(-0.5, s.z(), 1e-6);
        assertNull(net.onRoad(100_000, 40));
    }

    @Test
    void outAnAxisThenRoundARing() {
        Network.Spot from = net.onRoad(100_000, -0.5);
        Network.Spot to = net.nearest(50_000, 30_000);
        assertEquals("ring50000_xmax", to.road().id);
        Route r = net.route(from, to, null);
        assertNotNull(r);
        // Back down the axis and up the ring is 80,000; a star spur across is shorter.
        assertTrue(r.blocks < 80_000, "blocks: " + r.blocks);
        assertEquals("axis_px", r.legs.get(0).road.id);
        assertEquals(-1.0, r.legs.get(0).ux, 1e-9);
        assertEquals("ring50000_xmax", r.legs.get(r.legs.size() - 1).road.id);
        assertConnected(r, from);
    }

    @Test
    void roundARingCorner() {
        // Close to the corner, where no diamond is shorter.
        Network.Spot from = net.onRoad(5000, 5999.5);
        Network.Spot to = net.onRoad(5999.5, 5000);
        Route r = net.route(from, to, null);
        assertNotNull(r);
        assertEquals(List.of("ring6000_zmax", "ring6000_xmax"), ids(r));
        assertEquals(999.5 + 999.5, r.blocks, 3.0);
        assertConnected(r, from);
    }

    @Test
    void aDiamondCutsACorner() {
        Network.Spot from = net.onRoad(0, 4999.5);
        Network.Spot to = net.onRoad(4999.5, 1000);
        Route r = net.route(from, to, null);
        assertNotNull(r);
        assertTrue(ids(r).contains("diamond5000_pxpz"), String.join(",", ids(r)));
        assertEquals(5000 * Math.sqrt(2) + 1000, r.blocks, 10.0);
        assertConnected(r, from);
    }

    /** Each leg starts within a junction of where the one before it ended. */
    private static void assertConnected(Route r, Network.Spot from) {
        assertEquals(from.x(), r.legs.get(0).sx, 1e-6);
        assertEquals(from.z(), r.legs.get(0).sz, 1e-6);
        for (int i = 1; i < r.legs.size(); i++) {
            Route.Leg a = r.legs.get(i - 1), b = r.legs.get(i);
            double gap = Math.hypot(a.endX() - b.sx, a.endZ() - b.sz);
            assertTrue(gap <= 2 * Network.MERGE_BLOCKS, a.road.id + " > " + b.road.id + " gap " + gap);
        }
        Route.Leg last = r.legs.get(r.legs.size() - 1);
        assertEquals(r.end.x(), last.endX(), 1e-6);
        assertEquals(r.end.z(), last.endZ(), 1e-6);
    }

    @Test
    void outOfSpawnOntoTheRadialBeyond() {
        Network.Spot from = net.onRoad(100, -0.5);
        Network.Spot to = net.onRoad(5000, -0.5);
        Route r = net.route(from, to, null);
        assertNotNull(r);
        assertEquals(List.of("axis_px_spawn", "axis_px"), ids(r));
        assertEquals(4900, r.blocks, 3.0);
    }

    @Test
    void downOneRoadIsOneLeg() {
        Network.Spot from = net.onRoad(10_000, -0.5);
        Network.Spot to = net.onRoad(90_000, -0.5);
        Route r = net.route(from, to, null);
        assertEquals(List.of("axis_px"), ids(r));
        assertEquals(80_000, r.blocks, 1e-6);
        assertEquals(80_000, r.left(0, 10_000, -0.5), 1e-6);
        assertEquals(30_000, r.left(0, 60_000, 3.0), 1e-6);
    }

    @Test
    void aDiagonalCountsItsBlocks() {
        Road d = road("diag_px_pz");
        Network.Spot from = net.onRoad(d.x(10_000), d.z(10_000));
        Network.Spot to = net.onRoad(d.x(20_000), d.z(20_000));
        Route r = net.route(from, to, null);
        assertEquals(10_000 * Math.sqrt(2), r.blocks, 1e-3);
    }

    @Test
    void aClosedStretchIsGoneRound() {
        Network.Spot from = net.onRoad(5000, 5999.5);
        Network.Spot to = net.onRoad(5999.5, 5000);
        Route open = net.route(from, to, null);
        // Closed a little way down the first leg, the way it goes: as a flight blocked there closes it.
        Route.Leg first = open.legs.get(0);
        int i = net.roads.indexOf(first.road);
        double t = first.tAt(100.0), span = 8.0 / first.road.blocksPerT;
        double lo = Math.min(t, first.tAt(108.0)), hi = lo + span;
        Route r = net.route(from, to, List.of(new Network.Closed(i, lo, hi)));
        assertNotNull(r);
        assertTrue(r.blocks > open.blocks, "blocks: " + r.blocks + " against " + open.blocks);
        for (Route.Leg l : r.legs) {
            if (l.road != first.road) continue;
            double a = Math.min(l.from, l.to), b = Math.max(l.from, l.to);
            assertTrue(b <= lo || a >= hi, "flies the closed stretch: " + a + ".." + b);
        }
        assertConnected(r, from);
        // Starting right at the blockage, facing it, it turns back.
        Network.Spot at = new Network.Spot(first.road, i, first.tAt(100.0), 0.0);
        Route back = net.route(at, to, List.of(new Network.Closed(i, lo, hi)));
        assertNotNull(back);
        assertEquals(-first.ux, back.legs.get(0).ux, 1e-9);
        assertEquals(-first.uz, back.legs.get(0).uz, 1e-9);
    }

    @Test
    void stretchesAreReadAndWeighed() {
        String doc = """
            {"format":1,"networks":[{"server":"s","dimension":"d","roads":[
              {"id":"a","cx":0,"cz":0,"dx":1,"dz":0,"width":6,"t0":0,"t1":100,
               "runs":[[0,40,"o"],[40,50,"n"],[50,100,"b"]]}]}]}
            """;
        Network n = Network.parse(new StringReader(doc)).get(0);
        Road a = n.roads.get(0);
        assertEquals(Road.Stretch.OPEN, a.at(10));
        assertEquals(Road.Stretch.NARROW, a.at(40));
        assertEquals(Road.Stretch.BLOCKED, a.at(99.9));
        assertEquals(Road.Stretch.UNSEEN, a.at(150));
        assertEquals(40 * 1.0 + 10 * 3.0 + 50 * 12.0, a.cost(0, 100), 1e-9);
        assertEquals(a.cost(0, 100), a.cost(100, 0), 1e-9);
    }
}
