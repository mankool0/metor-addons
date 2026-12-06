package com.mankool.addon.highway;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoordinateTest {

    /** As Meteor's StringSetting checks a value it is given: every character, against the whole value. */
    private static boolean settable(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (!Coordinate.allowed(value, value.charAt(i))) return false;
        }
        return true;
    }

    /** As Meteor's text box takes keys: each against the text before it. */
    private static String typed(String keys) {
        StringBuilder text = new StringBuilder();
        for (char c : keys.toCharArray()) {
            if (Coordinate.allowed(text.toString(), c)) text.append(c);
        }
        return text.toString();
    }

    @Test
    void aNegativeCoordinateCanBeSetAndLoaded() {
        assertTrue(settable("-3295500"));
        assertTrue(settable("3712000"));
        assertTrue(settable("0"));
    }

    @Test
    void onlyDigitsAndMinusAreTyped() {
        assertEquals("-3295500", typed("-3,295,500"));
        assertEquals("12", typed("1a2 "));
        assertFalse(settable("12.5"));
    }

    @Test
    void theWholeMustBeAWholeNumberInTheWorld() {
        assertEquals(-3_295_500, Coordinate.parse("-3295500"));
        assertEquals(42, Coordinate.parse(" 42 "));
        assertTrue(Double.isNaN(Coordinate.parse("")));
        assertTrue(Double.isNaN(Coordinate.parse("-")));
        assertTrue(Double.isNaN(Coordinate.parse("1-2")));
        assertTrue(Double.isNaN(Coordinate.parse("--5")));
        assertTrue(Double.isNaN(Coordinate.parse("30000001")));
        assertEquals(-30_000_000, Coordinate.parse("-30000000"));
    }
}
