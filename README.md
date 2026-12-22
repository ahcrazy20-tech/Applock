# AppLock Android

An app locking utility for Android with biometric authentication.

## Releasing an update

Phones update from GitHub Releases, not from merged code. To publish one, raise `versionCode` and
`versionName` in `app/build.gradle` and merge to `main`; CI builds, signs and publishes the APK.
This needs the `APPLOCK_KEYSTORE_BASE64` Actions secret. Keep a private backup of that key: if it is
lost or replaced, installed apps can no longer update in place.
