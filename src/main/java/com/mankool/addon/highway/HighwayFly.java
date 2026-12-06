package com.mankool.addon.highway;

import com.mankool.addon.Addons;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.packets.PacketEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.ProvidedStringSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.settings.StringSetting;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.systems.modules.Modules;
import meteordevelopment.meteorclient.systems.modules.misc.AutoReconnect;
import meteordevelopment.meteorclient.systems.modules.movement.elytrafly.ElytraFly;
import meteordevelopment.orbit.EventHandler;
import meteordevelopment.orbit.EventPriority;
import net.minecraft.client.gui.screen.DisconnectedScreen;
import net.minecraft.client.gui.screen.ReconfiguringScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.network.packet.s2c.common.DisconnectS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerPositionLookS2CPacket;
import net.minecraft.text.Text;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.DoubleFunction;

/**
 * Flies the player along the highways to a destination: from the road it stands on, by the cheapest way along the
 * network, to the point of the network nearest the destination, where it lands. The elytra worn takes no damage
 * ({@link GlideSaver}).
 */
public class HighwayFly extends Module {

    public enum Coords {
        Nether,
        Overworld
    }

    private enum Phase {
        LAUNCH,
        CRUISE,
        LAND
    }

    /**
     * Feet over a road whose floor is at y 119: the standing box the server has every other tick tops out at 122.9,
     * under the nether roof at 123, and clears the rails a block up at the corridor's edges.
     */
    private static final double FEET_Y = 121.1;
    /** Lower ways through a narrow stretch: over a paved floor, then over a dug one. */
    private static final double[] SQUEEZE_HEIGHTS = {121.1, 120.6, 120.1, 119.6, 119.1};
    private static final double[] SQUEEZE_OFFSETS = {0.0, -0.5, 0.5, -1.0, 1.0, -1.5, 1.5, -2.0, 2.0, -2.5, 2.5};
    /** Most blocks a tick across, toward the road's centre. */
    private static final double PULL = 0.5;
    /** Most blocks a tick up or down while flying, and down while landing. */
    private static final double MAX_RISE = 0.5;
    private static final double LAND_DROP = 0.25;
    /** A leg is flown when this close to its end. */
    private static final double ARRIVE = 0.3;
    /** Set back more than this short of a bend, nearer the road in than the road out: the road in to the bend first. */
    private static final double CORNER_SLACK = 0.5;
    /** Legs within this of a straight line (the sine of the angle) are not a bend. */
    private static final double BEND = 0.1;
    /** Blocks a tick at most with something in the way a step or two ahead, and through a squeeze. */
    private static final double SLOW_SPEED = 1.0;
    private static final double SQUEEZE_SPEED = 0.4;
    private static final int ROUNDS = 12;
    /** Short of touching what cut a step: the server moves the player again from its own position. */
    private static final double MARGIN = 0.01;
    /** Cut short this many ticks running: look for a way through. */
    private static final int SQUEEZE_TICKS = 4;
    /** No block of headway along the route this long: the road is closed there, and the route goes round. */
    private static final int BLOCKED_TICKS = 60;
    /** How much road ahead a blockage closes. */
    private static final double CLOSE_BLOCKS = 8.0;
    private static final int MAX_REROUTES = 6;
    /** Chunks this far ahead of a step must be loaded before it is taken. */
    private static final double LOOK_AHEAD = 8.0;
    private static final int LAUNCH_TRIES = 4;
    /** Ticks from the press in the air for the elytra to open. */
    private static final int OPEN_TICKS = 3;
    private static final int GROUND_WAIT_TICKS = 60;
    /** Pulled down more than this many times in RELAUNCH_WINDOW_TICKS: the flight stops. */
    private static final int RELAUNCHES = 8;
    private static final int RELAUNCH_WINDOW_TICKS = 2400;
    /** A landing needs a floor this close under the feet. */
    private static final double FLOOR_REACH = 3.0;
    /** Hovering with no floor this long at a landing: the player takes over. */
    private static final int FLOORLESS_TICKS = 40;
    /** Where the feet are on a highway, standing, jumping or flying. */
    private static final double ROAD_LOW = 116.0, ROAD_HIGH = 125.0;
    /** A destination this far off the network is named on arrival. */
    private static final double OFF_NETWORK_NOTE = 16.0;
    /** A changed destination is taken once it has stood still this long. */
    private static final int REPLAN_TICKS = 20;
    /** Back in the world after a kick: this long for it to load round the player before flying on. */
    private static final int REJOIN_TICKS = 40;

    private static HighwayFly instance;
    private static List<Network> networks;

    private static String networkError;

    private final SettingGroup sgGeneral = settings.getDefaultGroup();

