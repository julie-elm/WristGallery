# WristGallery

WristGallery prepares photos for the Huawei Watch GT 7 Pro. Pick an image on Android to see how it fits on the round 466 × 466 display without cropping. The interface is available in English and Russian.

<picture>
  <source media="(prefers-reduced-motion: reduce)" srcset="images/android-watch.png">
  <img src="images/android-watch.gif" alt="The Android preview and a round watch mockup cycle through the same four landscapes." width="100%">
</picture>

*Android preview and watch interface concept.*

## Try the Android preview

Use JDK 21 and Android SDK 35. Set `ANDROID_HOME` to the SDK directory or configure it in Android Studio. The first build downloads dependencies from Google, Maven Central and Huawei.

```sh
cd phone
./gradlew :app:assembleDebug :app:lintDebug
```

In Windows PowerShell, use `.\gradlew.bat` in place of `./gradlew`. The output is `phone/app/build/outputs/apk/debug/app-debug.apk` relative to the repository root.

Tap **Choose photo** to open the system picker, or **Create test card** to check all four corners of the frame. WristGallery saves a JPEG and a thumbnail in local app storage and leaves the original unchanged.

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
