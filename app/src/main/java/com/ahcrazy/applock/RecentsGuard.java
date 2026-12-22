package com.ahcrazy.applock;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.res.Resources;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * Covers the previews of locked apps while the open-apps screen is showing. Android draws those
 * previews from pictures it took itself and gives other apps no way to blank them, so a cover on
 * top is the only option. Only windows of the launcher are ever read.
 */
final class RecentsGuard {

    private static final String TAG = "RecentsGuard";
    private static final long FOLLOW_MS = 16L;
    /** While cards move. The launcher answers once per frame at best, which sets the real pace. */
    private static final long FOLLOW_MOVING_MS = 3L;
    /** Covered cards are known; this only finds new ones. */
    private static final long RESCAN_MS = 250L;
    private static final long RESCAN_EMPTY_MS = 100L;
    /** A search takes long enough to be seen as a jerk, so it waits until the cards are still. */
    private static final long STILL_MS = 150L;
    /** Nobody is touching the cards, so asking less often saves battery. */
    private static final long RESTING_MS = 2_000L;
    private static final long FOLLOW_RESTING_MS = 40L;
    private static final long RESCAN_MOVING_MS = 1_500L;
    /** Every so many searches the launcher itself is asked, not what Android remembers of it. */
    private static final int FRESH_EVERY = 4;
    /** Looks after a trigger, because the screen may still be on its way in. */
    private static final long[] LOOK_AGAIN_MS = {40L, 80L, 120L, 200L, 400L};
    /** The launcher is on screen already, so the cards can appear at any moment. */
    private static final long LAUNCHER_LOOK_MS = 50L;
    private static final int LAUNCHER_LOOKS = 16;
    /** Looks that a change inside the launcher is worth; each further change brings new ones. */
    private static final int CONTENT_LOOKS = 4;
    /** After this many looks in vain an animated widget is the likely cause, so look less often. */
    private static final int CALM_AFTER_LOOKS = 40;
    private static final long CALM_LOOK_MS = 200L;
    /** A change after this much silence is new, not one more step of an animation. */
    private static final long QUIET_MS = 1_000L;
    /** An open menu or a tip hides the cards from a normal search of the window, but not from this one. */
    private static final String CONTAINER_ID = ":id/overview_panel";
    private static final String SAMSUNG_LAUNCHER = "com.sec.android.app.launcher";
    private static final long UNREADABLE_MS = 400L;

    /** What the last open-apps screen looked like, for the status report. Names no apps. */
    private static volatile String lastResult = "not seen yet";
    /** Boxes on screen right now; read by tests. */
    static volatile List<RecentsCover.Box> shown = Collections.emptyList();

    /** Searches of the screen since the start; read by tests. */
    static volatile int totalLooks;

    private final AccessibilityService service;
    private final Supplier<LockRules> rules;
    private final LockedAppLabels labels;
    private final RecentsCover cover;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("AppLockRecents");
    private final Handler worker;
    private final Runnable look = this::look;
    private final Runnable follow = this::follow;
    private final String recentsPackage = recentsPackage();

    private final AtomicBoolean triggerQueued = new AtomicBoolean();
    private final AtomicBoolean contentQueued = new AtomicBoolean();
    private volatile boolean stopped;
    private volatile Set<String> launchers = Collections.emptySet();
    private volatile String windowClass = "";

    // Worker thread only.
    private boolean screenOn = true;
    private int looks;
    /** Looks at the launcher without finding the open-apps screen, since the last real trigger. */
    private int looksInVain;
    private long lastLookMs;
    /** When the next look is due, or 0 when none is planned. */
    private long nextLookMs;
    private List<RecentsScanner.Card> cards = Collections.emptyList();
    private List<RecentsScanner.Card> others = Collections.emptyList();
    private int nextOther;
    private long movedAtMs;
    /** A covered card disappeared since the last search. */
    private boolean cardGone;
    private long scannedAtMs;
    private int scans;
    /** Launcher that keeps its cards in the container, so the rest of its window can be skipped. */
    private String containerLauncher = "";
    private long unreadableSinceMs;
    private boolean missed;
    private boolean launcherVisible;
    private boolean covering;
    private long triggeredAtMs;
    private long delayMs;

