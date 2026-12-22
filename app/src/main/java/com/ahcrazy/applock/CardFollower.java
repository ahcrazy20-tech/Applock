package com.ahcrazy.applock;

import android.graphics.Rect;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.VisibleForTesting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Keeps the covers on their cards. It has its own thread, so it goes on while {@link RecentsGuard}
 * searches the screen, which can take longer than a whole swipe.
 */
final class CardFollower {

    private static final String SAMSUNG_LAUNCHER = "com.sec.android.app.launcher";
    /** While cards move. The launcher answers once per frame at best, which sets the real pace. */
    private static final long MOVING_MS = 3L;
    private static final long STILL_MS = 16L;
    /** Nobody is touching the cards, so asking less often saves battery. */
    private static final long RESTING_MS = 40L;
    private static final long MOVING_FOR_MS = 150L;
    private static final long RESTING_AFTER_MS = 2_000L;

    private final RecentsCover cover;
    private final Runnable onCardGone;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("AppLockCovers");
    private final Handler worker;
    private final Runnable follow = this::follow;
    private volatile boolean stopped;
    private volatile long movedAtMs;

    // Worker thread only.
    private List<RecentsScanner.Card> cards = Collections.emptyList();
    private List<RecentsScanner.Card> others = Collections.emptyList();
    private RecentsCover.Box everything;
    private Rect screen = new Rect();
    /** Shape of a card that was completely on screen, or 0. */
    private float widthPerHeight;
    private int round;

    /** @param onCardGone called on the worker thread when a covered card no longer exists */
    CardFollower(RecentsCover cover, Runnable onCardGone) {
        this.cover = cover;
        this.onCardGone = onCardGone;
        thread.start();
        worker = new Handler(thread.getLooper());
    }

    /**
     * Follows these cards from now on, in place of earlier ones.
     *
     * @param coverAll hide the whole screen as well, because the cards cannot be told apart
     */
    void follow(RecentsScanner.Result result, Rect currentScreen, boolean coverAll) {
        worker.post(() -> {
            if (cards.isEmpty()) {
                movedAtMs = SystemClock.uptimeMillis(); // Just appeared, so still on the way in.
            }
            if (!currentScreen.equals(screen)) {
                screen = currentScreen;
                widthPerHeight = 0f;
            }
            cards = result.locked;
            others = result.others;
            everything = coverAll ? new RecentsCover.Box(screen, null, screen, 0L, false) : null;
            // What Android remembers of the bounds can be old, so ask before anything is drawn.
            for (RecentsScanner.Card card : cards) {
                sample(card);
            }
            worker.removeCallbacks(follow);
            follow();
        });
    }

    /** @param ready keep the empty window, so the next cover appears without delay */
    void release(boolean ready) {
        worker.post(() -> {
            worker.removeCallbacks(follow);
            cards = Collections.emptyList();
            others = Collections.emptyList();
            main.post(() -> {
                RecentsGuard.shown = Collections.emptyList();
                if (stopped || !ready) {
                    cover.remove();
                } else {
                    cover.show(Collections.emptyList());
                }
            });
        });
    }

    void pause() {
        worker.post(() -> worker.removeCallbacks(follow));
    }

    /** The user may have touched the cards. */
    void wake() {
        worker.post(() -> {
            long now = SystemClock.uptimeMillis();
            if (!cards.isEmpty() && now - movedAtMs > RESTING_AFTER_MS) {
                movedAtMs = now;
                worker.removeCallbacks(follow);
                follow();
            }
        });
    }

    boolean isMoving() {
        return SystemClock.uptimeMillis() - movedAtMs < MOVING_FOR_MS;
    }

    /** Main thread. */
    void stop() {
        stopped = true;
        thread.quitSafely();
        main.removeCallbacksAndMessages(null);
        cover.remove();
    }

    private void follow() {
        if (stopped) {
            return;
        }
        boolean gone = !sampleCards();
        List<RecentsCover.Box> boxes = boxes();
        main.post(() -> {
            if (!stopped) {
                cover.show(boxes);
                RecentsGuard.shown = boxes;
            }
        });
        if (gone) {
            onCardGone.run();
        }
        if (!cards.isEmpty()) {
            long still = SystemClock.uptimeMillis() - movedAtMs;
            worker.postDelayed(follow, still < MOVING_FOR_MS ? MOVING_MS
                    : still < RESTING_AFTER_MS ? STILL_MS : RESTING_MS);
        }
    }