    private final Setting<String> server = sgGeneral.add(new ProvidedStringSetting.Builder()
        .name("server")
        .description("Whose highways to fly: the server they are mapped on.")
        .supplier(HighwayFly::servers)
        .defaultValue(firstServer())
        .build()
    );

    // Text boxes, not number boxes: Meteor's number box without a slider is too narrow for a coordinate.
    private final Setting<String> destX = sgGeneral.add(new StringSetting.Builder()
        .name("x")
        .description("Where to go: X.")
        .defaultValue("0")
        .placeholder("x")
        .filter(Coordinate::allowed)
        .onChanged(v -> replanSoon())
        .build()
    );

    private final Setting<String> destZ = sgGeneral.add(new StringSetting.Builder()
        .name("z")
        .description("Where to go: Z.")
        .defaultValue("0")
        .placeholder("z")
        .filter(Coordinate::allowed)
        .onChanged(v -> replanSoon())
        .build()
    );

    private final Setting<Coords> coords = sgGeneral.add(new EnumSetting.Builder<Coords>()
        .name("coordinates")
        .description("Whether X and Z are nether coordinates, or overworld ones to divide by 8.")
        .defaultValue(Coords.Nether)
        .onChanged(v -> replanSoon())
        .build()
    );

    private final Setting<Double> speed = sgGeneral.add(new DoubleSetting.Builder()
        .name("speed")
        .description("Blocks a tick on open road (20 ticks a second: 3 is 60 blocks a second).")
        .defaultValue(3.0)
        .range(0.5, 10.0)
        .sliderRange(0.5, 5.0)
        .build()
    );

    private final Setting<Boolean> disconnectOnArrival = sgGeneral.add(new BoolSetting.Builder()
        .name("disconnect-on-arrival")
        .description("Disconnects once landed at the end of the route, and turns auto-reconnect off.")
        .defaultValue(false)
        .build()
    );

    private final Setting<Boolean> disconnectOnEarlyStop = sgGeneral.add(new BoolSetting.Builder()
        .name("disconnect-on-early-stop")
        .description("Disconnects when a flight under way ends short of the destination (blocked and come down, no floor to land on, could not take off, pulled down again and again), and turns auto-reconnect off. Turning it off yourself stays connected.")
        .defaultValue(false)
        .build()
    );

    private Network network;
    private Network.Spot target;
    private Route route;
    private int leg;
    private Phase phase;
    /** The last leg was flown: the landing is the arrival, not one short of it. */
    private boolean arrived;
    private final List<Network.Closed> closed = new ArrayList<>();
    private int reroutes;
    /** The tick to plan again from, once the destination has stood still that long; -1 for none. */
    private int replanAt = -1;
    /** The address of the server the flight is on; null in singleplayer. */
    private String flyingOn;
    /**
     * Off the game mid-flight. Meteor keeps a module on across that: it calls onDeactivate on leaving and onActivate on
     * joining again. LEFT until a screen tells whose doing it was; then KICKED (the server's: the flight carries on
     * once back on it), or the module is turned off (the player's).
     */
    private enum Away { LEFT, KICKED }
    private volatile Away away;
    /** Back on after being put off mid-flight: the world loading round the player before flying on. */
    private boolean awaitingRejoin;
    private int rejoinTicks;

    private int tick;
    private int launchAsked, launchJump, launchTries;
    private boolean jumpDown;
    private final Deque<Integer> relaunches = new ArrayDeque<>();

    private boolean squeezing;
    private double squeezeOffset, squeezeY, squeezeUntil;
    private int cutTicks;
    private double bestLeft;
    private int bestTick;
    private boolean waitingChunks;
    private boolean floored;
    private int hoverTicks;
    private volatile int setbacks;

    public HighwayFly() {
        super(Addons.CATEGORY, "highway-fly", "Flies you along the highways to a destination. Needs an elytra on; it takes no durability damage.");
        instance = this;
        MeteorClient.EVENT_BUS.subscribe(new WhileAway());
    }

    /** Subscribed always: a module gets no events while off the game. */
    private class WhileAway {
        @EventHandler
        private void onTick(TickEvent.Post event) {
            if (away != Away.LEFT || mc.world != null) return;
            // The first screen that tells: the server's (connection lost, reconfiguring) or the player's (the title
            // or server list, as the pause menu's Disconnect leaves to). Any other tells nothing yet.
            if (mc.currentScreen instanceof DisconnectedScreen || mc.currentScreen instanceof ReconfiguringScreen) {
                away = Away.KICKED;
            } else if (mc.currentScreen instanceof TitleScreen || mc.currentScreen instanceof MultiplayerScreen) {
                away = null;
                if (isActive()) toggle();
            }
        }
    }

