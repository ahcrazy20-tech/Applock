package com.ahcrazy.applock;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;

public class AppLockAdminActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
    }

    public static void launchForResult(Activity activity) {
        Intent i = new Intent(activity, AppLockAdminActivity.class);
        activity.startActivityForResult(i, 42);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode == Activity.RESULT_OK) {
            Toast.makeText(this, "Device Admin enabled", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "Device Admin cancelled", Toast.LENGTH_SHORT).show();
        }
    }
}
