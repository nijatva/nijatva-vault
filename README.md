# Nijatva Vault — Kotlin

A private vault for Android: files are sealed with AES-256-GCM under a key that never
leaves the device, and the rest of the Nijatva suite reaches them through a
signature-protected ContentProvider.

Kotlin, framework views, no AndroidX, no Compose, no Google Play Services, **no INTERNET
permission**.

## Build

No Gradle. `aapt2` → `kotlinc` → `d8` → `zipalign` → `apksigner`:

```sh
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk     # build-tools 34 + platform android-34
export KT=/path/to/kotlin-compiler-dir       # kotlin-compiler.jar, kotlin-stdlib.jar,
                                             # coroutines.jar, trove.jar, annotations.jar
./build.sh
```

The APK lands in `dist/`.

## Screens

Lock (4 dots, keypad, fingerprint, decoy PIN) · Calculator disguise (type the PIN and
press `=`) · Dashboard (ecosystem bridge, six shelves, recent items) · Category (search,
encrypt) · Viewer (strip EXIF, restore, shred) · Settings (disguise aliases, panic flip,
`.nvault` backup, PINs, activity log).

## SDK contract

Unchanged from the Java implementation — apps already integrated keep working:

```
authority   com.nijatva.vault.provider
permission  com.nijatva.vault.permission.ACCESS_VAULT   (signature)
columns     _id, name, mime, category, size, added
```

Write order: `reserve → openOut → write → close → then delete the original`.
