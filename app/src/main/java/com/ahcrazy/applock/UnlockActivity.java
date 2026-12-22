package com.ahcrazy.applock;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;

import java.security.GeneralSecurityException;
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
public class UnlockActivity extends BaseActivity {

    private static final String TAG = "UnlockActivity";
    private static final long RETURN_CHECK_MS = 700L;

    public static final String EXTRA_LOCKED_PACKAGE = "locked_package";

    private final StringBuilder enteredPin = new StringBuilder();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private Runnable cooldownTickRunnable;

    private boolean authenticated = false;
    private boolean promptActive = false;
    private boolean verifying = false;
    private boolean fingerprintsChanged = false;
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
    private PatternView patternView;
    private View btnKeyDelete;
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
        patternView = findViewById(R.id.patternView);
        patternView.setListener(digits -> {
            enteredPin.setLength(0);
            enteredPin.append(digits);
            onConfirmPin();
        });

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
        fingerprintsChanged = false;
        BiometricKey key = hasPin && systemAuthenticators(true) != 0 ? BiometricKey.open() : null;
        if (key != null && key.state == BiometricKey.State.INVALIDATED) {
            fingerprintsChanged = true;
            statusText.setText(R.string.unlock_fingerprints_changed);
        }
        int authenticators = systemAuthenticators(hasPin);
        boolean pattern = hasPin && AppLockSettings.isPattern(this);
        pinSection.setVisibility(hasPin && !pattern ? View.VISIBLE : View.GONE);
        patternView.setVisibility(pattern ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.unlockSubtitle)).setText(
                pattern ? R.string.unlock_subtitle_pattern : R.string.unlock_subtitle);
        btnForgotPin.setText(pattern ? R.string.forgot_pattern : R.string.forgot_pin);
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
        AppLockAccessibilityService.onLockScreenClosed();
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
            lockedAppIcon.setImageResource(R.drawable.ic_lock);
            return;
        }
        lockedAppName.setText(AppNames.label(this, lockedPackage));
        try {
            lockedAppIcon.setImageDrawable(getPackageManager().getApplicationIcon(lockedPackage));
        } catch (PackageManager.NameNotFoundException e) {
            lockedAppIcon.setImageResource(R.drawable.ic_lock);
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
        CredentialVerifier.verifyPin(this, candidate, packageAtEntry, result -> {
            verifying = false;
            if (isFinishing() || isDestroyed() || !Objects.equals(packageAtEntry, lockedPackage)) {
                setKeypadEnabled(true);
                return;
            }
            if (result.status == CredentialVerifier.Status.SUCCESS) {
                CredentialVerifier.EXECUTOR.execute(BiometricKey::trustCurrentFingerprints);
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
        if (enteredPin.length() == 0) {
            patternView.clear();
        }
        pinDotsText.setText(dots.toString());
        pinDotsText.setContentDescription(getString(R.string.pin_length_desc, enteredPin.length()));
    }

    private void setKeypadEnabled(boolean enabled) {
        for (Button btn : digitButtons) {
            btn.setEnabled(enabled);
        }
        btnKeyDelete.setEnabled(enabled);
        btnKeyConfirm.setEnabled(enabled);
        patternView.setEnabled(enabled);
        patternView.setAlpha(enabled ? 1f : 0.4f);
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
        if (AppLockSettings.isBiometricEnabled(this) && !fingerprintsChanged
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
        // Without a PIN there is no way to confirm changed fingerprints, so no key is used.
        BiometricKey key = hasPin ? BiometricKey.open() : null;
        boolean pattern = hasPin && AppLockSettings.isPattern(this);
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
                        if (key != null && key.state == BiometricKey.State.READY && !provesKeyUse(result)) {
                            statusText.setText(R.string.unlock_fingerprint_failed);
                            return;
                        }
                        // The PIN counter is left alone: a fingerprint says nothing about who typed it.
                        onAuthenticationSuccess();
                    }
                });

        BiometricPrompt.PromptInfo.Builder builder = new BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.unlock_title))
                .setSubtitle(getString(pattern ? R.string.unlock_subtitle_pattern : R.string.unlock_subtitle))
                .setAllowedAuthenticators(authenticators);
        if ((authenticators & BiometricManager.Authenticators.DEVICE_CREDENTIAL) == 0) {
            builder.setNegativeButtonText(getString(hasPin
                    ? (pattern ? R.string.enter_pattern : R.string.settings_enter_pin) : R.string.unlock_cancel_home));
        }
        if (key != null && key.state == BiometricKey.State.READY) {
            prompt.authenticate(builder.build(), key.crypto);
        } else {
            prompt.authenticate(builder.build());
        }
    }

    private static boolean provesKeyUse(BiometricPrompt.AuthenticationResult result) {
        BiometricPrompt.CryptoObject crypto = result.getCryptoObject();
        if (crypto == null || crypto.getCipher() == null) {
            return false;
        }
        try {
            return crypto.getCipher().doFinal(new byte[16]).length > 0;
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    private void onAuthenticationSuccess() {
        authenticated = true;
        stopCooldownTicker();
        LockStateManager.getInstance().markAuthenticated(lockedPackage, SystemClock.elapsedRealtime());
        if (lockedPackage != null) {
            NotificationHider.clear(this, lockedPackage);
        }
        // Closing this screen reveals the app exactly where it was, e.g. an open conversation.
        finish();
        Context app = getApplicationContext();
        String target = lockedPackage;
        uiHandler.postDelayed(() -> {
            // Some launchers bring back AppLock itself instead of the app behind the lock screen.
            if (AppLockApp.isOwnScreenVisible()) {
                bringToFront(app, target);
            }
        }, RETURN_CHECK_MS);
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

    private static void bringToFront(Context context, String packageName) {
        Intent launch = packageName == null
                ? null : context.getPackageManager().getLaunchIntentForPackage(packageName);
        if (launch != null) {
            try {
                context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException e) {
                Log.w(TAG, "Could not return to " + packageName, e);
            }
        }
    }
}
