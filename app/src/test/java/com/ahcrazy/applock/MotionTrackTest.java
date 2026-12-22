package com.ahcrazy.applock;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MotionTrackTest {

    private static final long FRAME_MS = 11L;

    private static float[] at(float left) {
        return new float[]{left, 200, left + 680, 1600};
    }

    /** A swipe at 2 pixels per ms, asked about only every third frame. */
    @Test
    public void staysOnTheCardBetweenAnswers() {
        MotionTrack track = new MotionTrack(at(0), 0L);
        float worst = 0f;
        for (long now = FRAME_MS; now <= 60 * FRAME_MS; now += FRAME_MS) {
            float real = 2f * now;
            if (now % (3 * FRAME_MS) == 0) {
                track.sample(at(real), now);
            }
            track.advance(now);
            if (now > 15 * FRAME_MS) {
                worst = Math.max(worst, Math.abs(track.shown[0] - real));
            }
        }
        // Showing only the last answer would be up to 44 pixels behind.
        assertTrue("off by " + worst, worst < 24f);
    }

    @Test
    public void comesToRestExactlyOnTheCard() {
        MotionTrack track = new MotionTrack(at(0), 0L);
        track.sample(at(60), 30L);
        track.advance(30L);
        for (long now = 60L; now < 600L; now += 30L) {
            track.sample(at(60), now);
            track.advance(now);
        }
        assertEquals(60f, track.shown[0], 0.01f);
        assertFalse(track.advance(600L));
    }

    @Test
    public void doesNotRunAwayWithoutAnswers() {
        MotionTrack track = new MotionTrack(at(0), 0L);
        track.sample(at(60), 30L);
        for (long now = 30L; now < 2_000L; now += FRAME_MS) {
            track.advance(now);
        }
        assertTrue(track.shown[0] < 60f + 2f * 60f);
        assertFalse(track.advance(2_000L));
    }

    @Test
    public void theSameAnswerWithinOneFrameDoesNotStopIt() {
        MotionTrack track = new MotionTrack(at(0), 0L);
        track.sample(at(40), 20L);
        track.sample(at(40), 25L);
        track.advance(40L);
        track.advance(40L);
        assertTrue(track.shown[0] > 40f);
    }

    /** A slow phone answers only every 150 ms. */
    @Test
    public void bridgesLongGapsOnSlowPhones() {
        MotionTrack track = new MotionTrack(at(0), 0L);
        float worst = 0f;
        for (long now = 10L; now <= 1_500L; now += 10L) {
            if (now % 150L == 0L) {
                track.sample(at(now), now);
            }
            track.advance(now);
            if (now > 450L) {
                worst = Math.max(worst, now - track.shown[0]);
            }
        }
        // Showing only the last answer would be 150 pixels behind.
        assertTrue("behind by " + worst, worst < 75f);
    }
}
