package com.mankool.addon.highway;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * The highways of one server's dimension and the junctions between them, for {@link #route}.
 *
 * <p>A junction is wherever two centre lines cross within both roads (a little past either end, so a ring's corner
 * meets the next side), or where a road ends inside another's corridor (a radial out of spawn running on into the
 * one beyond it). Junctions closer than {@link #MERGE_BLOCKS} are one: a ring corner is where two sides and a
 * diagonal meet.
 */
public final class Network {

    public static final String RESOURCE = "network.json";

    /** Junctions this close together are one. */
    static final double MERGE_BLOCKS = 4.0;
    /** How far past its end a road still reaches a junction, besides the other road's half width. */
    static final double REACH_BLOCKS = 2.0;
    /** How far outside a corridor a point still counts as on the road. */
    static final double ON_ROAD_SLACK = 1.0;

    public final String server;
    public final String dimension;
    public final List<Road> roads;

    private final List<double[]> nodes = new ArrayList<>();
    private final List<List<Edge>> adjacent = new ArrayList<>();
    /** Per road: its junctions by t. */
    private final double[][] attachT;
    private final int[][] attachNode;

    record Edge(int to, int road, double from, double until, double cost) {}

    /** Where a point is on a road. */
    public record Spot(Road road, int index, double t, double distance) {
        public double x() {
            return road.x(t);
        }

        public double z() {
            return road.z(t);
        }
    }

    /** A stretch of road the flight found it could not pass. */
    public record Closed(int road, double lo, double hi) {}

    public Network(String server, String dimension, List<Road> roads) {
        this.server = server;
        this.dimension = dimension;
        this.roads = List.copyOf(roads);
        List<List<double[]>> attach = new ArrayList<>();
        for (int i = 0; i < roads.size(); i++) attach.add(new ArrayList<>());
        for (int i = 0; i < roads.size(); i++) {
            Road r = roads.get(i);
            attach(attach, i, r.t0, node(r.x(r.t0), r.z(r.t0)));
            attach(attach, i, r.t1, node(r.x(r.t1), r.z(r.t1)));
        }
        for (int a = 0; a < roads.size(); a++) {
            for (int b = a + 1; b < roads.size(); b++) {
                cross(attach, a, b);
            }
        }
        for (int a = 0; a < roads.size(); a++) {
            for (int b = 0; b < roads.size(); b++) {
                if (a != b) endsIn(attach, a, b);
            }
        }
        attachT = new double[roads.size()][];
        attachNode = new int[roads.size()][];
        for (int i = 0; i < roads.size(); i++) {
            List<double[]> list = attach.get(i);
            list.sort((p, q) -> Double.compare(p[0], q[0]));
            List<double[]> kept = new ArrayList<>();
            for (double[] p : list) {
                if (!kept.isEmpty() && (int) kept.get(kept.size() - 1)[1] == (int) p[1]) continue;
                kept.add(p);
            }
            attachT[i] = new double[kept.size()];
            attachNode[i] = new int[kept.size()];
            for (int k = 0; k < kept.size(); k++) {
                attachT[i][k] = kept.get(k)[0];
                attachNode[i][k] = (int) kept.get(k)[1];
            }
            Road r = roads.get(i);
            for (int k = 0; k + 1 < kept.size(); k++) {
                int u = attachNode[i][k], v = attachNode[i][k + 1];
                double ta = attachT[i][k], tb = attachT[i][k + 1];
                if (u == v || tb <= ta) continue;
                double c = r.cost(ta, tb);
                adjacent.get(u).add(new Edge(v, i, ta, tb, c));
                adjacent.get(v).add(new Edge(u, i, tb, ta, c));
            }
        }
    }

    public int junctions() {
        return nodes.size();
    }

    private int node(double x, double z) {
        for (int i = 0; i < nodes.size(); i++) {
            double[] n = nodes.get(i);
            if (Math.hypot(n[0] - x, n[1] - z) <= MERGE_BLOCKS) return i;
        }
        nodes.add(new double[] {x, z});
        adjacent.add(new ArrayList<>());
        return nodes.size() - 1;
    }

    private static void attach(List<List<double[]>> attach, int road, double t, int node) {
        attach.get(road).add(new double[] {t, node});
    }

    private void cross(List<List<double[]>> attach, int ia, int ib) {
        Road a = roads.get(ia), b = roads.get(ib);
        double det = a.hx * (-b.hz) - a.hz * (-b.hx);
        if (Math.abs(det) < 1e-9) return;
        double rx = b.cx - a.cx, rz = b.cz - a.cz;
        double s = (rx * (-b.hz) - rz * (-b.hx)) / det;
        double u = (a.hx * rz - a.hz * rx) / det;
        if (!within(a, s, b.halfWidth) || !within(b, u, a.halfWidth)) return;
        double sa = a.clamp(s), ub = b.clamp(u);
        int n = node((a.x(sa) + b.x(ub)) / 2.0, (a.z(sa) + b.z(ub)) / 2.0);
        attach(attach, ia, sa, n);
        attach(attach, ib, ub, n);
    }

    private void endsIn(List<List<double[]>> attach, int ia, int ib) {
        Road a = roads.get(ia), b = roads.get(ib);
        for (double te : new double[] {a.t0, a.t1}) {
            double x = a.x(te), z = a.z(te);
            if (Math.abs(b.across(x, z)) > b.halfWidth + ON_ROAD_SLACK) continue;
            double tb = b.tOf(x, z);
            if (!within(b, tb, a.halfWidth)) continue;
            int n = node(x, z);
            attach(attach, ia, te, n);
            attach(attach, ib, b.clamp(tb), n);
        }
    }

    /** Whether t is on the road or a junction's width past either end of it. */
    private static boolean within(Road r, double t, double otherHalfWidth) {
        double slack = (otherHalfWidth + REACH_BLOCKS) / r.blocksPerT;
        return t >= r.t0 - slack && t <= r.t1 + slack;
    }

    /** The road whose corridor (x, z) is in, the one whose centre it is nearest; null if none. */
    public Spot onRoad(double x, double z) {
        Spot best = null;
        for (int i = 0; i < roads.size(); i++) {
            Road r = roads.get(i);
            double across = Math.abs(r.across(x, z));
            if (across > r.halfWidth + ON_ROAD_SLACK) continue;
            double t = r.tOf(x, z);
            if (!within(r, t, 0.0)) continue;
            if (best == null || across < best.distance) best = new Spot(r, i, r.clamp(t), across);
        }
        return best;
    }

    /** The point of the network nearest (x, z). */
    public Spot nearest(double x, double z) {
        Spot best = null;
        for (int i = 0; i < roads.size(); i++) {
            Road r = roads.get(i);
            double t = r.clamp(r.tOf(x, z));
            double d = Math.hypot(r.x(t) - x, r.z(t) - z);
            if (best == null || d < best.distance) best = new Spot(r, i, t, d);
        }
        return best;
    }

    /**
     * The cheapest way along the roads from one spot to another, avoiding every closed stretch; null if there is
     * none.
     */
    public Route route(Spot from, Spot to, List<Closed> closed) {
        int n = nodes.size();
        int start = n, end = n + 1;
        // The two spots are nodes of their own, joined to the junctions either side of them on their roads.
        Map<Integer, List<Edge>> extra = new HashMap<>();
        for (int k : either(from)) {
            extra.computeIfAbsent(start, x -> new ArrayList<>()).add(new Edge(attachNode[from.index][k],
                from.index, from.t, attachT[from.index][k], from.road.cost(from.t, attachT[from.index][k])));
        }
        for (int k : either(to)) {
            extra.computeIfAbsent(attachNode[to.index][k], x -> new ArrayList<>()).add(new Edge(end,
                to.index, attachT[to.index][k], to.t, to.road.cost(attachT[to.index][k], to.t)));
        }
        if (from.index == to.index) {
            extra.computeIfAbsent(start, x -> new ArrayList<>())
                .add(new Edge(end, from.index, from.t, to.t, from.road.cost(from.t, to.t)));
        }

        double[] dist = new double[n + 2];
        Edge[] via = new Edge[n + 2];
        int[] prev = new int[n + 2];
        Arrays.fill(dist, Double.POSITIVE_INFINITY);
        Arrays.fill(prev, -1);
        dist[start] = 0.0;
        PriorityQueue<double[]> queue = new PriorityQueue<>((p, q) -> Double.compare(p[0], q[0]));
        queue.add(new double[] {0.0, start});
        while (!queue.isEmpty()) {
            double[] top = queue.poll();
            int u = (int) top[1];
            if (top[0] > dist[u]) continue;
            if (u == end) break;
            List<Edge> out = new ArrayList<>();
            if (u < n) out.addAll(adjacent.get(u));
            List<Edge> more = extra.get(u);
            if (more != null) out.addAll(more);
            for (Edge e : out) {
                if (isClosed(e, closed)) continue;
                double d = dist[u] + e.cost;
                if (d < dist[e.to]) {
                    dist[e.to] = d;
                    via[e.to] = e;
                    prev[e.to] = u;
                    queue.add(new double[] {d, e.to});
                }
            }
        }
        if (Double.isInfinite(dist[end])) return null;

        List<Edge> path = new ArrayList<>();
        for (int v = end; v != start; v = prev[v]) path.add(via[v]);
        Collections.reverse(path);
        List<Route.Leg> legs = new ArrayList<>();
        for (Edge e : path) {
            Road r = roads.get(e.road);
            if (!legs.isEmpty()) {
                Route.Leg last = legs.get(legs.size() - 1);
                boolean sameWay = Math.signum(last.to - last.from) == Math.signum(e.until - e.from);
                if (last.road == r && sameWay && Math.abs(last.to - e.from) < 1e-6) {
                    legs.set(legs.size() - 1, new Route.Leg(r, last.from, e.until));
                    continue;
                }
            }
            if (Math.abs(e.until - e.from) * r.blocksPerT < 1e-3) continue;
            legs.add(new Route.Leg(r, e.from, e.until));
        }
        return new Route(legs, to);
    }

    /** The junctions either side of a spot on its road, by their index there: one if it is on a junction. */
    private int[] either(Spot s) {
        double[] ts = attachT[s.index];
        int below = -1, above = -1;
        for (int k = 0; k < ts.length; k++) {
            if (ts[k] <= s.t) below = k;
            if (ts[k] >= s.t && above < 0) above = k;
        }
        if (below == above || above < 0) return below < 0 ? new int[0] : new int[] {below};
        if (below < 0) return new int[] {above};
        return new int[] {below, above};
    }

    private static boolean isClosed(Edge e, List<Closed> closed) {
        if (closed == null) return false;
        double lo = Math.min(e.from, e.until), hi = Math.max(e.from, e.until);
        for (Closed c : closed) {
            if (c.road == e.road && hi > c.lo && lo < c.hi) return true;
        }
        return false;
    }

    /** Every network in the resource. */
    public static List<Network> load() throws IOException {
        try (InputStream in = Network.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IOException("the highway network is missing from the jar");
            return parse(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    public static List<Network> parse(Reader reader) {
        JsonObject doc = JsonParser.parseReader(reader).getAsJsonObject();
        if (doc.get("format").getAsInt() != 1) throw new IllegalArgumentException("unknown network format");
        List<Network> out = new ArrayList<>();
        for (JsonElement ne : doc.getAsJsonArray("networks")) {
            JsonObject n = ne.getAsJsonObject();
            List<Road> roads = new ArrayList<>();
            for (JsonElement re : n.getAsJsonArray("roads")) {
                JsonObject r = re.getAsJsonObject();
                JsonArray runs = r.getAsJsonArray("runs");
                double[] s = new double[runs.size()], e = new double[runs.size()];
                Road.Stretch[] k = new Road.Stretch[runs.size()];
                for (int i = 0; i < runs.size(); i++) {
                    JsonArray run = runs.get(i).getAsJsonArray();
                    s[i] = run.get(0).getAsDouble();
                    e[i] = run.get(1).getAsDouble();
                    k[i] = Road.Stretch.of(run.get(2).getAsString().charAt(0));
                }
                roads.add(new Road(
                    r.get("id").getAsString(),
                    r.get("cx").getAsDouble(), r.get("cz").getAsDouble(),
                    r.get("dx").getAsInt(), r.get("dz").getAsInt(),
                    r.has("pattern") ? r.get("pattern").getAsString() : null,
                    r.get("width").getAsInt(),
                    r.get("t0").getAsDouble(), r.get("t1").getAsDouble(),
                    s, e, k));
            }
            out.add(new Network(n.get("server").getAsString(), n.get("dimension").getAsString(), roads));
        }
        return out;
    }
}
