package com.ahcrazy.applock;

import android.accessibilityservice.AccessibilityService;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Runs on an emulator with the real launcher: the preview of a locked app must be covered. */
@RunWith(AndroidJUnit4.class)
public class RecentsCoverTest {

    private static final String TAG = "RecentsCoverTest";
    private static final String LOCKED = "com.android.settings";

    private Context context;
    private UiAutomation automation;

    @Before
    public void setUp() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        context = instrumentation.getTargetContext();
        automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        automation.setServiceInfo(windowsInfo());
        AppLockSettings.setAntiTamperEnabled(context, false);
        AppLockSettings.setHideInRecentsEnabled(context, true);
        AppLockSettings.setAppLocked(context, LOCKED, true);
        shell("settings put secure enabled_accessibility_services "
                + context.getPackageName() + "/" + AppLockAccessibilityService.class.getName());
        shell("settings put secure accessibility_enabled 1");
        waitFor("service connected", AppLockAccessibilityService::isServiceConnected);
        // The owner used the locked app, then moved on to another one.
        LockStateManager.getInstance().markAuthenticated(LOCKED, SystemClock.elapsedRealtime());
        launch(LOCKED);
        SystemClock.sleep(4000);
        // Any other app will do; this one is on every emulator image.
        context.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CONTACTS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        SystemClock.sleep(4000);
    }

    @After
    public void tearDown() throws Exception {
        automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
        shell("settings delete secure enabled_accessibility_services");
        AppLockSettings.setAppLocked(context, LOCKED, false);
    }

    private android.accessibilityservice.AccessibilityServiceInfo windowsInfo() {
        android.accessibilityservice.AccessibilityServiceInfo info = automation.getServiceInfo();
        info.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                | android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        return info;
    }

    private void launch(String packageName) {
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(packageName);
        assertTrue(packageName + " is missing", intent != null);
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private String shell(String command) throws Exception {
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(
                automation.executeShellCommand(command))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
                out.write(buffer, 0, n);
            }
            return out.toString();
        }
    }

    private void waitFor(String what, BooleanSupplier condition) {
        long end = SystemClock.uptimeMillis() + 10_000L;
        while (!condition.getAsBoolean()) {
            if (SystemClock.uptimeMillis() > end) {
                dump(what);
                throw new AssertionError("Timed out: " + what + "; recents " + RecentsGuard.lastResult());
            }
            SystemClock.sleep(20);
        }
    }

    private boolean lockedCovered() {
        List<RecentsCover.Box> boxes = RecentsGuard.shown;
        return boxes.stream().anyMatch(box -> LOCKED.equals(box.packageName));
    }

    private boolean coverIsDrawn() {
        List<RecentsCover.Box> boxes = RecentsGuard.shown;
        Bitmap screen = automation.takeScreenshot();
        if (boxes.isEmpty() || screen == null) {
            return false;
        }
        Rect area = boxes.get(0).bounds;
        int x = Math.max(2, Math.min(screen.getWidth() - 2, area.centerX()));
        return screen.copy(Bitmap.Config.ARGB_8888, false).getPixel(x, area.top + area.height() / 8)
                == AppLockAccessibilityService.coverColor(boxes.get(0).packageName);
    }

    /** What is really on the display, not what AppLock believes it drew. */
    private void assertCoverIsOnScreen(String name) {
        SystemClock.sleep(1000);
        dump(name);
        Bitmap screen = automation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false);
        assertTrue("covered", lockedCovered());
        for (RecentsCover.Box box : RecentsGuard.shown) {
            Rect visible = new Rect(box.bounds);
            assertTrue(visible.intersect(0, 0, screen.getWidth(), screen.getHeight()));
            for (int step = 1; step < 10; step++) {
                int x = visible.left + visible.width() * step / 10;
                int y = visible.top + visible.height() / 8;
                assertEquals("pixel " + x + "," + y, AppLockAccessibilityService.coverColor(box.packageName), screen.getPixel(x, y));
            }
        }
    }

    @Test
    public void previewIsCoveredFromAnApp() {
        long start = SystemClock.uptimeMillis();
        automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS);
        waitFor("cover from an app", this::lockedCovered);
        long decided = SystemClock.uptimeMillis() - start;
        waitFor("cover drawn", this::coverIsDrawn);
        Log.i(TAG, "Covered after ms: " + decided + ", drawn: " + (SystemClock.uptimeMillis() - start)
                + "; " + RecentsGuard.lastResult());
        assertCoverIsOnScreen("from-app");
        automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
        waitFor("cover gone at home", () -> RecentsGuard.shown.isEmpty());
    }

    @Test
    public void previewIsCoveredFromHomeAndWhileSwiping() throws Exception {
        automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
        SystemClock.sleep(3000);
        assertTrue("nothing is covered at home", RecentsGuard.shown.isEmpty());
        int looks = RecentsGuard.totalLooks;
        SystemClock.sleep(5000);
        looks = RecentsGuard.totalLooks - looks;
        Log.i(TAG, "Looks in 5 s at home: " + looks);
        assertTrue("home is searched all the time: " + looks, looks < 40);
        automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS);
        waitFor("cover from home", this::lockedCovered);
        assertCoverIsOnScreen("from-home");
        Thread swipe = new Thread(() -> {
            try {
                shell("input swipe 250 700 900 700 1500");
            } catch (Exception e) {
                Log.e(TAG, "swipe", e);
            }
        });
        swipe.start();
        for (int i = 0; i < 4; i++) {
            SystemClock.sleep(300);
            picture("during-swipe-" + i);
        }
        swipe.join();
        assertCoverIsOnScreen("after-swipe");
        // The same again without screenshots, which slow the emulator down.
        shell("input swipe 900 700 250 700 1500");
        SystemClock.sleep(1500);
        Log.i(TAG, "TIME quiet swipe");
        shell("input swipe 250 700 900 700 1500");
        SystemClock.sleep(1500);
        Log.i(TAG, "TIME quiet swipe done");
        assertTrue("the locked card is in the middle now", RecentsGuard.shown.stream().anyMatch(box ->
                LOCKED.equals(box.packageName) && box.bounds.contains(
                        context.getResources().getDisplayMetrics().widthPixels / 2, 1000)));
        for (RecentsCover.Box box : RecentsGuard.shown) {
            assertTrue("a box covers one card, not the screen",
                    box.bounds.width() < context.getResources().getDisplayMetrics().widthPixels);
        }
        automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
        waitFor("cover gone at home", () -> RecentsGuard.shown.isEmpty());
    }

    /** Right after its first start the launcher puts a tip over the cards, sooner or later. */
    @Test
    public void previewIsCoveredWhileTheLauncherShowsItsFirstTips() throws Exception {
        String launcher = context.getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME), 0).activityInfo.packageName;
        StringBuilder missed = new StringBuilder();
        for (int round = 0; round < 6; round++) {
            automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
            shell("pm clear " + launcher);
            SystemClock.sleep(4000);
            context.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CONTACTS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            SystemClock.sleep(2000);
            openRecents(launcher);
            SystemClock.sleep(4000);
            Log.i(TAG, "First tips, round " + round + ": covered " + lockedCovered() + ", "
                    + RecentsGuard.lastResult());
            if (!lockedCovered()) {
                missed.append(round).append(' ');
                dump("first-tips-" + round);
            }
        }
        assertEquals("rounds without a cover", "", missed.toString());
    }

    /** A launcher that is only just starting can miss the button, which says nothing about covers. */
    private void openRecents(String launcher) {
        for (int press = 0; press < 3; press++) {
            automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS);
            long end = SystemClock.uptimeMillis() + 6_000L;
            while (SystemClock.uptimeMillis() < end) {
                if (isRecentsOpen(launcher)) {
                    return;
                }
                SystemClock.sleep(200);
            }
            Log.i(TAG, "The open-apps screen did not open, press " + press);
        }
        dump("recents-not-open");
        throw new AssertionError("The open-apps screen does not open");
    }

    private boolean isRecentsOpen(String launcher) {
        for (AccessibilityWindowInfo window : automation.getWindows()) {
            AccessibilityNodeInfo root = window.getRoot();
            if (root == null || !launcher.contentEquals(String.valueOf(root.getPackageName()))) {
                continue;
            }
            for (AccessibilityNodeInfo panel
                    : root.findAccessibilityNodeInfosByViewId(launcher + ":id/overview_panel")) {
                if (panel.refresh() && panel.isVisibleToUser() && panel.getChildCount() > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    public void lockScreenComesUpOverALockedApp() throws Exception {
        AppLockSettings.setPin(context, "2580");
        automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
        SystemClock.sleep(3000);
        LockStateManager.getInstance().onScreenOff();
        long start = SystemClock.uptimeMillis();
        launch(LOCKED);
        waitFor("lock screen", LockStateManager.getInstance()::isLockScreenVisible);
        Log.i(TAG, "Lock screen after ms: " + (SystemClock.uptimeMillis() - start));
        AppLockSettings.prefs(context).edit().remove("pin_record").commit();
    }

    /** Leaves the screen and its view tree in the log, to see how a launcher is built. */
    private void dump(String name) {
        for (AccessibilityWindowInfo window : automation.getWindows()) {
            AccessibilityNodeInfo root = window.getRoot();
            if (root != null && String.valueOf(root.getPackageName()).contains("launcher")) {
                dump(root, "");
            }
        }
        picture(name);
    }

    private void picture(String name) {
        long shot = SystemClock.uptimeMillis();
        Bitmap screen = automation.takeScreenshot();
        Log.i(TAG, "TIME shot " + name + " " + shot + " took " + (SystemClock.uptimeMillis() - shot));
        Bitmap small = Bitmap.createScaledBitmap(screen.copy(Bitmap.Config.ARGB_8888, false), 360,
                360 * screen.getHeight() / screen.getWidth(), true);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        small.compress(Bitmap.CompressFormat.JPEG, 60, out);
        String image = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
        for (int i = 0; i < image.length(); i += 3000) {
            Log.i(TAG, "IMG " + name.replace(' ', '-') + " " + image.substring(i, Math.min(image.length(), i + 3000)));
        }
    }

    private void dump(AccessibilityNodeInfo node, String indent) {
        if (node == null) {
            return;
        }
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        Log.i(TAG, "TREE " + indent + node.getClassName() + " " + node.getViewIdResourceName() + " "
                + bounds.toShortString() + (node.isVisibleToUser() ? "" : " hidden")
                + " text=" + node.getText() + " desc=" + node.getContentDescription());
        for (int i = 0; i < node.getChildCount(); i++) {
            dump(node.getChild(i), indent + " ");
        }
    }
}
