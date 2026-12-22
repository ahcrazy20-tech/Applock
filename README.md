# AppLock Android

Locks the apps you choose behind a PIN, a pattern or your fingerprint. Android 8 and newer, in
English and Arabic.

## Features

- Two lock engines: Instant Lock (accessibility service) and a fallback that uses Usage Access.
- PIN or pattern with a growing wait after wrong tries, a recovery code, and fingerprint unlock that
  stops trusting fingerprints added later until the PIN is entered once.
- Guard for phone settings and app removal, so protection cannot simply be switched off.
- Relock delay in general and per app, locking hours, and a "Lock apps now" Quick Settings tile.
- Covers the previews of locked apps in the open-apps (recents) screen. Needs Instant Lock.
- Optional: hide notifications of locked apps, list failed attempts, take a photo of who tried.
- Daily check for updates, and a password-protected backup of locked apps and settings.

Everything stays on the phone. The only network access is the update check on GitHub.

## Install

1. Download the APK from the
   [latest release](https://github.com/ahcrazy20-tech/Applock/releases/latest) and open it.
2. Coming from 2.1 or older, Android may refuse the update because those builds were signed with
   temporary keys. Turn off "Block uninstalling" (device admin), uninstall AppLock once, and install
   again.
3. Open AppLock and follow the steps on the main screen. If the accessibility switch is greyed out,
   open App info, tap the three dots, and choose "Allow restricted settings".
4. Write down the recovery code. It is shown only once.

When something does not work, Settings has "Copy a status report", which names no apps.

## Development

`gradle testDebugUnitTest lintDebug` runs what the pull request checks run. `ScreensTest` renders every
screen to `app/build/screens` in both languages and themes.

## Releasing an update

Phones update from GitHub Releases, not from merged code. To publish one, raise `versionCode` and
`versionName` in `app/build.gradle` and merge to `main`; CI builds, signs and publishes the APK.
This needs the `APPLOCK_KEYSTORE_BASE64` Actions secret. Keep a private backup of that key: if it is
lost or replaced, installed apps can no longer update in place.
