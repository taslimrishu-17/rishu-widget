package com.taslim.rishuwidget;

/**
 * Pure falling-item physics (no Android deps, unit-testable):
 * simple top-to-down fall; a tap tosses the item upward once and
 * gravity brings it back down to continue falling out.
 * Units are dp and seconds.
 */
public final class FallPhysics {

    /** Hard cap on one item's life, however often it is tapped. */
    public static final long MAX_LIFETIME_MS = 30000L;
    /** Extra life granted by one tap (still under the hard cap). */
    public static final long TAP_BONUS_MS = 12000L;

    public static final float GRAVITY_DP_S2 = 900f;
    public static final float TOSS_VY_DP_S = -520f;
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
     * Vertical velocity after dt seconds. While tossed (moving up or
     * just tossed) real gravity applies; during the gentle fall only
     * slight acceleration up to terminal speed.
     */
    public static float nextVy(float vy, float dtSeconds, boolean tossed) {
        if (dtSeconds <= 0f) return vy;
        float g = tossed ? GRAVITY_DP_S2 : GENTLE_GRAVITY_DP_S2;
        float next = vy + g * dtSeconds;
        if (!tossed && next > TERMINAL_VY_DP_S) next = TERMINAL_VY_DP_S;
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

    /** Lifetime deadline after a tap: now+bonus, capped at start+30s. */
    public static long deadlineAfterTap(long startMs, long nowMs) {
        return Math.min(startMs + MAX_LIFETIME_MS, nowMs + TAP_BONUS_MS);
    }

    public static boolean isExpired(long startMs, long deadlineMs, long nowMs) {
        return nowMs >= deadlineMs || nowMs - startMs >= MAX_LIFETIME_MS;
    }
}
