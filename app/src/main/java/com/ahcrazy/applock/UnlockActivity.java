package com.ahcrazy.applock;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;

/**
 * Zero-bypass lock screen supporting AppLock's own PIN (with optional shuffled keypad) and
 * BIOMETRIC_STRONG fingerprint unlock.
 *
 * Authentication only transitions {@link LockStateManager} to UNLOCKED on explicit credential
 * success. Back, Cancel, and cooldown lockouts cancel pending auth and send the user cleanly Home.
 */
public class UnlockActivity extends AppCompatActivity {

    public static final String EXTRA_LOCKED_PACKAGE = "locked_package";
    private static final int MAX_PIN_LENGTH = 12;

    private final StringBuilder enteredPin = new StringBuilder();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private Runnable cooldownTickRunnable;

    private boolean authenticated = false;
    private boolean biometricActive = false;
    private String lockedPackage = null;

    private ImageView lockedAppIcon;
    private TextView lockedAppName;
    private TextView statusText;
    private TextView pinDotsText;
    private LinearLayout pinSection;
    private Button btnUnlock;
    private Button btnGoHome;
    private Button[] digitButtons;
    private Button btnKeyDelete;
    private Button btnKeyConfirm;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
        );
        setContentView(R.layout.activity_unlock);
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0);
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0);
        } else {
            overridePendingTransition(0, 0);
        }

        lockedAppIcon = findViewById(R.id.lockedAppIcon);
        lockedAppName = findViewById(R.id.lockedAppName);
        statusText = findViewById(R.id.unlockStatusText);
        pinDotsText = findViewById(R.id.pinDotsText);
        pinSection = findViewById(R.id.pinSection);
        btnUnlock = findViewById(R.id.btnUnlock);
        btnGoHome = findViewById(R.id.btnGoHome);
        btnKeyDelete = findViewById(R.id.btnKeyDelete);
        btnKeyConfirm = findViewById(R.id.btnKeyConfirm);

        digitButtons = new Button[]{
                findViewById(R.id.btnKey0),
                findViewById(R.id.btnKey1),
                findViewById(R.id.btnKey2),
                findViewById(R.id.btnKey3),
                findViewById(R.id.btnKey4),
                findViewById(R.id.btnKey5),
                findViewById(R.id.btnKey6),
                findViewById(R.id.btnKey7),
                findViewById(R.id.btnKey8),
                findViewById(R.id.btnKey9)
        };

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                cancelAndGoHome();
            }
        });

        btnGoHome.setOnClickListener(v -> cancelAndGoHome());
        btnUnlock.setOnClickListener(v -> triggerBiometricIfAllowed());
        btnKeyDelete.setOnClickListener(v -> onDeleteDigit());
        btnKeyConfirm.setOnClickListener(v -> onConfirmPin());

        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent != null) {
            String nextPkg = intent.getStringExtra(EXTRA_LOCKED_PACKAGE);
            if (nextPkg != null && !nextPkg.isEmpty()) {
                lockedPackage = nextPkg;
            }
        }
        authenticated = false;
        enteredPin.setLength(0);
        updateTargetAppHeader();
        setupPinKeypad();
        updatePinDots();
        stopCooldownTicker();

        boolean hasPin = AppLockSettings.hasPin(this);
        boolean biometricAvailable = isBiometricAvailable();
        boolean biometricEnabled = AppLockSettings.isBiometricEnabled(this) && biometricAvailable;

        pinSection.setVisibility(hasPin ? View.VISIBLE : View.GONE);
        btnUnlock.setVisibility(biometricEnabled ? View.VISIBLE : View.GONE);

        if (CooldownManager.isUnderCooldown(this)) {
            startCooldownTicker();
            return;
        }

        statusText.setText("");

        if (biometricEnabled) {
            showBiometricPrompt();
        } else if (!hasPin) {
            // Neither biometric nor AppLock PIN is configured: notify user and unlock cleanly so
            // they are never permanently trapped out of their own phone.
            Toast.makeText(this, R.string.unlock_no_credential, Toast.LENGTH_LONG).show();
            onAuthenticationSuccess();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopCooldownTicker();
        if (!authenticated && !biometricActive && !isFinishing()) {
            LockStateManager.getInstance().cancelAuthentication(lockedPackage);
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopCooldownTicker();
    }

    private void updateTargetAppHeader() {
        if (lockedPackage == null || lockedPackage.isEmpty()) {
            lockedAppName.setText(R.string.unlock_title);
            lockedAppIcon.setImageResource(android.R.drawable.ic_lock_lock);
            return;
        }
        PackageManager pm = getPackageManager();
        try {
            ApplicationInfo info = pm.getApplicationInfo(lockedPackage, 0);
            CharSequence label = pm.getApplicationLabel(info);
            lockedAppName.setText(label);
            Drawable icon = pm.getApplicationIcon(info);
            lockedAppIcon.setImageDrawable(icon);
        } catch (Exception ignored) {
            lockedAppName.setText(lockedPackage);
            lockedAppIcon.setImageResource(android.R.drawable.ic_lock_lock);
        }
    }

    private void setupPinKeypad() {
        List<Integer> digits = new ArrayList<>(10);
        for (int i = 0; i < 10; i++) {
            digits.add(i);
        }
        if (AppLockSettings.isShuffledKeypadEnabled(this)) {
            Collections.shuffle(digits);
        }
        for (int i = 0; i < digitButtons.length; i++) {
            final String digitStr = String.valueOf(digits.get(i));
            Button btn = digitButtons[i];
            btn.setText(digitStr);
            btn.setOnClickListener(v -> onDigitPressed(digitStr));
        }
    }

    private void onDigitPressed(String digit) {
        if (CooldownManager.isUnderCooldown(this)) {
            startCooldownTicker();
            return;
        }
        if (enteredPin.length() >= MAX_PIN_LENGTH) {
            return;
        }
        enteredPin.append(digit);
        statusText.setText("");
        updatePinDots();
    }

    private void onDeleteDigit() {
        if (enteredPin.length() > 0) {
            enteredPin.deleteCharAt(enteredPin.length() - 1);
            updatePinDots();
        }
    }

    private void onConfirmPin() {
        if (CooldownManager.isUnderCooldown(this)) {
            startCooldownTicker();
            return;
        }
        String candidate = enteredPin.toString();
        if (candidate.isEmpty()) {
            return;
        }
        if (AppLockSettings.verifyPin(this, candidate)) {
            onAuthenticationSuccess();
        } else {
            enteredPin.setLength(0);
            updatePinDots();
            int failures = CooldownManager.recordFailure(this);
            if (CooldownManager.isUnderCooldown(this)) {
                startCooldownTicker();
            } else {
                statusText.setText(getString(R.string.unlock_pin_wrong_fmt,
                        failures, CooldownManager.MAX_FAILED_ATTEMPTS));
            }
        }
    }

    private void updatePinDots() {
        StringBuilder dots = new StringBuilder();
        for (int i = 0; i < enteredPin.length(); i++) {
            dots.append('●');
        }
        pinDotsText.setText(dots.toString());
    }

    private void setKeypadEnabled(boolean enabled) {
        for (Button btn : digitButtons) {
            btn.setEnabled(enabled);
        }
        btnKeyDelete.setEnabled(enabled);
        btnKeyConfirm.setEnabled(enabled);
        btnUnlock.setEnabled(enabled);
    }

    private void startCooldownTicker() {
        stopCooldownTicker();
        setKeypadEnabled(false);
        cooldownTickRunnable = new Runnable() {
            @Override
            public void run() {
                if (!CooldownManager.isUnderCooldown(UnlockActivity.this)) {
                    setKeypadEnabled(true);
                    statusText.setText("");
                    return;
                }
                long remaining = CooldownManager.getRemainingSeconds(UnlockActivity.this);
                statusText.setText(getString(R.string.unlock_cooldown_fmt, remaining));
                uiHandler.postDelayed(this, 500L);
            }
        };
        uiHandler.post(cooldownTickRunnable);
    }

    private void stopCooldownTicker() {
        if (cooldownTickRunnable != null) {
            uiHandler.removeCallbacks(cooldownTickRunnable);
            cooldownTickRunnable = null;
        }
    }

    private boolean isBiometricAvailable() {
        BiometricManager bm = BiometricManager.from(this);
        return bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                == BiometricManager.BIOMETRIC_SUCCESS;
    }

    private void triggerBiometricIfAllowed() {
        if (CooldownManager.isUnderCooldown(this)) {
            startCooldownTicker();
            return;
        }
        if (AppLockSettings.isBiometricEnabled(this) && isBiometricAvailable()) {
            showBiometricPrompt();
        }
    }

    private void showBiometricPrompt() {
        if (biometricActive) {
            return;
        }
        biometricActive = true;
        Executor executor = ContextCompat.getMainExecutor(this);
        BiometricPrompt prompt = new BiometricPrompt(this, executor,
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                        super.onAuthenticationError(errorCode, errString);
                        biometricActive = false;
                        if (errorCode == BiometricPrompt.ERROR_LOCKOUT
                                || errorCode == BiometricPrompt.ERROR_LOCKOUT_PERMANENT) {
                            statusText.setText(errString);
                        }
                        if (!AppLockSettings.hasPin(UnlockActivity.this)
                                && (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON
                                || errorCode == BiometricPrompt.ERROR_USER_CANCELED)) {
                            cancelAndGoHome();
                        }
                    }

                    @Override
                    public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                        super.onAuthenticationSucceeded(result);
                        biometricActive = false;
                        onAuthenticationSuccess();
                    }

                    @Override
                    public void onAuthenticationFailed() {
                        super.onAuthenticationFailed();
                        int failures = CooldownManager.recordFailure(UnlockActivity.this);
                        if (CooldownManager.isUnderCooldown(UnlockActivity.this)) {
                            biometricActive = false;
                            startCooldownTicker();
                        } else {
                            statusText.setText(getString(R.string.unlock_auth_failed_fmt,
                                    failures, CooldownManager.MAX_FAILED_ATTEMPTS));
                        }
                    }
                });

        BiometricPrompt.PromptInfo.Builder builder = new BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.unlock_title))
                .setSubtitle(getString(R.string.unlock_subtitle))
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setNegativeButtonText(AppLockSettings.hasPin(this)
                        ? getString(R.string.settings_enter_pin)
                        : getString(R.string.unlock_cancel_home));

        prompt.authenticate(builder.build());
    }

    private void onAuthenticationSuccess() {
        authenticated = true;
        stopCooldownTicker();
        CooldownManager.reset(this);
        LockStateManager.getInstance().markAuthenticated(lockedPackage, SystemClock.elapsedRealtime());
        launchTargetApp();
        finish();
    }

    private void cancelAndGoHome() {
        authenticated = false;
        stopCooldownTicker();
        LockStateManager.getInstance().cancelAuthentication(lockedPackage);
        Intent homeIntent = new Intent(Intent.ACTION_MAIN);
        homeIntent.addCategory(Intent.CATEGORY_HOME);
        homeIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(homeIntent);
        } catch (Exception ignored) {
        }
        finish();
    }

    private void launchTargetApp() {
        if (lockedPackage == null || lockedPackage.isEmpty()) {
            return;
        }
        PackageManager pm = getPackageManager();
        Intent launchIntent = pm.getLaunchIntentForPackage(lockedPackage);
        if (launchIntent == null) {
            Intent resolveIntent = new Intent(Intent.ACTION_MAIN);
            resolveIntent.addCategory(Intent.CATEGORY_LAUNCHER);
            resolveIntent.setPackage(lockedPackage);
            List<ResolveInfo> activities = pm.queryIntentActivities(resolveIntent, 0);
            if (activities != null && !activities.isEmpty()) {
                launchIntent = new Intent(Intent.ACTION_MAIN);
                launchIntent.addCategory(Intent.CATEGORY_LAUNCHER);
                launchIntent.setClassName(lockedPackage, activities.get(0).activityInfo.name);
            }
        }
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            try {
                startActivity(launchIntent);
            } catch (Exception ignored) {
            }
        }
    }
}
