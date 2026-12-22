package com.ahcrazy.applock;

/**
 * Turns positions that arrive late and unevenly into smooth motion. The launcher answers questions
 * about a card only now and then, so between two answers the card is assumed to go on as before,
 * slowing down until the next answer. Positions are left, top, right and bottom in pixels.
 */
final class MotionTrack {

    /** The launcher draws less often than it is asked; an unchanged answer this soon says nothing. */
    private static final long SAME_FRAME_MS = 24L;
    /** After a longer silence the distance no longer tells the current speed. */
    private static final long STALE_MS = 400L;
    /** How long a card is trusted to keep moving without a new answer; longer if answers are slow. */
    private static final float MIN_COAST_MS = 60f;
    private static final float MAX_COAST_MS = 180f;
    private static final float NEW_SPEED = 0.7f;
    private static final float CATCH_UP = 0.7f;
    private static final float SETTLED_PX = 0.5f;

    final float[] shown = new float[4];
    private final float[] sampled = new float[4];
    private final float[] speed = new float[4];
    private long sampledAtMs;
    private float coastMs = MIN_COAST_MS;

    MotionTrack(float[] at, long timeMs) {
        System.arraycopy(at, 0, shown, 0, 4);
        System.arraycopy(at, 0, sampled, 0, 4);
        sampledAtMs = timeMs;
    }

    /** The launcher said that the card was {@code at} this position at {@code timeMs}. */
    void sample(float[] at, long timeMs) {
        long passed = timeMs - sampledAtMs;
        boolean same = java.util.Arrays.equals(at, sampled);
        if (passed <= 0L || (same && passed < SAME_FRAME_MS)) {
            return;
        }
        for (int i = 0; i < 4; i++) {
            float now = passed > STALE_MS ? 0f : (at[i] - sampled[i]) / passed;
            speed[i] = same ? 0f : speed[i] * (1f - NEW_SPEED) + now * NEW_SPEED;
            sampled[i] = at[i];
        }
        coastMs = Math.max(MIN_COAST_MS, Math.min(MAX_COAST_MS, passed * 1.5f));
        sampledAtMs = timeMs;
    }

    /**
     * Moves {@link #shown} to where the card should be at {@code timeMs}. Call once per frame.
     *
     * @return true while it is still moving, so another frame is needed
     */
    boolean advance(long timeMs) {
        float passed = Math.max(0L, timeMs - sampledAtMs);
        float reach = coastMs * (1f - (float) Math.exp(-passed / coastMs));
        boolean moving = false;
        for (int i = 0; i < 4; i++) {
            float left = sampled[i] + speed[i] * reach - shown[i];
            if (Math.abs(left) < SETTLED_PX) {
                shown[i] += left;
            } else {
                shown[i] += left * CATCH_UP;
                moving = true;
            }
            moving |= speed[i] != 0f && passed < STALE_MS;
        }
        return moving;
    }
}
