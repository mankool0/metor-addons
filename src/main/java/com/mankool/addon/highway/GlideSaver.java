package com.mankool.addon.highway;

import com.mankool.addon.mixin.ClientPlayerEntityAccessor;
import com.mankool.addon.mixin.EntityAccessor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.s2c.play.EntityTrackerUpdateS2CPacket;

/**
 * Glides that cost the elytra no durability: a start-gliding packet before the movement packets of each frame. A start while
 * the server has the player gliding stops its glide, and the next starts it again, so it never glides the twenty ticks
 * in a row that cost the elytra a point, and has the player standing in between. The client holds its own glide, with
 * a standing player's hitbox, through the server's reports of the glide going off and on.
 */
public final class GlideSaver {

    /** Ticks with the server's reported glide stuck on or off after which one more start puts the pairs out of step. */
    private static final int STUCK_TICKS = 5;
    /** Starts closer together than this are for the same frame: see {@link #onSend}. */
    private static final long SAME_FRAME_NANOS = 15_000_000L;

    private static boolean held;
    // The server's glide as it last reported it (shared flag 7), and how many times that changed: written on the
    // network thread.
    private static volatile boolean serverGlides;
    private static volatile int glideReports;
    private static int seenReports;
    private static int changedTick;
    private static int resetTick = -1;
    private static long startedNanos;

    private GlideSaver() {}

    /** Whether the glide is held for this entity: the local player's, while the server's reports turn it on and off. */
    public static boolean holds(Entity entity) {
        return held && entity == MinecraftClient.getInstance().player;
    }

    public static boolean held() {
        return held;
    }

    /** Before each of the player's moves: holds the glide from the first tick the real flag says gliding, while saving. */
    public static void beforeMove(ClientPlayerEntity player, boolean saving) {
        boolean was = held;
        boolean hold = was;
        if (!saving || player.isOnGround() || player.hasVehicle() || player.isTouchingWater()
            || !LivingEntity.canGlideWith(player.getEquippedStack(EquipmentSlot.CHEST), EquipmentSlot.CHEST)) {
            hold = false;
        } else if (((EntityAccessor) player).mankool$getFlag(7)) {
            hold = true;
        }
        if (hold != was) set(player, hold);
    }

    /** Lets go of the glide now. */
    public static void release(ClientPlayerEntity player) {
        if (held && player != null) set(player, false);
        held = false;
    }

    private static void set(ClientPlayerEntity player, boolean hold) {
        held = hold;
        // The standing box, or the gliding one again.
        player.calculateDimensions();
        seenReports = glideReports;
        changedTick = player.age;
    }

    /** At the start of each tick. */
    public static void onTick(ClientPlayerEntity player) {
        if (!held) return;
        // A position packet every tick, hovering or not: a start goes before each.
        ((ClientPlayerEntityAccessor) player).mankool$setTicksSinceLastPositionPacketSent(20);
        int reports = glideReports;
        if (reports != seenReports) {
            seenReports = reports;
            changedTick = player.age;
        }
    }

    /**
     * Before a packet goes out. Under 20 fps a frame runs two ticks back to back and their packets land in one server
     * tick: a start for each would cancel. A lagging server does the same to the starts of two frames, and the glide it
     * reports stands still, on (it loses durability) or off (80 ticks of that is the "flying" kick); after {@link #STUCK_TICKS} of
     * that, one more start puts the pairs out of step.
     */
    public static void onSend(Packet<?> packet) {
        if (!(packet instanceof PlayerMoveC2SPacket)) return;
        ClientPlayerEntity player = MinecraftClient.getInstance().player;
        if (player == null || !held || player.age == resetTick) return;
        resetTick = player.age;
        long now = System.nanoTime();
        if (now - startedNanos <= SAME_FRAME_NANOS) return;
        startedNanos = now;
        start(player);
        if (resetTick - changedTick > STUCK_TICKS) {
            start(player);
            changedTick = resetTick;
        }
    }

    /** As a packet comes in, on the network thread: the packet only, nothing of the world. */
    public static void onReceive(Packet<?> packet) {
        if (!(packet instanceof EntityTrackerUpdateS2CPacket data)) return;
        ClientPlayerEntity player = MinecraftClient.getInstance().player;
        if (player == null || data.id() != player.getId()) return;
        for (DataTracker.SerializedEntry<?> value : data.trackedValues()) {
            // The shared flags: on fire, crouching, ..., bit 7 gliding.
            if (value.id() == 0 && value.value() instanceof Byte flags) {
                boolean glides = (flags & (1 << 7)) != 0;
                if (glides != serverGlides) {
                    serverGlides = glides;
                    glideReports++;
                }
            }
        }
    }

    private static void start(ClientPlayerEntity player) {
        player.networkHandler.sendPacket(new ClientCommandC2SPacket(player, ClientCommandC2SPacket.Mode.START_FALL_FLYING));
    }
}
