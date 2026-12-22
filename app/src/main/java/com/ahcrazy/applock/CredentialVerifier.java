package com.ahcrazy.applock;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The only way screens check a PIN or recovery code. Every screen shares one attempt counter and
 * one cooldown, and the slow PBKDF2 work stays off the main thread.
 */
public final class CredentialVerifier {

    public enum Status {
        SUCCESS,
        WRONG,
        COOLDOWN,
        UNREADABLE
    }

    public static final class Result {
        public final Status status;
        public final int failures;
        public final long remainingSeconds;

        Result(Status status, int failures, long remainingSeconds) {
            this.status = status;
            this.failures = failures;
            this.remainingSeconds = remainingSeconds;
        }

        /** Message for a result other than {@link Status#SUCCESS}. */
        public String message(Context context) {
            switch (status) {
                case COOLDOWN:
                    return context.getString(R.string.unlock_cooldown_fmt, remainingSeconds);
                case UNREADABLE:
                    return context.getString(R.string.credential_unreadable);
                default:
                    return context.getString(R.string.credential_wrong_fmt,
                            failures, CooldownManager.MAX_FAILED_ATTEMPTS);
            }
        }
    }

    public interface Callback {
        void onResult(Result result);
    }

    static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private CredentialVerifier() {
    }

    public static void verifyPin(Context context, String pin, Callback callback) {
        verifyPin(context, pin, null, callback);
    }

    /** {@code target} is the app being opened, for the attempt log. */
    static void verifyPin(Context context, String pin, @Nullable String target, Callback callback) {
        verify(context, pin, false, target, callback);
    }

    public static void verifyRecoveryCode(Context context, String code, Callback callback) {
        verify(context, code, true, null, callback);
    }

    /** Runs {@code work} on the credential thread and {@code done} on the main thread. */
    static void runInBackground(Runnable work, Runnable done) {
        EXECUTOR.execute(() -> {
            work.run();
            MAIN.post(done);
        });
    }

    private static void verify(Context context, String secret, boolean recovery,
                               @Nullable String target, Callback callback) {
        Context app = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            Result result = verifyBlocking(app, secret, recovery);
            if (result.failures > 0) {
                logFailure(app, target, result.failures);
            }
            MAIN.post(() -> callback.onResult(result));
        });
    }

    private static void logFailure(Context context, String target, int failures) {
        long now = System.currentTimeMillis();
        AttemptLog.add(context, now, target);
        // Not on the first one: the owner mistypes too.
        if (AppLockSettings.isIntruderPhotoEnabled(context)
                && (failures == 2 || failures == CooldownManager.MAX_FAILED_ATTEMPTS)) {
            IntruderCamera.capture(context, now);
        }
    }

    static synchronized Result verifyBlocking(Context context, String secret, boolean recovery) {
        long remaining = CooldownManager.getRemainingSeconds(context);
        if (remaining > 0L) {
            return new Result(Status.COOLDOWN, 0, remaining);
        }
        if (!recovery && AppLockSettings.getCredentialState(context)
                == AppLockSettings.CredentialState.UNREADABLE) {
            return new Result(Status.UNREADABLE, 0, 0L);
        }
        boolean matches = recovery
                ? AppLockSettings.matchesRecoveryCode(context, secret)
                : AppLockSettings.matchesPin(context, secret);
        if (matches) {
            CooldownManager.reset(context);
            return new Result(Status.SUCCESS, 0, 0L);
        }
        int failures = CooldownManager.recordFailure(context);
        remaining = CooldownManager.getRemainingSeconds(context);
        return remaining > 0L
                ? new Result(Status.COOLDOWN, failures, remaining)
                : new Result(Status.WRONG, failures, 0L);
    }
}
