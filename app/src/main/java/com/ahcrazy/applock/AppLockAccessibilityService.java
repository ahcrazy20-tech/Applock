package com.ahcrazy.applock;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;

import androidx.core.content.ContextCompat;

/**
 * Event-driven lock engine: reacts to window changes instead of polling. While a protected app is
 * in front and not unlocked it looks again every second, so a lost event cannot leave it open.
 */
public class AppLockAccessibilityService extends AccessibilityService {

    private static final long RECHECK_MS = 1_000L;
    /** Time for the next screen to come up after the lock screen or the keyguard went away. */
    private static final long SETTLE_MS = 500L;

    /** Inside the launcher the open-apps screen can appear without any window event. */
    private static final int LAUNCHER_EVENTS =
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED | AccessibilityEvent.TYPE_VIEW_SCROLLED;

    /** A clock or another widget that only shows new text never brings up the open-apps screen. */
    private static final int TEXT_CHANGES = AccessibilityEvent.CONTENT_CHANGE_TYPE_TEXT
            | AccessibilityEvent.CONTENT_CHANGE_TYPE_CONTENT_DESCRIPTION;

    private static volatile AppLockAccessibilityService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable recheck = this::enforceForeground;
    private final Runnable settle = this::onScreensSettled;

    private LockRules.Watcher rules;
    private WindowClassifier classifier;
    private ForegroundDetector detector;
    private BroadcastReceiver screenReceiver;
    private RecentsGuard recents;
    private boolean watchingLauncher;

    /** Package in front, including AppLock itself. */
    private String foreground;
    /** Last package in front that was not AppLock: what a closing lock screen reveals. */
    private String lastOtherApp;

    /** True while the service is connected and can see app switches. */
    public static boolean isServiceConnected() {
        return instance != null;
    }

    /** For tests. */
    static int coverColor(String packageName) {
        return instance.recents.coverColor(packageName);
    }

    /** Called when the lock screen went away, in case the app behind it sends no event. */
    static void onLockScreenClosed() {
        AppLockAccessibilityService service = instance;
        if (service != null) {
            service.scheduleSettle();
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        cleanUp();
        rules = new LockRules.Watcher(this);
        classifier = new WindowClassifier(this);
        detector = new ForegroundDetector(this);
        recents = new RecentsGuard(this, rules::get);
        screenReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                    handler.removeCallbacks(recheck);
                    LockStateManager.getInstance().onScreenOff();
                    recents.setScreenOn(false);
                } else {
                    recents.setScreenOn(true);
                    scheduleSettle();
                }
            }
        };
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
        instance = this;
        AppLockService.wake();
        if (!AppLockService.isRunning()) {
            // The phone brings this service back by itself after it ended the process.
            ProtectionController.startIfEnabled(this);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (rules == null || event == null) {
            return;
        }
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            recents.trigger();
            return;
        }
        if (event.getPackageName() == null) {
            return;
        }
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (recents.isLauncher(event.getPackageName().toString())) {
                onLauncherChanged(event);
            }
            return;
        }
        String packageName = event.getPackageName().toString();
        if (packageName.equals(getPackageName())) {
            foreground = packageName;
            return;
        }
        String className = event.getClassName() == null ? "" : event.getClassName().toString();
        switch (classifier.classify(packageName, className)) {
            case IGNORED:
                return;
            case AUXILIARY:
                if (!packageName.equals(foreground) && !isReallyInFront(packageName)) {
                    return;
                }
                break;
            default:
                break;
        }
        foreground = packageName;
        lastOtherApp = packageName;
        enforceForeground();
        recents.onWindowInFront(className, classifier.launchers());
        watchLauncher(recents.isLauncher(packageName));
    }

    private void onLauncherChanged(AccessibilityEvent event) {
        if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            recents.trigger();
        } else if (event.getContentChangeTypes() == 0 || (event.getContentChangeTypes() & ~TEXT_CHANGES) != 0) {
            recents.onContentChanged();
        }
    }

    /** Listens to the frequent events only while the launcher is in front, to save battery. */
    private void watchLauncher(boolean watch) {
        AccessibilityServiceInfo info = watch == watchingLauncher ? null : getServiceInfo();
        if (info != null) {
            watchingLauncher = watch;
            info.eventTypes = watch ? info.eventTypes | LAUNCHER_EVENTS : info.eventTypes & ~LAUNCHER_EVENTS;
            setServiceInfo(info);
        }
    }

    /**
     * A floating window or dialog of an app that did not seem to be in front. For protected apps
     * usage data decides; without that permission the safe answer is yes.
     */
    private boolean isReallyInFront(String packageName) {
        if (!rules.get().protects(packageName, getPackageName())) {
            return false;
        }
        String used = ForegroundDetector.hasPermission(this) ? detector.current() : null;
        return used == null || used.equals(packageName);
    }

    private void enforceForeground() {
        handler.removeCallbacks(recheck);
        if (rules == null || !rules.get().accessibilityEngineEnabled || LockEngine.isKeyguardShowing(this)) {
            return;
        }
        if (LockEngine.enforce(this, rules.get(), foreground)) {
            handler.postDelayed(recheck, RECHECK_MS);
        }
    }

    private void scheduleSettle() {
        handler.removeCallbacks(settle);
        handler.postDelayed(settle, SETTLE_MS);
    }

    private void onScreensSettled() {
        if (getPackageName().equals(foreground) && !AppLockApp.isOwnScreenVisible()
                && !LockStateManager.getInstance().isLockScreenVisible()) {
            foreground = lastOtherApp;
        }
        enforceForeground();
    }

    @Override
    public void onInterrupt() {
        // No feedback to interrupt.
    }

    @Override
    public boolean onUnbind(Intent intent) {
        cleanUp();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        cleanUp();
        super.onDestroy();
    }

    private void cleanUp() {
        instance = null;
        AppLockService.wake();
        handler.removeCallbacksAndMessages(null);
        watchingLauncher = false;
        if (recents != null) {
            recents.stop();
            recents = null;
        }
        if (rules != null) {
            rules.stop();
            rules = null;
        }
        if (screenReceiver != null) {
            unregisterReceiver(screenReceiver);
            screenReceiver = null;
        }
    }
}