    RecentsGuard(AccessibilityService service, Supplier<LockRules> rules) {
        this.service = service;
        this.rules = rules;
        labels = new LockedAppLabels(service);
        cover = new RecentsCover(service);
        thread.start();
        worker = new Handler(thread.getLooper());
        worker.post(this::lockedLabels);
    }

    private Map<String, String> lockedLabels() {
        Set<String> apps = rules.get().lockedAppsNow();
        cover.prepare(apps);
        return labels.get(apps);
    }

    /** For tests: the colour that the cover of an app has. */
    int coverColor(String packageName) {
        return cover.background(packageName);
    }

    static String lastResult() {
        return lastResult;
    }

    boolean isLauncher(String packageName) {
        return packageName.equals(recentsPackage) || launchers.contains(packageName);
    }

    /** An app or the launcher came to the front. */
    void onWindowInFront(String className, Set<String> currentLaunchers) {
        windowClass = className;
        launchers = currentLaunchers;
        trigger();
    }

    /** Something changed that may have brought up the open-apps screen. */
    void trigger() {
        if (!stopped && isWanted() && triggerQueued.compareAndSet(false, true)) {
            worker.post(() -> {
                triggerQueued.set(false);
                looks = 0;
                looksInVain = 0;
                triggeredAtMs = SystemClock.uptimeMillis();
                if (screenOn && cards.isEmpty()) {
                    lookIn(lastLookMs + FOLLOW_MS - triggeredAtMs);
                } else if (screenOn && triggeredAtMs - movedAtMs > RESTING_MS) {
                    // A swipe may have begun.
                    movedAtMs = triggeredAtMs;
                    worker.removeCallbacks(follow);
                    worker.post(follow);
                }
            });
        }
    }

    /** Something inside the launcher changed; often only a widget, so this costs less. */
    void onContentChanged() {
        if (!stopped && isWanted() && contentQueued.compareAndSet(false, true)) {
            worker.post(() -> {
                contentQueued.set(false);
                looks = Math.min(looks, LAUNCHER_LOOKS - CONTENT_LOOKS);
                if (!screenOn || !cards.isEmpty()) {
                    return;
                }
                long now = SystemClock.uptimeMillis();
                if (now - lastLookMs > QUIET_MS) {
                    looksInVain = 0;
                }
                long due = Math.max(now, lastLookMs + launcherLookMs());
                if (nextLookMs == 0L) {
                    triggeredAtMs = now;
                }
                if (nextLookMs == 0L || nextLookMs > due) {
                    lookIn(due - now);
                }
            });
        }
    }

    /** Nothing is looked at while the screen is off. Covers stay, so none is missing afterwards. */
    void setScreenOn(boolean on) {
        if (stopped) {
            return;
        }
        worker.post(() -> {
            screenOn = on;
            worker.removeCallbacks(look);
            worker.removeCallbacks(follow);
            nextLookMs = 0L;
            if (on) {
                looks = 0;
                looksInVain = 0;
                triggeredAtMs = SystemClock.uptimeMillis();
                lookIn(0L);
            }
        });
    }

    private long launcherLookMs() {
        return looksInVain < CALM_AFTER_LOOKS ? LAUNCHER_LOOK_MS : CALM_LOOK_MS;
    }

    private void lookIn(long delayMs) {
        long delay = Math.max(0L, delayMs);
        worker.removeCallbacks(look);
        nextLookMs = SystemClock.uptimeMillis() + delay;
        worker.postDelayed(look, delay);
    }

    void stop() {
        stopped = true;
        thread.quitSafely();
        main.removeCallbacksAndMessages(null);
        shown = Collections.emptyList();
        cover.remove();
    }

    private boolean isWanted() {
        LockRules current = rules.get();
        return current.protectionEnabled && current.accessibilityEngineEnabled && current.hideInRecents
                && !current.lockedAppsNow().isEmpty();
    }

