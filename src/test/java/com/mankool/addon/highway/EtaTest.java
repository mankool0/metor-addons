package com.mankool.addon.highway;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EtaTest {

    @Test
    void underAMinuteInSeconds() {
        assertEquals("About 10 seconds", Eta.about(0.0));
        assertEquals("About 10 seconds", Eta.about(4.7));
        assertEquals("About 40 seconds", Eta.about(44.0));
    }

    @Test
    void aboutAMinute() {
        assertEquals("About a minute", Eta.about(50.0));
        assertEquals("About a minute", Eta.about(89.9));
    }

    @Test
    void minutesUpToAnHour() {
        assertEquals("About 2 minutes", Eta.about(90.0));
        assertEquals("About 3 minutes", Eta.about(196.0));
        assertEquals("About 26 minutes", Eta.about(1531.0));
        assertEquals("About 59 minutes", Eta.about(59.4 * 60));
    }

    @Test
    void hoursAndMinutesPastThat() {
        assertEquals("About 1 hour", Eta.about(59.6 * 60));
        assertEquals("About 1 hour 5 minutes", Eta.about(4000.0));
        assertEquals("About 1 hour 25 minutes", Eta.about(85 * 60 + 40));
        assertEquals("About 3 hours", Eta.about(3 * 3600 + 60));
        // A long way at the default speed: 3.7 million blocks at 45 a second.
        assertEquals("About 22 hours 50 minutes", Eta.about(3_700_000 / 45.0));
    }
}