    // --- activation ------------------------------------------------------------------------------------------------

    @Override
    public void onActivate() {
        if (away != null) {
            // Joined again after being put off mid-flight (LEFT still: back before any screen told): on once the world
            // has loaded round the player.
            away = null;
            if (!Objects.equals(address(), flyingOn)) {
                stop("On another server than the flight was: stopped.");
                return;
            }
            awaitingRejoin = true;
            rejoinTicks = 0;
            return;
        }
        start();
    }

    private void start() {
        closed.clear();
        arrived = false;
        reroutes = 0;
        replanAt = -1;
        tick = 0;
        relaunches.clear();
        setbacks = 0;
        clearSqueeze();
        cutTicks = 0;
        launchTries = 0;
        waitingChunks = false;
        floored = false;
        hoverTicks = 0;
        awaitingRejoin = false;

        ClientPlayerEntity player = mc.player;
        if (player == null || mc.world == null) {
            stop(null);
            return;
        }
        flyingOn = address();
        String why = check(player);
        if (why == null && !destinationValid()) why = "Set x and z to whole numbers first.";
        if (why == null) {
            Network.Spot here = network.onRoad(player.getX(), player.getZ());
            if (here == null || player.getY() < ROAD_LOW || player.getY() > ROAD_HIGH) {
                Network.Spot near = network.nearest(player.getX(), player.getZ());
                why = String.format(Locale.ROOT, "Stand on a highway first: the nearest is %s, %,d blocks away at %d, %d.",
                    near.road().id, Math.round(near.distance()), Math.round(near.x()), Math.round(near.z()));
            } else {
                why = plan(here, true);
            }
        }
        if (why != null) {
            stop(why);
            return;
        }
        if (route == null) return;

        ElytraFly elytraFly = Modules.get().get(ElytraFly.class);
        if (elytraFly != null && elytraFly.isActive()) {
            elytraFly.toggle();
            info("Turned elytra-fly off: it would fight the flight.");
        }
        if (player.isGliding()) {
            cruiseFrom();
        } else {
            startLaunch();
        }
    }

    @Override
    public void onDeactivate() {
        ClientPlayerEntity player = mc.player;
        press(false);
        if (player != null && GlideSaver.held() && !player.isOnGround()) {
            // Straight down, not on along the look.
            player.setVelocity(Vec3d.ZERO);
        }
        GlideSaver.release(player);
        route = null;
        phase = null;
        awaitingRejoin = false;
    }

    private String address() {
        ServerInfo server = mc.getCurrentServerEntry();
        return server == null ? null : server.address;
    }

    /** The networks shipped, read once; none if they could not be read (networkError says why). */
    private static List<Network> networks() {
        if (networks == null) {
            try {
                networks = Network.load();
            } catch (Exception e) {
                Addons.LOG.error("Could not read the highway network", e);
                networkError = e.getMessage();
                networks = List.of();
            }
        }
        return networks;
    }

    /** The servers there are highways of, for the server setting. */
    private static String[] servers() {
        return networks().stream().map(n -> n.server).distinct().toArray(String[]::new);
    }

    private static String firstServer() {
        String[] all = servers();
        return all.length > 0 ? all[0] : "";
    }

    /** Why it cannot fly here at all; null if it can. Picks the network: the server setting's, in this dimension. */
    private String check(ClientPlayerEntity player) {
        if (networks().isEmpty()) {
            return networkError != null ? "Could not read the highway network: " + networkError : "No highways known.";
        }
        if (!LivingEntity.canGlideWith(player.getEquippedStack(EquipmentSlot.CHEST), EquipmentSlot.CHEST)) {
            return "Wear an elytra first.";
        }
        String dimension = mc.world.getRegistryKey().getValue().toString();
        Network pick = null, elsewhere = null;
        for (Network n : networks()) {
            if (!n.server.equals(server.get())) continue;
            if (n.dimension.equals(dimension)) pick = n;
            else elsewhere = n;
        }
        if (pick == null && elsewhere == null) {
            return String.format(Locale.ROOT, "No highways known for \"%s\": pick a server in the settings.", server.get());
        }
        if (pick == null) {
            return String.format(Locale.ROOT, "The %s highways are in %s: go there first.", server.get(), place(elsewhere.dimension));
        }
        network = pick;
        return null;
    }

    private static String place(String dimension) {
        return switch (dimension) {
            case "minecraft:the_nether" -> "the nether";
            case "minecraft:overworld" -> "the overworld";
            case "minecraft:the_end" -> "the end";
            default -> dimension;
        };
    }

    private boolean destinationValid() {
        return !Double.isNaN(Coordinate.parse(destX.get())) && !Double.isNaN(Coordinate.parse(destZ.get()));
    }

