package com.mankool.addon.highway;

/** A destination coordinate as typed into a text setting. */
public final class Coordinate {

    /** The world border. */
    public static final int LIMIT = 30_000_000;

    private Coordinate() {}

    /**
     * The characters a coordinate box takes. Meteor asks with the text before each key typed, and again, when the
     * value is set or loaded, with the whole value for each of its characters: so a minus is let through wherever it
     * stands, and {@link #parse} says whether the whole is a number.
     */
    public static boolean allowed(String text, char c) {
        return Character.isDigit(c) || c == '-';
    }

    /** The whole number typed, within the world; NaN if it is not one. */
    public static double parse(String text) {
        try {
            int v = Integer.parseInt(text.trim());
            return Math.abs(v) <= LIMIT ? v : Double.NaN;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }
}
