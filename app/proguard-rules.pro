# AppLock ProGuard / R8 Rules
-keepattributes *Annotation*
-keepclassmembers class * extends android.app.Activity {
   public void *(android.view.View);
}
-keep class com.ahcrazy.applock.AppLockDeviceAdminReceiver { *; }
-keep class com.ahcrazy.applock.AppLockAccessibilityService { *; }
-keep class com.ahcrazy.applock.BootReceiver { *; }

# Tink (used by EncryptedSharedPreferences) references compile-time-only annotations, and reads
# its protobuf message fields by reflection.
-dontwarn javax.annotation.Nullable
-dontwarn javax.annotation.concurrent.GuardedBy
-keepclassmembers class * extends com.google.crypto.tink.shaded.protobuf.GeneratedMessageLite {
    <fields>;
}