    private double destinationX() {
        double v = Coordinate.parse(destX.get());
        return coords.get() == Coords.Overworld ? v / 8.0 : v;
    }

    private double destinationZ() {
        double v = Coordinate.parse(destZ.get());
        return coords.get() == Coords.Overworld ? v / 8.0 : v;
    }

    /** Typed one key at a time: the flight takes the new destination when it has stood still a second. */
    private void replanSoon() {
        replanAt = tick + REPLAN_TICKS;
    }

    /** Plans from a spot to the destination; why it cannot, or null. Arrived already: stops with a word. */
    private String plan(Network.Spot here, boolean announce) {
        double dx = destinationX(), dz = destinationZ();
        target = network.nearest(dx, dz);
        Route r = network.route(here, target, closed);
        if (r == null) {
            return closed.isEmpty() ? "There is no way along the highways from here to there."
                : "Every way along the highways from here to there is blocked.";
        }
        if (r.legs.isEmpty() || r.blocks < 1.0) {
            route = null;
            stop(null);
            info("You are at the highway point nearest there already%s.", offNetwork());
            return null;
        }
        route = r;
        leg = 0;
        clearSqueeze();
        bestLeft = Double.POSITIVE_INFINITY;
        bestTick = tick;
        if (announce) describe(r);
        return null;
    }

    private void describe(Route r) {
        StringBuilder roads = new StringBuilder();
        for (int i = 0; i < r.legs.size() && i < 6; i++) {
            if (i > 0) roads.append(" > ");
            roads.append(r.legs.get(i).road.id);
        }
        if (r.legs.size() > 6) roads.append(" > ...");
        info("%,d blocks: %s. %s.", Math.round(r.blocks), roads, Eta.about(r.seconds(speed.get())));
        double rough = r.blocksOf(Road.Stretch.NARROW) + r.blocksOf(Road.Stretch.BLOCKED);
        if (rough >= 1.0) {
            warning("%,d blocks of it are narrow or unfinished: it may have to squeeze through, or go round.",
                Math.round(rough));
        }
        double off = Math.hypot(destinationX() - r.end.x(), destinationZ() - r.end.z());
        if (off > OFF_NETWORK_NOTE) {
            info("It ends at %d, %d, %,d blocks from your destination.",
                Math.round(r.end.x()), Math.round(r.end.z()), Math.round(off));
        }
    }

    private String offNetwork() {
        if (target == null) return "";
        double off = Math.hypot(destinationX() - target.x(), destinationZ() - target.z());
        if (off <= OFF_NETWORK_NOTE) return "";
        return String.format(Locale.ROOT, "; your destination is %,d blocks on (nether %d, %d)",
            Math.round(off), Math.round(destinationX()), Math.round(destinationZ()));
    }

    /** Off the server, with auto-reconnect off so it stays off. */
    private void disconnect(String why) {
        AutoReconnect autoReconnect = Modules.get().get(AutoReconnect.class);
        if (autoReconnect != null && autoReconnect.isActive()) autoReconnect.toggle();
        ClientPlayNetworkHandler handler = mc.getNetworkHandler();
        if (handler != null) handler.onDisconnect(new DisconnectS2CPacket(Text.literal("Highway fly: " + why)));
    }

    /** Off, with a reason in red, or none. */
    private void stop(String why) {
        if (why != null) error(why);
        if (isActive()) toggle();
    }

    /** A flight under way ends short of the destination: off, and off the server too if so set. */
    private void stopShort(String why) {
        boolean leave = disconnectOnEarlyStop.get();
        stop(why);
        if (leave) disconnect(why);
    }

