package com.mankool.addon.highway;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SteerTest {

    @Test
    void onTheLineItIsAllAlong() {
        double[] s = Steer.step(5, 0, 0, 0, 1, 0, 0.0, 3.0, Double.NaN, 0.5);
        assertEquals(3.0, s[0], 1e-9);
        assertEquals(0.0, s[1], 1e-9);
    }

    @Test
    void offTheLineItPullsBackAtMostThePull() {
        // Heading +X, two blocks left of it (negative z is the left).
        double[] s = Steer.step(5, -2, 0, 0, 1, 0, 0.0, 3.0, Double.NaN, 0.5);
        assertEquals(0.5, s[1], 1e-9);
        assertEquals(Math.sqrt(9 - 0.25), s[0], 1e-9);
    }

    @Test
    void itStopsAtTheStop() {
        double[] s = Steer.step(9, 0, 0, 0, 1, 0, 0.0, 3.0, 10.0, 0.5);
        assertEquals(1.0, s[0], 1e-9);
        s = Steer.step(11, 0, 0, 0, 1, 0, 0.0, 3.0, 10.0, 0.5);
        assertEquals(0.0, s[0], 1e-9);
    }

    @Test
    void anOffsetColumnIsHeldRightOfTheLine() {
        // Heading -Z (north): its right is +X (east).
        double[] s = Steer.step(0, 0, 0, 0, 0, -1, 1.5, 3.0, Double.NaN, 0.5);
        assertEquals(0.5, s[0], 1e-9);
    }

    @Test
    void longestFindsTheEdge() {
        assertEquals(2.0, Steer.longest(2.0, s -> true, 12), 1e-12);
        assertEquals(1.25, Steer.longest(2.0, s -> s <= 1.25, 20), 1e-5);
    }

    @Test
    void yawIsTheGames() {
        assertEquals(0.0f, Steer.yaw(0, 1), 1e-4);
        assertEquals(90.0f, Steer.yaw(-1, 0), 1e-4);
        assertEquals(-90.0f, Steer.yaw(1, 0), 1e-4);
    }

    @Test
    void aLegMeasuresAlongAndAcross() {
        Road r = new Road("r", 0, 0, 0, -1, null, 6, 0, 100, new double[0], new double[0], new Road.Stretch[0]);
        Route.Leg leg = new Route.Leg(r, 10, 60);
        assertEquals(50.0, leg.length, 1e-9);
        assertEquals(5.0, leg.along(0, -15), 1e-9);
        // Heading -Z (north): its right is +X (east).
        assertEquals(2.0, leg.across(2, -15), 1e-9);
        assertEquals(15.0, leg.tAt(5.0), 1e-9);
        Route.Leg back = new Route.Leg(r, 60, 10);
        assertEquals(55.0, back.tAt(5.0), 1e-9);
        assertEquals(1.0, back.uz, 1e-9);
    }
}
