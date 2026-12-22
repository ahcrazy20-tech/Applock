package com.ahcrazy.applock;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Build;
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
import java.util.Objects;

/**
 * Zero-bypass lock screen supporting AppLock's own PIN (with optional shuffled keypad) and
 * BIOMETRIC_STRONG fingerprint unlock.
 *
 * Authentication only transitions {@link LockStateManager} to UNLOCKED on explicit credential
 * success. Back and Cancel keep the app locked and send the user Home. A PIN cooldown disables the
 * keypad only, so somebody guessing PINs cannot keep the owner's fingerprint out.
 */
public class UnlockActivity extends AppCompatActivity {

    public static final String EXTRA_LOCKED_PACKAGE = "locked_package";

    private final StringBuilder enteredPin = new StringBuilder();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private Runnable cooldownTickRunnable;

    private boolean authenticated = false;
    private boolean promptActive = false;
    private boolean verifying = false;
    private String lockedPackage = null;

    private ImageView lockedAppIcon;
    private TextView lockedAppName;
    private TextView statusText;
    private TextView pinDotsText;
    private LinearLayout pinSection;
    private Button btnUnlock;
    private Button btnGoHome;
    private Button btnForgotPin;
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
        if (Build.VERSION.SDK_INT >= 34) {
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
        btnForgotPin = findViewById(R.id.btnForgotPin);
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
        btnForgotPin.setOnClickListener(v -> startActivity(new Intent(this, RecoveryActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        btnUnlock.setOnClickListener(v -> showSystemPrompt());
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
        statusText.setText("");
        updateTargetAppHeader();
        setupPinKeypad();
        updatePinDots();
        stopCooldownTicker();
        setKeypadEnabled(!verifying);

        boolean hasPin = AppLockSettings.hasPin(this);
        int authenticators = systemAuthenticators(hasPin);
        pinSection.setVisibility(hasPin ? View.VISIBLE : View.GONE);
        btnForgotPin.setVisibility(hasPin ? View.VISIBLE : View.GONE);
        btnUnlock.setVisibility(authenticators != 0 ? View.VISIBLE : View.GONE);

        if (hasPin && CooldownManager.isUnderCooldown(this)) {
            startCooldownTicker();
        }
        if (authenticators != 0) {
            showSystemPrompt();
        } else if (!hasPin) {
            // No AppLock PIN, no fingerprint and no phone lock: there is nothing to check against.
            Toast.makeText(this, R.string.unlock_no_credential, Toast.LENGTH_LONG).show();
            onAuthenticationSuccess();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        LockStateManager.getInstance().setLockScreenVisible(true);
    }

    @Override
    protected void onStop() {
        super.onStop();
        LockStateManager.getInstance().setLockScreenVisible(false);
        stopCooldownTicker();
        // Before Android 11 the phone-lock prompt is a separate screen that covers this one.
        boolean coveredByPrompt = promptActive && Build.VERSION.SDK_INT < Build.VERSION_CODES.R;
        if (!authenticated && !coveredByPrompt && !isFinishing()) {
            LockStateManager.getInstance().cancelAuthentication(lockedPackage);
            finish();
        }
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
        if (enteredPin.length() < PinHasher.MAX_LENGTH) {
            enteredPin.append(digit);
            statusText.setText("");
            updatePinDots();
        }
    }

    private void onDeleteDigit() {
        if (enteredPin.length() > 0) {
            enteredPin.deleteCharAt(enteredPin.length() - 1);
            updatePinDots();
        }
    }

    private void onConfirmPin() {
        if (verifying || enteredPin.length() == 0) {
            return;
        }
        String candidate = enteredPin.toString();
        String packageAtEntry = lockedPackage;
        verifying = true;
        setKeypadEnabled(false);
        CredentialVerifier.verifyPin(this, candidate, result -> {
            verifying = false;
            if (isFinishing() || isDestroyed() || !Objects.equals(packageAtEntry, lockedPackage)) {
                setKeypadEnabled(true);
                return;
            }
            if (result.status == CredentialVerifier.Status.SUCCESS) {
                onAuthenticationSuccess();
                return;
            }
            enteredPin.setLength(0);
            updatePinDots();
            if (result.status == CredentialVerifier.Status.COOLDOWN) {
                startCooldownTicker();
            } else {
                setKeypadEnabled(true);
                statusText.setText(result.message(this));
            }
        });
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
    }

    private void startCooldownTicker() {
        stopCooldownTicker();
        setKeypadEnabled(false);
        cooldownTickRunnable = new Runnable() {
            @Override
            public void run() {
                long remaining = CooldownManager.getRemainingSeconds(UnlockActivity.this);
                if (remaining <= 0L) {
                    setKeypadEnabled(true);
                    statusText.setText("");
                    return;
                }
                statusText.setText(getString(R.string.unlock_cooldown_fmt, remaining));
                uiHandler.postDelayed(this, 500L);
            }
        };
        cooldownTickRunnable.run();
    }

    private void stopCooldownTicker() {
        if (cooldownTickRunnable != null) {
            uiHandler.removeCallbacks(cooldownTickRunnable);
            cooldownTickRunnable = null;
        }
    }

    /**
     * Which system prompt can open this app, or 0 for none. With a PIN only a strong fingerprint is
     * accepted next to it. Without one the phone's own lock is the fallback, so an app is never
     * opened unchecked while the phone has any credential.
     */
    private int systemAuthenticators(boolean hasPin) {
        BiometricManager manager = BiometricManager.from(this);
        int strong = BiometricManager.Authenticators.BIOMETRIC_STRONG;
        if (AppLockSettings.isBiometricEnabled(this)
                && manager.canAuthenticate(strong) == BiometricManager.BIOMETRIC_SUCCESS) {
            return strong;
        }
        int phoneLock = BiometricManager.Authenticators.BIOMETRIC_WEAK
                | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
        if (!hasPin && manager.canAuthenticate(phoneLock) == BiometricManager.BIOMETRIC_SUCCESS) {
            return phoneLock;
        }
        return 0;
    }

    private void showSystemPrompt() {
        boolean hasPin = AppLockSettings.hasPin(this);
        int authenticators = systemAuthenticators(hasPin);
        if (promptActive || authenticators == 0) {
            return;
        }
        promptActive = true;
        BiometricPrompt prompt = new BiometricPrompt(this, ContextCompat.getMainExecutor(this),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                        promptActive = false;
                        if (errorCode == BiometricPrompt.ERROR_LOCKOUT
                                || errorCode == BiometricPrompt.ERROR_LOCKOUT_PERMANENT) {
                            statusText.setText(errString);
                        }
                        if (!hasPin && (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON
                                || errorCode == BiometricPrompt.ERROR_USER_CANCELED)) {
                            cancelAndGoHome();
                        }
                    }

                    @Override
                    public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                        promptActive = false;
                        // The PIN counter is left alone: a fingerprint says nothing about who typed it.
                        onAuthenticationSuccess();
                    }
                });

        BiometricPrompt.PromptInfo.Builder builder = new BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.unlock_title))
                .setSubtitle(getString(R.string.unlock_subtitle))
                .setAllowedAuthenticators(authenticators);
        if ((authenticators & BiometricManager.Authenticators.DEVICE_CREDENTIAL) == 0) {
            builder.setNegativeButtonText(getString(hasPin
                    ? R.string.settings_enter_pin : R.string.unlock_cancel_home));
        }
        prompt.authenticate(builder.build());
    }

    private void onAuthenticationSuccess() {
        authenticated = true;
        stopCooldownTicker();
        LockStateManager.getInstance().markAuthenticated(lockedPackage, SystemClock.elapsedRealtime());
        launchTargetApp();
        finish();
    }

    private void cancelAndGoHome() {
        authenticated = false;
        stopCooldownTicker();
        LockStateManager.getInstance().cancelAndLeave(lockedPackage, SystemClock.elapsedRealtime());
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
