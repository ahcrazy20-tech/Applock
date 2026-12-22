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
import android.os.Looper;
import android.view.View;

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
import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertFalse;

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

    private void open(Class<? extends Activity> screen, String name) throws Exception {
        Intent intent = new Intent(context, screen)
                .putExtra(UnlockActivity.EXTRA_LOCKED_PACKAGE, "com.example.chat");
        Activity activity = Robolectric.buildActivity(screen, intent).setup().get();
        assertFalse(name + " closed itself", activity.isFinishing());
        // Lets background loading and the opening animations finish first.
        for (int i = 0; i < 20; i++) {
            Thread.sleep(20);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        }
        View view = activity.getWindow().getDecorView();
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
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
        open(AppSelectionActivity.class, "apps");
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