    /**
     * Each question can take the launcher one frame, so only those that matter now are asked every
     * time: covered cards on screen or about to enter it. The rest takes turns.
     *
     * @return false when a covered card no longer exists; it is forgotten
     */
    private boolean sampleCards() {
        round++;
        List<RecentsScanner.Card> near = new ArrayList<>();
        List<RecentsScanner.Card> far = new ArrayList<>();
        List<RecentsScanner.Card> alive = new ArrayList<>();
        for (RecentsScanner.Card card : cards) {
            if (!card.visible && !isNearScreen(whole(card.bounds))) {
                far.add(card);
            } else if (!sample(card)) {
                continue;
            }
            alive.add(card);
        }
        boolean complete = alive.size() == cards.size();
        cards = alive;
        for (RecentsScanner.Card other : others) {
            (isOverACover(other, true) ? near : far).add(other);
        }
        sampleOne(near, round);
        if (near.isEmpty() || round % 2 == 0) {
            sampleOne(far, round / 2);
        }
        return complete;
    }

    private void sampleOne(List<RecentsScanner.Card> all, int turn) {
        if (!all.isEmpty()) {
            RecentsScanner.Card card = all.get(turn % all.size());
            if (!sample(card)) {
                card.visible = false;
            }
        }
    }

    private boolean sample(RecentsScanner.Card card) {
        long asked = SystemClock.uptimeMillis();
        if (!card.node.refresh()) {
            return false;
        }
        Rect now = new Rect();
        card.node.getBoundsInScreen(now);
        android.util.Log.i("RecentsCoverTest", "TIME ask " + asked + " took "
                + (SystemClock.uptimeMillis() - asked) + " " + card.packageName + " " + now.left + ".." + now.right
                + " " + card.node.isVisibleToUser());
        card.sampledAtMs = SystemClock.uptimeMillis();
        card.visible = card.node.isVisibleToUser();
        if (!now.equals(card.bounds)) {
            card.bounds = now;
            movedAtMs = card.sampledAtMs;
        }
        if (card.visible && now.left > 0 && now.right < screen.width() && now.height() > 0) {
            widthPerHeight = now.width() / (float) now.height();
        }
        return true;
    }

    private List<RecentsCover.Box> boxes() {
        List<RecentsCover.Box> boxes = new ArrayList<>();
        for (RecentsScanner.Card card : cards) {
            if (!card.visible) {
                continue;
            }
            RecentsCover.Box box = box(card);
            boxes.add(box);
            for (RecentsScanner.Card other : others) {
                if (other.visible && isOver(other, card, false)) {
                    box.above.add(box(other));
                }
            }
        }
        if (everything != null) {
            boxes.add(everything);
        }
        return boxes;
    }

    private boolean isOverACover(RecentsScanner.Card other, boolean soon) {
        for (RecentsScanner.Card card : cards) {
            if (card.visible && isOver(other, card, soon)) {
                return true;
            }
        }
        return false;
    }

    private boolean isOver(RecentsScanner.Card other, RecentsScanner.Card card, boolean soon) {
        if (card.order < 0 || other.order <= card.order) {
            return false;
        }
        Rect reach = whole(card.bounds);
        if (soon) {
            reach.inset(-reach.width() / 2, 0);
        }
        return Rect.intersects(reach, whole(other.bounds));
    }

    private boolean isNearScreen(Rect bounds) {
        int reach = screen.width() / 2;
        return bounds.left < screen.width() + reach && bounds.right > -reach;
    }

    private RecentsCover.Box box(RecentsScanner.Card card) {
        Rect bounds = whole(card.bounds);
        CharSequence launcher = card.node.getPackageName();
        boolean iconOnTop = launcher != null && SAMSUNG_LAUNCHER.contentEquals(launcher)
                && RecentsCover.hasIconOnTop(bounds, screen);
        return new RecentsCover.Box(bounds, card.packageName, card.node, card.sampledAtMs, iconOnTop);
    }

    private Rect whole(Rect bounds) {
        return whole(bounds, screen.width(), widthPerHeight);
    }

    /**
     * Android cuts the bounds of a card off at the edge of the screen. This adds the missing part,
     * so that the cover slides out instead of shrinking. Only ever adds space outside the screen.
     */
    @VisibleForTesting
    static Rect whole(Rect bounds, int screenWidth, float widthPerHeight) {
        Rect whole = new Rect(bounds);
        int width = Math.max(bounds.width(), Math.round(bounds.height() * widthPerHeight));
        if (bounds.left <= 0 && bounds.right < screenWidth) {
            whole.left = bounds.right - width;
        } else if (bounds.left > 0 && bounds.right >= screenWidth) {
            whole.right = bounds.left + width;
        }
        return whole;
    }
}
