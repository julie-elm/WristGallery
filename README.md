# WristGallery

A photo gallery prototype for Android and Huawei Watch GT 7 Pro. The Android app turns a selected image into a JPEG and a thumbnail and previews the result on a circular display. The interface supports English and Russian.

**Status** · Local image preparation and preview work on Android. The watch receiver handles one photo at a time. Its file handling and recovery logic have been tested with a simulated file system. The watch build and end-to-end transfer over Huawei Wear Engine still need device testing.

## Try the Android preview

Use JDK 21 and Android SDK 35. Set `ANDROID_HOME` to the SDK directory or configure it in Android Studio. The first build downloads dependencies from Google, Maven Central and Huawei.

```sh
cd phone
./gradlew :app:assembleDebug :app:lintDebug
```

In Windows PowerShell, use `.\gradlew.bat` in place of `./gradlew`. The output is `phone/app/build/outputs/apk/debug/app-debug.apk` relative to the repository root.

Open **Create test card** to preview a synthetic image with four corner markers. **Choose photo** uses the system picker. The app prepares copies in local app storage and leaves the original unchanged. The default build supports preview and connection diagnostics. Sending requires a configured watch peer.

## Test the receiver

From the repository root, run the tests with Node.js 24.

```sh
node --test tests/receiver.test.mjs
```

The tests cover file integrity, interrupted writes, cancellation, duplicate commits, recovery, bundle-specific file paths and image sizing. Both JPEG fixtures are generated test cards.

## Watch project

The `watch/` directory contains a Lite Wearable JS FA project for DevEco Studio. The default Android application ID is `dev.wristgallery`. The watch bundle adds `.watch`. To use another identifier, put the Android application ID on a single line in `application-id.local` at the repository root before building either app.

For device testing, configure the peer certificates and Wear Engine access for the selected application IDs. Run `node watch/configure.mjs <android-certificate-sha256>` with the Android signing certificate fingerprint to generate the local watch configuration. Supply the watch signing certificate fingerprint to Gradle as `-PwatchFingerprint=<watch-certificate-sha256>`. Keep signing keys, profiles and generated device configuration outside version control.

The incremental SHA-256 implementation is adapted from fast-sha256 1.3.0. See the [third-party notice](watch/THIRD_PARTY_LICENSES.txt).