    private void look() {
        nextLookMs = 0L;
        if (stopped || !screenOn) {
            return;
        }
        lastLookMs = SystemClock.uptimeMillis();
        totalLooks++;
        RecentsScanner.Result result = isWanted() ? scan() : null;
        if (result == null) {
            if (!cards.isEmpty() && !missed) {
                // One failed look can happen in the middle of an animation; do not flicker.
                missed = true;
                lookIn(FOLLOW_MS);
                return;
            }
            cards = Collections.emptyList();
            others = Collections.emptyList();
            unreadableSinceMs = 0L;
            hide(launcherVisible);
            covering = false;
            if (launcherVisible) {
                looksInVain++;
            }
            if (looks < (launcherVisible ? LAUNCHER_LOOKS : LOOK_AGAIN_MS.length)) {
                lookIn(launcherVisible ? launcherLookMs() : LOOK_AGAIN_MS[looks]);
                looks++;
            }
            return;
        }
        missed = false;
        scannedAtMs = SystemClock.uptimeMillis();
        looks = 0;
        looksInVain = 0;
        if (cards.isEmpty()) {
            movedAtMs = scannedAtMs; // Just appeared, so still on the way in.
        }
        cards = result.locked;
        others = result.others;
        if (!covering) {
            covering = true;
            delayMs = scannedAtMs - triggeredAtMs;
        }
        lastResult = (result.readable ? "readable" : "not readable") + ", locked cards " + cards.size()
                + ", last event to cover " + delayMs + " ms";
        List<RecentsCover.Box> boxes = boxes();
        if (result.readable) {
            unreadableSinceMs = 0L;
        } else if (isRecentsClass()) {
            if (unreadableSinceMs == 0L) {
                unreadableSinceMs = scannedAtMs;
            } else if (scannedAtMs - unreadableSinceMs >= UNREADABLE_MS) {
                // No card says which app it is, so all of them have to be hidden.
                boxes.add(new RecentsCover.Box(screen(), null, TAG, scannedAtMs, false));
            }
        }
        show(boxes);
        worker.removeCallbacks(follow);
        if (cards.isEmpty() || cardGone) {
            lookIn(RESCAN_EMPTY_MS);
        } else {
            worker.postDelayed(follow, FOLLOW_MS);
        }
    }

    /** Moves the covers with their cards between two searches. */
    private void follow() {
        if (stopped || !screenOn) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        boolean still = now - movedAtMs >= STILL_MS;
        if (now - scannedAtMs >= (still ? RESCAN_MS : RESCAN_MOVING_MS)) {
            look();
            return;
        }
        List<RecentsCover.Box> boxes = boxes();
        show(boxes);
        if (cardGone) {
            look();
            return;
        }
        worker.postDelayed(follow, !still ? FOLLOW_MOVING_MS
                : now - movedAtMs < RESTING_MS ? FOLLOW_MS : FOLLOW_RESTING_MS);
    }

    /** Asks the launcher where the locked cards are now. Forgets those that no longer exist. */
    private List<RecentsCover.Box> boxes() {
        Rect screen = screen();
        List<RecentsCover.Box> boxes = new ArrayList<>();
        List<RecentsScanner.Card> alive = new ArrayList<>();
        for (RecentsScanner.Card card : cards) {
            if (!sample(card)) {
                continue;
            }
            alive.add(card);
            if (!card.visible) {
                continue;
            }
            RecentsCover.Box box = box(card, screen);
            boxes.add(box);
            for (RecentsScanner.Card other : others) {
                if (card.order >= 0 && other.order > card.order && isNear(card, other)
                        && sample(other) && other.visible && Rect.intersects(card.bounds, other.bounds)) {
                    box.above.add(box(other, screen));
                }
            }
        }
        cardGone = alive.size() < cards.size();
        cards = alive;
        if (cardGone) {
            scans = FRESH_EVERY - 1; // What Android remembers is out of date.
        }
        if (!cards.isEmpty() && !others.isEmpty()) {
            // One per round is enough to know which of them come near a locked card.
            nextOther = (nextOther + 1) % others.size();
            sample(others.get(nextOther));
        }
        return boxes;
    }

