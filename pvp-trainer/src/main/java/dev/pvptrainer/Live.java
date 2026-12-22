package dev.pvptrainer;

/** Shared between the client thread and the integrated server (same JVM, singleplayer only). */
public final class Live {
    private Live() {}
    public static volatile boolean active;
    public static volatile String title = "", tip = "", lastHit = "-", progress = "";
    public static volatile double distance = -1;
    public static volatile int combo;
    /** nanoTime of the latest thing the player should react to, or 0. */
    public static volatile long cueNanos;

    // Filled by the client, drained by the server.
    public static final java.util.Queue<double[]> swings = new java.util.concurrent.ConcurrentLinkedQueue<>(); // charge, nanos
    public static final java.util.Queue<long[]> cartSteps = new java.util.concurrent.ConcurrentLinkedQueue<>(); // step, nanos

    public static void reset() {
        lastHit = "-"; combo = 0; distance = -1; cueNanos = 0;
        swings.clear(); cartSteps.clear();
    }
}
