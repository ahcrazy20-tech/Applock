package com.ahcrazy.applock;

import android.app.Activity;
import android.app.AppOpsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ApplicationProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowSettings;

import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;

/** Opens every screen in both languages and themes; images go to build/screens for review. */
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScreensTest {

    @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
    public static List<String> variants() {
        return Arrays.asList("en-notnight", "ar-night");
    }

    @ParameterizedRobolectricTestRunner.Parameter
    public String variant;

    private Context context;

    @Before
    public void setUp() {
        String[] parts = variant.split("-");
        RuntimeEnvironment.setQualifiers(parts[0] + "-w400dp-h800dp-" + parts[1] + "-xhdpi");
        context = ApplicationProvider.getApplicationContext();
        AppLockSettings.resetForTests();
        AdminSession.end();
        installApps("Bank", "Camera", "Chat", "Gallery", "Mail", "Maps");
    }

    @After
    public void tearDown() {
        AppLockSettings.resetForTests();
        AdminSession.end();
    }

    private Activity open(Class<? extends Activity> screen, String name) throws Exception {
        Intent intent = new Intent(context, screen)
                .putExtra(UnlockActivity.EXTRA_LOCKED_PACKAGE, "com.example.chat");
        Activity activity = Robolectric.buildActivity(screen, intent).setup().get();
        assertFalse(name + " closed itself", activity.isFinishing());
        // Lets background loading and the opening animations finish first.
        for (int i = 0; i < 20; i++) {
            Thread.sleep(20);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        }
        save(activity.getWindow().getDecorView(), name);
        return activity;
    }

    private void save(View view, String name) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        // List rows start their entrance with the first frame.
        for (int i = 0; i < 10; i++) {
            canvas.drawColor(Color.GRAY);
            view.draw(canvas);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        }
        File directory = new File("build/screens");
        assertFalse(!directory.isDirectory() && !directory.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(directory, name + "-" + variant + ".jpg"))) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out);
        }
    }

    private void installApps(String... names) {
        for (String name : names) {
            ActivityInfo activity = new ActivityInfo();
            activity.packageName = "com.example." + name.toLowerCase(Locale.ROOT);
            activity.name = activity.packageName + ".Main";
            activity.applicationInfo = new ApplicationInfo();
            activity.applicationInfo.packageName = activity.packageName;
            activity.applicationInfo.nonLocalizedLabel = name;
            ResolveInfo info = new ResolveInfo();
            info.activityInfo = activity;
            PackageInfo installed = new PackageInfo();
            installed.packageName = activity.packageName;
            installed.applicationInfo = activity.applicationInfo;
            Shadows.shadowOf(context.getPackageManager()).installPackage(installed);
            Shadows.shadowOf(context.getPackageManager()).setApplicationIcon(
                    activity.packageName, context.getDrawable(android.R.drawable.sym_def_app_icon));
            Shadows.shadowOf(context.getPackageManager()).addResolveInfoForIntent(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), info);
        }
    }

    /** Two locked previews as One UI places them, the left one partly under an unlocked one. */
    @Test
    public void recentsCover() throws Exception {
        RecentsCover cover = new RecentsCover(Robolectric.setupService(AppLockAccessibilityService.class));
        cover.prepare(new HashSet<>(Arrays.asList("com.example.chat", "com.example.bank")));
        RecentsCover.Box left = box("com.example.bank", -150, true);
        left.above.add(box("com.example.maps", 60, true));
        RecentsCover.Box right = box("com.example.chat", 300, true);
        RecentsCover.Box plain = new RecentsCover.Box(new Rect(450, 1200, 750, 1560),
                "com.example.chat", "plain", 0L, false);
        cover.show(Arrays.asList(left, right, plain));
        View view = cover.view();
        view.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, 800, 1600);
        Bitmap scratch = Bitmap.createBitmap(800, 1600, Bitmap.Config.ARGB_8888);
        for (int i = 0; i < 20; i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
            view.draw(new Canvas(scratch));
        }
        save(view, "recents-cover");
        assertEquals("visible preview stays free", 0, scratch.getPixel(200, 500));
        assertEquals(cover.background("com.example.chat"), scratch.getPixel(600, 300));
    }

    private static RecentsCover.Box box(String packageName, int left, boolean iconOnTop) {
        return new RecentsCover.Box(new Rect(left, 100, left + 480, 1127), packageName, packageName,
                0L, iconOnTop);
    }

    @Test
    public void icon() throws Exception {
        View view = new View(context);
        view.setBackground(context.getDrawable(R.mipmap.ic_launcher));
        view.layout(0, 0, 432, 432);
        save(view, "icon");
    }

    @Test
    public void firstStart() throws Exception {
        open(MainActivity.class, "first-start");
        open(PinSetupActivity.class, "pin-setup");
    }

    @Test
    public void afterThePinExists() throws Exception {
        AppLockSettings.setPin(context, "2580");
        AppLockSettings.setRecoveryCode(context, RecoveryCode.generate());
        open(MainActivity.class, "main");
        open(UnlockActivity.class, "unlock");
        open(RecoveryActivity.class, "recovery");
        AdminSession.grant();
        open(SettingsActivity.class, "settings");
        AdminSession.grant();
        AppLockSettings.setAppLocked(context, "com.example.chat", true);
        RecyclerView list = open(AppSelectionActivity.class, "apps").findViewById(R.id.appList);
        assertNotEquals("rows", 0, list.getChildCount());
        assertEquals("list is visible", 1f, list.getAlpha(), 0f);
        ShadowSettings.setCanDrawOverlays(true);
        Shadows.shadowOf(context.getSystemService(AppOpsManager.class)).setMode(
                AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(),
                context.getPackageName(), AppOpsManager.MODE_ALLOWED);
        open(MainActivity.class, "main-ready");
    }

    @Test
    public void patternAttemptsAndColours() throws Exception {
        AppLockSettings.setCredential(context, "12369", true);
        AppLockSettings.setAccent(context, 2);
        AttemptLog.clear(context);
        AttemptLog.add(context, 1_766_400_000_000L, context.getPackageName());
        open(UnlockActivity.class, "unlock-pattern");
        AdminSession.grant();
        open(PinSetupActivity.class, "pattern-setup");
        AdminSession.grant();
        open(AttemptsActivity.class, "attempts");
    }
}
