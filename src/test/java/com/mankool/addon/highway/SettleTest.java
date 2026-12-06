package com.mankool.addon.highway;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettleTest {

    /** Minecraft's order: x first unless |x| < |z| (Direction.getCollisionOrder). */
    private static boolean xFirst(double dx, double dz) {
        return !(Math.abs(dx) < Math.abs(dz));
    }

    @Test
    void theServerSortsTheAxesAsTheClientDoesAnywhereInTheWorld() {
        Random random = new Random(7);
        double[] scales = {100.0, 6_700.0, 3_295_500.0, 29_999_000.0};
        for (double scale : scales) {
            for (int i = 0; i < 20_000; i++) {
                double x = (random.nextDouble() * 2 - 1) * scale, z = (random.nextDouble() * 2 - 1) * scale;
                // A diagonal step, a tie or within rounding of one.
                double length = random.nextDouble() * 10.0;
                double dx = length / Math.sqrt(2.0) * (random.nextBoolean() ? 1 : -1);
                double dz = Math.abs(dx) * (1.0 + (random.nextDouble() - 0.5) * 1e-12) * (random.nextBoolean() ? 1 : -1);
                double[] m = Steer.settle(dx, dz);
                // The client moves from (x, z) by m; the server works it out again from the positions.
                double serverX = (x + m[0]) - x, serverZ = (z + m[1]) - z;
                assertEquals(xFirst(m[0], m[1]), xFirst(serverX, serverZ),
                    () -> "at " + x + ", " + z + " by " + m[0] + ", " + m[1]);
                // Only ever shorter, and on the same side.
                assertTrue(Math.abs(m[0]) <= Math.abs(dx) && Math.abs(m[1]) <= Math.abs(dz));
                assertTrue(m[0] * dx >= 0 && m[1] * dz >= 0);
            }
        }
    }

    @Test
    void theOrderTheClientCheckedIsKept() {
        // A tie goes x first, as Minecraft does; the axis moved second is the one shortened.
        double[] tie = Steer.settle(5.0, -5.0);
        assertTrue(xFirst(tie[0], tie[1]));
        assertEquals(5.0, tie[0], 0.0);
        assertEquals(-5.0 + Steer.ORDER_GAP, tie[1], 1e-12);
        double[] zFirst = Steer.settle(4.9999999999, -5.0);
        assertTrue(!xFirst(zFirst[0], zFirst[1]));
        assertEquals(-5.0, zFirst[1], 0.0);
    }

    @Test
    void axisMovesAndClearlyUnevenOnesAreLeftAlone() {
        double[] along = Steer.settle(10.0, 0.0);
        assertEquals(10.0, along[0], 0.0);
        assertEquals(0.0, along[1], 0.0);
        double[] uneven = Steer.settle(3.0, -1.0);
        assertEquals(3.0, uneven[0], 0.0);
        assertEquals(-1.0, uneven[1], 0.0);
    }
}
