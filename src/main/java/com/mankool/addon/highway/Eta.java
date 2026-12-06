package com.mankool.addon.highway;

import java.util.Locale;

/** How long a flight will take, in words. */
public final class Eta {

    private Eta() {}

    /** "About 40 seconds", "About a minute", "About 7 minutes", "About 1 hour 25 minutes", "About 3 hours". */
    public static String about(double seconds) {
        if (seconds < 50.0) return String.format(Locale.ROOT, "About %d seconds", Math.max(10, Math.round(seconds / 10.0) * 10));
        if (seconds < 90.0) return "About a minute";
        long minutes = Math.round(seconds / 60.0);
        if (minutes < 60) return String.format(Locale.ROOT, "About %d minutes", minutes);
        // To five minutes, past the hour.
        long rounded = Math.round(seconds / 300.0) * 5;
        long h = rounded / 60, m = rounded % 60;
        String hours = h == 1 ? "1 hour" : h + " hours";
        return m == 0 ? "About " + hours : String.format(Locale.ROOT, "About %s %d minutes", hours, m);
    }
}
