package com.ahcrazy.applock;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.transition.TransitionManager;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Shows whether protection really works and walks the owner through what is still missing. */
public class MainActivity extends BaseActivity {

    static final String EXTRA_CHECK_UPDATES = "check_updates";

    private ViewGroup steps;
    /** Titles of the steps on screen, so coming back does not rebuild an unchanged list. */
    private final List<Integer> shownSteps = new ArrayList<>();
    private final List<Step> wantedSteps = new ArrayList<>();

    private static final class Step {
        final int title;
        final int description;
        final boolean optional;
        final Runnable action;

        Step(int title, int description, boolean optional, Runnable action) {
            this.title = title;
            this.description = description;
            this.optional = optional;
            this.action = action;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        steps = findViewById(R.id.steps);
        findViewById(R.id.btnSelectApps).setOnClickListener(v -> openSecure(AppSelectionActivity.class));
        findViewById(R.id.btnSettings).setOnClickListener(v -> openSecure(SettingsActivity.class));
        findViewById(R.id.btnCheckUpdates).setOnClickListener(v -> AppUpdater.checkForUpdates(this));
        findViewById(R.id.btnToggle).setOnClickListener(v -> PinGate.require(this, this::toggleProtection));
        if (savedInstanceState == null && getIntent().getBooleanExtra(EXTRA_CHECK_UPDATES, false)) {
            AppUpdater.checkForUpdates(this);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (AppLockSettings.hasPin(this)) {
            ProtectionController.startIfEnabled(this);
        }
        refresh();
        hideFromOpenApps();
    }

    /**
     * Once protection runs, AppLock leaves the open-apps screen, so neither "Close all" nor a swipe
     * can end it. During the setup it stays there, to come back to from the phone's settings.
     */
    private void hideFromOpenApps() {
        boolean hide = AppLockSettings.hasPin(this) && ProtectionHealth.check(this).stream()
                .allMatch(problem -> problem == ProtectionHealth.Problem.SERVICE_STOPPED);
        for (ActivityManager.AppTask task : getSystemService(ActivityManager.class).getAppTasks()) {
            ActivityManager.RecentTaskInfo info = task.getTaskInfo();
            if (info != null && info.baseIntent.getComponent() != null
                    && MainActivity.class.getName().equals(info.baseIntent.getComponent().getClassName())) {
                task.setExcludeFromRecents(hide);
            }
        }
    }

    private void openSecure(Class<?> screen) {
        PinGate.require(this, () -> startActivity(new Intent(this, screen)));
    }

    private void toggleProtection() {
        boolean enable = !AppLockSettings.isProtectionEnabled(this);
        if (!ProtectionController.setEnabled(this, enable)) {
            Toast.makeText(this, R.string.service_start_failed, Toast.LENGTH_LONG).show();
        }
        refresh();
    }

    private void refresh() {
        Set<ProtectionHealth.Problem> problems = ProtectionHealth.check(this);
        // The service was only just asked to start; it reports itself a moment later.
        problems.remove(ProtectionHealth.Problem.SERVICE_STOPPED);
        int lockedCount = AppLockSettings.getLockedApps(this).size();
        boolean off = problems.remove(ProtectionHealth.Problem.PROTECTION_OFF);
        boolean ready = problems.isEmpty() && lockedCount > 0;

        TextView title = findViewById(R.id.statusTitle);
        TextView detail = findViewById(R.id.statusDetail);
        if (!ready) {
            title.setText(R.string.status_setup);
            detail.setText(R.string.status_setup_detail);
        } else if (off) {
            title.setText(R.string.status_off);
            detail.setText(R.string.status_off_detail);
        } else {
            title.setText(R.string.status_on);
            detail.setText(getResources().getQuantityString(R.plurals.apps_locked, lockedCount, lockedCount));
        }
        findViewById(R.id.statusIcon).setActivated(ready && !off);
        ((TextView) findViewById(R.id.selectAppsDetail)).setText(
                getResources().getQuantityString(R.plurals.apps_locked, lockedCount, lockedCount));
        Button toggle = findViewById(R.id.btnToggle);
        toggle.setText(off ? R.string.turn_on : R.string.turn_off);
        toggle.setVisibility(ready || off ? View.VISIBLE : View.GONE);
        findViewById(R.id.btnSelectApps).setVisibility(
                AppLockSettings.hasPin(this) ? View.VISIBLE : View.GONE);
        findViewById(R.id.btnSettings).setVisibility(
                AppLockSettings.hasPin(this) ? View.VISIBLE : View.GONE);
        wantedSteps.clear();
        collectSteps(problems, lockedCount);
        showSteps();
    }

    private void collectSteps(Set<ProtectionHealth.Problem> problems, int lockedCount) {
        if (problems.contains(ProtectionHealth.Problem.NO_PIN)) {
            // Everything else needs the PIN, so it is the only step until it exists.
            addStep(R.string.step_pin_title, R.string.step_pin_desc, false,
                    () -> startActivity(new Intent(this, PinSetupActivity.class)));
            return;
        }
        if (problems.contains(ProtectionHealth.Problem.NO_DETECTION)) {
            addStep(R.string.step_detect_title,
                    problems.contains(ProtectionHealth.Problem.ENGINE_STOPPED)
                            ? R.string.problem_engine_stopped : R.string.step_detect_desc, false, this::explainInstantLock);
        }
        if (problems.contains(ProtectionHealth.Problem.NO_OVERLAY)) {
            addStep(R.string.step_overlay_title, R.string.step_overlay_desc, false, () ->
                    SystemScreens.open(this, new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            SystemScreens.packageUri(this)), new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)));
        }
        if (lockedCount == 0) {
            addStep(R.string.step_apps_title, R.string.step_apps_desc, false,
                    () -> openSecure(AppSelectionActivity.class));
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            addStep(R.string.step_notifications_title, R.string.step_notifications_desc, true,
                    this::requestNotifications);
        }
        PowerManager power = getSystemService(PowerManager.class);
        if (power != null && !power.isIgnoringBatteryOptimizations(getPackageName())) {
            addStep(R.string.step_battery_title, R.string.step_battery_desc, true, this::requestBatteryExemption);
        }
        if (AppLockAccessibilityService.isServiceConnected() && !ForegroundDetector.hasPermission(this)) {
            addStep(R.string.step_backup_title, R.string.step_backup_desc, true, () ->
                    SystemScreens.open(this, new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        }
        if (!AppLockDeviceAdminReceiver.isAdminActive(this)) {
            addStep(R.string.step_admin_title, R.string.settings_admin_desc, true, () ->
                    SystemScreens.open(this, AppLockDeviceAdminReceiver.enableIntent(this)));
        }
        if (!problems.contains(ProtectionHealth.Problem.NO_DETECTION)
                && !AppLockAccessibilityService.isServiceConnected()) {
            addStep(R.string.settings_engine, R.string.settings_engine_desc, true, this::explainInstantLock);
        }
    }

    private void addStep(int title, int description, boolean optional, Runnable action) {
        wantedSteps.add(new Step(title, description, optional, action));
    }

    private void showSteps() {
        List<Integer> titles = new ArrayList<>();
        for (Step step : wantedSteps) {
            titles.add(step.title);
        }
        if (titles.equals(shownSteps)) {
            return;
        }
        if (!shownSteps.isEmpty()) {
            TransitionManager.beginDelayedTransition((ViewGroup) steps.getParent());
        }
        shownSteps.clear();
        shownSteps.addAll(titles);
        steps.removeAllViews();
        for (Step step : wantedSteps) {
            View row = LayoutInflater.from(this).inflate(R.layout.item_step, steps, false);
            ((TextView) row.findViewById(R.id.stepTitle)).setText(step.title);
            ((TextView) row.findViewById(R.id.stepDescription)).setText(step.description);
            row.findViewById(R.id.stepOptional).setVisibility(step.optional ? View.VISIBLE : View.GONE);
            row.findViewById(R.id.stepAction).setOnClickListener(v -> step.action.run());
            steps.addView(row);
        }
    }

    /** Google Play and plain fairness both require this explanation before the switch. */
    private void explainInstantLock() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.disclosure_title)
                .setMessage(R.string.disclosure_message)
                .setPositiveButton(R.string.disclosure_accept, (dialog, which) ->
                        SystemScreens.open(this, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
                .setNegativeButton(R.string.disclosure_usage, (dialog, which) ->
                        SystemScreens.open(this, new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)))
                .setNeutralButton(R.string.disclosure_app_info, (dialog, which) ->
                        SystemScreens.open(this, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                SystemScreens.packageUri(this))))
                .show();
    }

    private void requestNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        boolean askedBefore = getPreferences(MODE_PRIVATE).getBoolean("asked_notifications", false);
        if (askedBefore && !ActivityCompat.shouldShowRequestPermissionRationale(this,
                Manifest.permission.POST_NOTIFICATIONS)) {
            // Android no longer shows its question after two refusals.
            SystemScreens.open(this, new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            return;
        }
        getPreferences(MODE_PRIVATE).edit().putBoolean("asked_notifications", true).apply();
        ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.POST_NOTIFICATIONS}, 100);
    }

    @SuppressLint("BatteryLife") // The app is distributed outside Google Play and must stay alive.
    private void requestBatteryExemption() {
        SystemScreens.open(this,
                new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, SystemScreens.packageUri(this)),
                new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
    }
}