    // --- each tick -------------------------------------------------------------------------------------------------

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        ClientPlayerEntity player = mc.player;
        if (awaitingRejoin) {
            if (player == null || mc.world == null || ++rejoinTicks < REJOIN_TICKS) return;
            awaitingRejoin = false;
            info("Back on the server: flying on.");
            start();
            return;
        }
        if (player == null || mc.world == null) {
            stop(null);
            return;
        }
        tick++;
        GlideSaver.onTick(player);
        ElytraFly elytraFly = Modules.get().get(ElytraFly.class);
        if (elytraFly != null && elytraFly.isActive()) {
            stop("Stopped: elytra-fly was turned on.");
            return;
        }
        if (replanAt >= 0 && tick >= replanAt && phase != Phase.LAND) {
            replanAt = -1;
            if (!destinationValid()) {
                warning("x and z are not whole numbers: still flying to %d, %d.", Math.round(route.end.x()),
                    Math.round(route.end.z()));
                return;
            }
            Network.Spot here = spotOnLeg(player);
            String why = plan(here, true);
            if (why != null) {
                warning(why);
                phase = player.isGliding() ? Phase.LAND : null;
                if (phase == null) stop(null);
                return;
            }
            if (route == null) return;
        }
        switch (phase) {
            case LAUNCH -> launchStep(player);
            case CRUISE -> cruiseTick(player);
            case LAND -> {
                if (!floored && ++hoverTicks > FLOORLESS_TICKS) {
                    stopShort(String.format(Locale.ROOT, "No floor under you at %d, %d to land on: over to you.",
                        Math.round(player.getX()), Math.round(player.getZ())));
                    return;
                }
                if (player.isOnGround()) {
                    // Down where it stands: the glide's speed would carry it on along the floor.
                    player.setVelocity(0.0, player.getVelocity().y, 0.0);
                    String landed = String.format(Locale.ROOT, "Landed at %d, %d%s.", Math.round(player.getX()),
                        Math.round(player.getZ()), offNetwork());
                    info("%s%s", landed, setbacks > 0 ? String.format(Locale.ROOT, " (%d set-backs)", setbacks) : "");
                    boolean leave = arrived ? disconnectOnArrival.get() : disconnectOnEarlyStop.get();
                    stop(null);
                    if (leave) disconnect(landed);
                }
            }
        }
    }

    @EventHandler
    private void onSend(PacketEvent.Send event) {
        GlideSaver.onSend(event.packet);
    }

    @EventHandler
    private void onReceive(PacketEvent.Receive event) {
        GlideSaver.onReceive(event.packet);
        if (event.packet instanceof PlayerPositionLookS2CPacket) setbacks++;
    }

    /**
     * Off the game. Ahead of Meteor's own handler, which calls onDeactivate and so ends the flight in hand: nothing
     * under way, the module goes off; mid-flight, it stays on (Meteor's way) until WhileAway sees whose doing it was.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    private void onGameLeft(GameLeftEvent event) {
        if (phase == null || route == null) {
            stop(null);
            return;
        }
        away = Away.LEFT;
    }

    @Override
    public String getInfoString() {
        if (awaitingRejoin) return "waiting to rejoin";
        if (phase == null || route == null || mc.player == null) return null;
        return switch (phase) {
            case LAUNCH -> "taking off";
            case LAND -> "landing";
            case CRUISE -> String.format(Locale.ROOT, "%,d left%s",
                Math.round(route.left(leg, mc.player.getX(), mc.player.getZ())), waitingChunks ? ", loading" : "");
        };
    }

    // --- take-off --------------------------------------------------------------------------------------------------

    private void startLaunch() {
        phase = Phase.LAUNCH;
        launchAsked = tick;
        launchJump = -1;
    }

    /** Jump, let go, press again in the air: the game opens the elytra as on a key press. */
    private void launchStep(ClientPlayerEntity player) {
        if (player.isGliding()) {
            press(false);
            cruiseFrom();
            return;
        }
        if (launchJump < 0) {
            if (player.isOnGround()) {
                launchJump = tick;
                press(true);
            } else if (tick - launchAsked > GROUND_WAIT_TICKS) {
                stopShort("Could not take off: you never came down on the road.");
            }
            return;
        }
        int since = tick - launchJump;
        if (since == 1) {
            press(false);
        } else if (since == 2) {
            if (player.isOnGround()) {
                launchFailed("there is no room to jump. Step off the rails onto the road's floor.");
                return;
            }
            press(true);
        } else {
            press(false);
            if (since > 2 + OPEN_TICKS) launchFailed("the elytra did not open.");
        }
    }

    private void cruiseFrom() {
        phase = Phase.CRUISE;
        cutTicks = 0;
        bestLeft = Double.POSITIVE_INFINITY;
        bestTick = tick;
    }

    private void launchFailed(String why) {
        press(false);
        if (++launchTries >= LAUNCH_TRIES) {
            stopShort("Could not take off: " + why);
            return;
        }
        startLaunch();
    }

    private void press(boolean down) {
        if (down || jumpDown) mc.options.jumpKey.setPressed(down);
        jumpDown = down;
    }

    // --- cruise ----------------------------------------------------------------------------------------------------

    private void cruiseTick(ClientPlayerEntity player) {
        if (!player.isGliding()) {
            if (player.isOnGround()) {
                // Pulled down: up again, unless it keeps happening.
                relaunches.addLast(tick);
                while (!relaunches.isEmpty() && tick - relaunches.peekFirst() > RELAUNCH_WINDOW_TICKS) relaunches.pollFirst();
                if (relaunches.size() > RELAUNCHES) {
                    stopShort("Stopped: the server keeps pulling you down here.");
                    return;
                }
                launchTries = 0;
                startLaunch();
            }
            return;
        }
        // Headway is what is left of the route going down, set-backs and all; waiting on chunks is not stuck.
        double left = route.left(leg, player.getX(), player.getZ());
        if (left < bestLeft - 1.0 || waitingChunks) {
            bestLeft = Math.min(bestLeft, left);
            bestTick = tick;
        }
        if (cutTicks >= SQUEEZE_TICKS && !squeezing) findPassage(player);
        if (tick - bestTick > BLOCKED_TICKS) blocked(player);
    }

    /** The step for this tick's move; the move as it was when the flight does not drive it. */
    public static Vec3d onMove(ClientPlayerEntity player, MovementType type, Vec3d movement) {
        HighwayFly fly = instance;
        boolean on = fly != null && fly.isActive() && fly.route != null && fly.phase != null;
        // The glide held or let go before the move, so the move collides with the box it has.
        GlideSaver.beforeMove(player, on);
        if (!on || type != MovementType.SELF) return movement;
        return switch (fly.phase) {
            case CRUISE -> player.isGliding() ? settled(fly.cruise(player)) : movement;
            case LAND -> settled(fly.land(player));
            case LAUNCH -> movement;
        };
    }

    /** The step with its axes in the order the server will take them too: see {@link Steer#settle}. */
    private static Vec3d settled(Vec3d step) {
        double[] flat = Steer.settle(step.x, step.z);
        return new Vec3d(flat[0], step.y, flat[1]);
    }

    private Vec3d cruise(ClientPlayerEntity player) {
        double x = player.getX(), y = player.getY(), z = player.getZ();
        Route.Leg leg = route.legs.get(this.leg);
        // Thrown back short of the bend by the server: the road in, to the bend, first. Flown from where it was put,
        // the road out's heading runs into the side of the road in.
        if (this.leg > 0) {
            Route.Leg in = route.legs.get(this.leg - 1);
            double back = (in.endX() - x) * in.ux + (in.endZ() - z) * in.uz;
            boolean bend = Math.abs(in.ux * leg.uz - in.uz * leg.ux) > BEND;
            if (bend && back > CORNER_SLACK && Math.abs(in.across(x, z)) < Math.abs(leg.across(x, z))) {
                this.leg--;
                leg = in;
                clearSqueeze();
            }
        }
        double along = leg.along(x, z);
        while (along >= leg.length - ARRIVE) {
            if (this.leg + 1 >= route.legs.size()) {
                phase = Phase.LAND;
                arrived = true;
                return land(player);
            }
            this.leg++;
            leg = route.legs.get(this.leg);
            along = leg.along(x, z);
            clearSqueeze();
            info("Onto %s.", leg.road.id);
        }

        double most = speed.get();
        double offset = 0.0, feet = FEET_Y;
        if (squeezing) {
            if (along > squeezeUntil) {
                if (fitsAt(player, leg, along, 0.0, FEET_Y) && fitsAt(player, leg, along + 1.0, 0.0, FEET_Y)) {
                    clearSqueeze();
                } else {
                    squeezeUntil = along + 1.0;
                }
            }
            if (squeezing) {
                most = Math.min(most, SQUEEZE_SPEED);
                offset = squeezeOffset;
                feet = squeezeY;
            }
        }
        // Slow down for what is really ahead, not for what the map calls the stretch: the box at the line it flies,
        // one and two full steps on.
        if (most > SLOW_SPEED && !clearAhead(player, leg, along, most, offset, feet)) most = SLOW_SPEED;

        World world = player.getEntityWorld();
        Box box = player.getBoundingBox();
        double rise = MathHelper.clamp(feet - y, -MAX_RISE, MAX_RISE);
        if (rise != 0.0) {
            double sign = Math.signum(rise);
            rise = sign * Steer.longest(Math.abs(rise), s -> !cut(player, world, box, 0.0, sign * s, 0.0), ROUNDS);
        }
        double vy = rise;

        if (!squeezing && this.leg + 1 < route.legs.size() && leg.length - along < most) {
            Vec3d round = roundTheBend(player, world, box, leg, route.legs.get(this.leg + 1), along, most, vy);
            if (round != null) return round;
        }

        double[] flat = Steer.step(x, z, leg.sx, leg.sz, leg.ux, leg.uz, offset, most, leg.length, PULL);
        double length = Math.hypot(flat[0], flat[1]);
        double hx = length > 1e-9 ? flat[0] / length : 0.0, hz = length > 1e-9 ? flat[1] / length : 0.0;
        double step = length > 1e-9
            ? Steer.longest(length, s -> !cut(player, world, box, hx * s, vy, hz * s), ROUNDS) : 0.0;
        double dirX = hx, dirZ = hz, want = length;
        if (step < length) {
            // Against the road's side the step on is cut whole: across alone may go further.
            double[] side = Steer.step(x, z, leg.sx, leg.sz, leg.ux, leg.uz, offset, most, along, PULL);
            double sideLength = Math.hypot(side[0], side[1]);
            if (sideLength > step + 1e-6) {
                double sx = side[0] / sideLength, sz = side[1] / sideLength;
                double slid = Steer.longest(sideLength, s -> !cut(player, world, box, sx * s, vy, sz * s), ROUNDS);
                if (slid > step) {
                    dirX = sx;
                    dirZ = sz;
                    step = slid;
                    want = sideLength;
                }
            }
        }
        if (step < want) {
            step = Math.max(0.0, step - MARGIN);
            cutTicks++;
        } else {
            cutTicks = 0;
        }
        double endX = x + dirX * step + leg.ux * LOOK_AHEAD, endZ = z + dirZ * step + leg.uz * LOOK_AHEAD;
        waitingChunks = !world.getChunkManager().isChunkLoaded(MathHelper.floor(endX) >> 4, MathHelper.floor(endZ) >> 4);
        if (waitingChunks) step = 0.0;

        // The velocity is left to the game, as elytra-fly leaves it: set to the step, a stop at a bend would sound
        // like flying into a wall.
        face(player, leg);
        return new Vec3d(dirX * step, vy, dirZ * step);
    }

    /**
     * Within a step of the end of a leg: one straight move to where the whole step reaches along the route, the rest
     * of the road in and on down the road out, or as far towards it as the box gets. The move is checked the way
     * Minecraft moves the player, which the server repeats with each move, so it rubs no wall and is not set back.
     * Null when it does not get past the bend, or the road out is not loaded: then the usual step, to the bend.
     */
    private Vec3d roundTheBend(ClientPlayerEntity player, World world, Box box, Route.Leg in, Route.Leg out,
                               double along, double most, double vy) {
        double x = player.getX(), z = player.getZ();
        double rest = Math.max(0.0, in.length - along);
        double reach = Math.min(most, rest + out.length);
        DoubleFunction<double[]> move = d -> {
            double px = d <= rest ? in.sx + in.ux * (along + d) : out.sx + out.ux * (d - rest);
            double pz = d <= rest ? in.sz + in.uz * (along + d) : out.sz + out.uz * (d - rest);
            double mx = px - x, mz = pz - z, n = Math.hypot(mx, mz);
            // Never more than a step, however far off the line it starts.
            return n > most ? new double[] {mx * most / n, mz * most / n} : new double[] {mx, mz};
        };
        double got = Steer.longest(reach, d -> {
            double[] m = move.apply(d);
            return !cut(player, world, box, m[0], vy, m[1]);
        }, ROUNDS);
        if (got <= rest + 1e-6) return null;
        double[] m = move.apply(got);
        if (got < reach) {
            double n = Math.hypot(m[0], m[1]);
            double k = n > MARGIN ? (n - MARGIN) / n : 0.0;
            m = new double[] {m[0] * k, m[1] * k};
        }
        double endX = x + m[0] + out.ux * LOOK_AHEAD, endZ = z + m[1] + out.uz * LOOK_AHEAD;
        if (!world.getChunkManager().isChunkLoaded(MathHelper.floor(endX) >> 4, MathHelper.floor(endZ) >> 4)) return null;
        waitingChunks = false;
        cutTicks = 0;
        this.leg++;
        clearSqueeze();
        info("Onto %s.", out.road.id);
        face(player, out);
        return new Vec3d(m[0], vy, m[1]);
    }

    /** Whether the box fits one and two steps of `step` on down the leg (no further than its end). */
    private static boolean clearAhead(ClientPlayerEntity player, Route.Leg leg, double along, double step,
                                      double offset, double feet) {
        for (double d : new double[] {step, 2.0 * step}) {
            if (!fitsAt(player, leg, Math.min(Math.max(0.0, along) + d, leg.length), offset, feet)) return false;
        }
        return true;
    }

    /** Down where it is, onto the road, drawn to the road's centre on the way; hovering, with no floor close under it. */
    private Vec3d land(ClientPlayerEntity player) {
        double x = player.getX(), z = player.getZ();
        Route.Leg leg = route.legs.get(Math.min(this.leg, route.legs.size() - 1));
        double[] flat = Steer.step(x, z, leg.sx, leg.sz, leg.ux, leg.uz, 0.0, PULL, leg.along(x, z), PULL);
        World world = player.getEntityWorld();
        Box box = player.getBoundingBox();
        if (cut(player, world, box, flat[0], 0.0, flat[1])) flat = new double[] {0.0, 0.0};
        face(player, leg);
        if (!floored) {
            floored = cut(player, world, box, 0.0, -FLOOR_REACH, 0.0);
            if (!floored) return new Vec3d(flat[0], 0.0, flat[1]);
        }
        // Let the floor stop the drop: that is what puts the player on the ground.
        return new Vec3d(flat[0], -LAND_DROP, flat[1]);
    }

    /** Down the road, level: what the server sees with each step. */
    private static void face(ClientPlayerEntity player, Route.Leg leg) {
        player.setYaw(Steer.yaw(leg.ux, leg.uz));
        player.setPitch(0.0f);
    }

    private static boolean cut(ClientPlayerEntity player, World world, Box box, double dx, double dy, double dz) {
        Vec3d want = new Vec3d(dx, dy, dz);
        Vec3d got = Entity.adjustMovementForCollisions(player, want, box, world,
            world.getEntityCollisions(player, box.stretch(want)));
        return Math.abs(got.x - want.x) > 1e-7 || Math.abs(got.y - want.y) > 1e-7 || Math.abs(got.z - want.z) > 1e-7;
    }

    /** Whether the player's box fits with its feet `feet`, `along` the leg and `offset` right of its line. */
    private static boolean fitsAt(ClientPlayerEntity player, Route.Leg leg, double along, double offset, double feet) {
        double px = leg.sx + leg.ux * along - leg.uz * offset;
        double pz = leg.sz + leg.uz * along + leg.ux * offset;
        Box box = player.getBoundingBox().offset(px - player.getX(), feet - player.getY(), pz - player.getZ());
        return player.getEntityWorld().isSpaceEmpty(player, box);
    }

    /** Cut short for a while: a column and height ahead the box fits through, nearest the usual one. */
    private void findPassage(ClientPlayerEntity player) {
        Route.Leg leg = route.legs.get(this.leg);
        double along = leg.along(player.getX(), player.getZ());
        double reach = leg.road.halfWidth - 0.4;
        double best = Double.POSITIVE_INFINITY;
        for (double feet : SQUEEZE_HEIGHTS) {
            for (double offset : SQUEEZE_OFFSETS) {
                if (Math.abs(offset) > reach) continue;
                double cost = Math.abs(offset) + 2.0 * Math.abs(feet - FEET_Y);
                if (cost >= best) continue;
                if (fitsAt(player, leg, along + 1.0, offset, feet) && fitsAt(player, leg, along + 2.0, offset, feet)
                    && fitsAt(player, leg, along, offset, feet)) {
                    best = cost;
                    squeezeOffset = offset;
                    squeezeY = feet;
                }
            }
        }
        if (best == Double.POSITIVE_INFINITY || best == 0.0) return;
        squeezing = true;
        squeezeUntil = along + 3.0;
        cutTicks = 0;
    }

    private void clearSqueeze() {
        squeezing = false;
        squeezeOffset = 0.0;
        squeezeY = FEET_Y;
    }

    /** No way on: that stretch is closed, and the route goes round it, or the flight comes down. */
    private void blocked(ClientPlayerEntity player) {
        bestTick = tick;
        cutTicks = 0;
        clearSqueeze();
        Route.Leg leg = route.legs.get(this.leg);
        double t = leg.tAt(leg.along(player.getX(), player.getZ()));
        double span = CLOSE_BLOCKS / leg.road.blocksPerT;
        double lo = leg.to > leg.from ? t : t - span, hi = leg.to > leg.from ? t + span : t;
        closed.add(new Network.Closed(network.roads.indexOf(leg.road), lo, hi));
        String where = String.format(Locale.ROOT, "%d, %d on %s", Math.round(player.getX()), Math.round(player.getZ()),
            leg.road.id);
        if (++reroutes > MAX_REROUTES) {
            warning("Blocked at %s, and too often: coming down.", where);
            phase = Phase.LAND;
            return;
        }
        String why = plan(spotOnLeg(player), false);
        if (!isActive()) return;
        if (why != null || route == null) {
            warning("Blocked at %s. %s Coming down.", where, why == null ? "" : why);
            phase = Phase.LAND;
            return;
        }
        warning("Blocked at %s: going round, %,d blocks.", where, Math.round(route.blocks));
    }

    /** Where the player is on the leg it flies (or the road under it, before the first). */
    private Network.Spot spotOnLeg(ClientPlayerEntity player) {
        if (route != null && leg < route.legs.size()) {
            Route.Leg l = route.legs.get(leg);
            double t = l.road.clamp(l.tAt(l.along(player.getX(), player.getZ())));
            return new Network.Spot(l.road, network.roads.indexOf(l.road), t, 0.0);
        }
        Network.Spot here = network.onRoad(player.getX(), player.getZ());
        return here != null ? here : network.nearest(player.getX(), player.getZ());
    }
}
