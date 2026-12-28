package com.taslim.rishuwidget;

/**
 * Pure falling-item physics (no Android deps, unit-testable):
 * simple top-to-down fall with sway/flutter and soft bounces.
 * The item never reacts to tap — the overlay is touch-through.
 * Units are dp and seconds.
 */
public final class FallPhysics {

    /** Hard cap on one item's life. */
    public static final long MAX_LIFETIME_MS = 30000L;

    public static final float GRAVITY_DP_S2 = 900f;
    public static final float TERMINAL_VY_DP_S = 190f;
    public static final float GENTLE_GRAVITY_DP_S2 = 55f;

    private FallPhysics() { }

    /** Initial downward speed for a motion style. */
    public static float startVy(String style) {
        if ("parachute".equals(style)) return 62f;
        if ("bounce".equals(style)) return 118f;
        if ("leaf".equals(style)) return 78f;
        return 88f; // bubble
    }

    /**
     * Vertical velocity after dt seconds. While bouncing back up
     * (vy < 0) real gravity applies; during the gentle fall only
     * slight acceleration up to terminal speed.
     */
    public static float nextVy(float vy, float dtSeconds) {
        if (dtSeconds <= 0f) return vy;
        float g = vy < 0f ? GRAVITY_DP_S2 : GENTLE_GRAVITY_DP_S2;
        float next = vy + g * dtSeconds;
        if (next > TERMINAL_VY_DP_S) next = TERMINAL_VY_DP_S;
        return next;
    }

    /** Y position after dt seconds at velocity vy. */
    public static float nextY(float y, float vy, float dtSeconds) {
        return y + vy * dtSeconds;
    }

    /** Bounce: reverse and dampen downward velocity at the floor. */
    public static float bounceVy(float vy) {
        return vy > 0f ? -vy * 0.42f : vy;
    }

    public static boolean isExpired(long startMs, long deadlineMs, long nowMs) {
        return nowMs >= deadlineMs || nowMs - startMs >= MAX_LIFETIME_MS;
    }
}