    private static boolean isNear(RecentsScanner.Card card, RecentsScanner.Card other) {
        Rect reach = new Rect(card.bounds);
        reach.inset(-card.bounds.width() / 2, 0);
        return Rect.intersects(reach, other.bounds);
    }

    private RecentsCover.Box box(RecentsScanner.Card card, Rect screen) {
        boolean iconOnTop = SAMSUNG_LAUNCHER.contentEquals(card.node.getPackageName() == null
                ? "" : card.node.getPackageName()) && RecentsCover.hasIconOnTop(card.bounds, screen);
        return new RecentsCover.Box(card.bounds, card.packageName, card.node, card.sampledAtMs, iconOnTop);
    }

    private boolean sample(RecentsScanner.Card card) {
        if (!card.node.refresh()) {
            return false;
        }
        Rect now = new Rect();
        card.node.getBoundsInScreen(now);
        card.sampledAtMs = SystemClock.uptimeMillis();
        card.visible = card.node.isVisibleToUser();
        if (!now.equals(card.bounds)) {
            card.bounds = now;
            movedAtMs = card.sampledAtMs;
        }
        return true;
    }

    /** @return null when the open-apps screen is not showing */
    private RecentsScanner.Result scan() {
        launcherVisible = false;
        try {
            Map<String, String> names = lockedLabels();
            for (AccessibilityWindowInfo window : service.getWindows()) {
                if (window.getType() == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
                        || window.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    continue;
                }
                AccessibilityNodeInfo root = window.getRoot();
                if (root == null || root.getPackageName() == null
                        || !isLauncher(root.getPackageName().toString())) {
                    continue;
                }
                launcherVisible = true;
                String launcher = root.getPackageName().toString();
                RecentsScanner.Result result = scanContainer(root, launcher, names);
                if (result == null && (isRecentsClass() || !launcher.equals(containerLauncher))) {
                    result = RecentsScanner.scan(root, screen(), names, isRecentsClass());
                }
                if (result != null && result.recents) {
                    return result;
                }
            }
        } catch (RuntimeException e) {
            // The launcher went away in the middle of the scan.
            Log.w(TAG, "Scan failed", e);
        }
        return null;
    }

    /** Quick, because only the part of the window with the cards is read, and nothing at home. */
    @Nullable
    private RecentsScanner.Result scanContainer(AccessibilityNodeInfo root, String launcher,
                                                Map<String, String> names) {
        for (AccessibilityNodeInfo container
                : root.findAccessibilityNodeInfosByViewId(launcher + CONTAINER_ID)) {
            boolean fresh = ++scans % FRESH_EVERY == 0;
            RecentsScanner.Result result = RecentsScanner.scan(container, screen(), names, false, fresh);
            if (!fresh && result.locked.isEmpty()) {
                result = RecentsScanner.scan(container, screen(), names, false, true);
            }
            if (result.recents) {
                if (!result.locked.isEmpty()) {
                    containerLauncher = launcher;
                }
                return result;
            }
        }
        return null;
    }

    private boolean isRecentsClass() {
        return windowClass.toLowerCase(Locale.ROOT).contains("recents");
    }

    private Rect screen() {
        Point size = new Point();
        service.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(size);
        return new Rect(0, 0, size.x, size.y);
    }

    private void show(List<RecentsCover.Box> boxes) {
        main.post(() -> {
            if (!stopped) {
                cover.show(boxes);
                shown = boxes;
            }
        });
    }

    /** @param ready keep the empty window, so the next cover appears without delay */
    private void hide(boolean ready) {
        main.post(() -> {
            shown = Collections.emptyList();
            if (stopped || !ready) {
                cover.remove();
            } else {
                cover.show(Collections.emptyList());
            }
        });
    }

    /** The package that draws the open-apps screen, also when another launcher is the home app. */
    private static String recentsPackage() {
        Resources system = Resources.getSystem();
        int id = system.getIdentifier("config_recentsComponentName", "string", "android");
        ComponentName component = id == 0 ? null : ComponentName.unflattenFromString(system.getString(id));
        return component == null ? "" : component.getPackageName();
    }
}
