# AppLock ProGuard / R8 Rules
-keepattributes *Annotation*
-keepclassmembers class * extends android.app.Activity {
   public void *(android.view.View);
}
-keep class com.ahcrazy.applock.AppLockDeviceAdminReceiver { *; }
-keep class com.ahcrazy.applock.AppLockAccessibilityService { *; }
-keep class com.ahcrazy.applock.BootReceiver { *; }
