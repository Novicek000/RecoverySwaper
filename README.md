# RecoverySwaper

A small Android app for rooted phones that keeps several recoveries (TWRP, OrangeFox, LineageOS Recovery and others) and swaps between them.

<p>
  <img src="docs/screenshots/home.png" width="240" alt="Home screen with the current recovery and a list of others">
  <img src="docs/screenshots/flash.png" width="240" alt="Confirmation before flashing">
  <img src="docs/screenshots/home-dark.png" width="240" alt="Home screen in the dark theme">
</p>

**[Download the latest APK](https://github.com/Novicek000/RecoverySwaper/releases)**

## What it does

- Backs up the current recovery on first launch. You can export or restore it at any time.
- Adds IMG files with the plus button. Adding a file never flashes it.
- Checks an image before flashing, writes it, reads it back and compares. If the write fails, it tries to put the previous recovery back.
- Saves an unknown recovery before overwriting it, and notices when a system update has replaced yours.
- Offers an app lock, light and dark themes, wallpaper colours, English and Polish.
- Updates itself: once a week it looks for a new version on GitHub, downloads and installs it, then shows what is new. You can turn this off. It is the only use of the internet.

## Requirements

Android 8.0 or newer, root (Magisk, KernelSU or APatch) and an unlocked bootloader.

| Where the phone keeps recovery | Support |
|---|---|
| `recovery` partition | Backup and flashing |
| `recovery_a` / `recovery_b` | Backup and flashing, both slots |
| `vendor_boot` (header version 4) | Backup and flashing of full `vendor_boot` images, active slot |
| `boot` | Backup and export only, because replacing it could remove root or stop the phone from starting |

Flashing a wrong image can leave you without a working recovery. Keep an exported copy of the original outside the phone.

## Build

```
./gradlew testDebugUnitTest assembleDebug
```

## Release

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts` write `docs/releases/v<version>.md`, and rewrite `whats_new` and `whats_new_version` in `strings.xml` (both languages).
2. Merge to `main`. The Release workflow sees the new version, then builds, signs and publishes the APK.

The workflow needs the repository secrets `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD`. All releases must use the same key, otherwise phones refuse the update.

## Licences

The app bundles [Roboto Flex](licenses/RobotoFlex-OFL.txt) (SIL Open Font License) and icons from Material Symbols (Apache License 2.0).
