package com.ahcrazy.applock;

import android.os.Bundle;
import android.view.WindowManager;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

/** Base for screens that may only be seen after the PIN was entered in {@link PinGate}. */
abstract class SecureActivity extends AppCompatActivity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (!isAccessAllowed()) {
            finish();
        }
    }

    /** Subclasses may allow access without a session, e.g. to create the very first PIN. */
    protected boolean isAccessAllowed() {
        return AdminSession.isActive();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (!isAccessAllowed()) {
            finish();
        }
        AdminSession.onScreenStarted();
    }

    @Override
    protected void onStop() {
        super.onStop();
        AdminSession.onScreenStopped(isChangingConfigurations());
    }
}
