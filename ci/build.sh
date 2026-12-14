#!/usr/bin/env bash
# Builds the release APK on CI. Generates the Android host project with
# `flutter create` (existing files are kept), then patches what the app needs.
set -eo pipefail

flutter --version

# 1) Generate missing platform files (android/) without touching lib/ etc.
flutter create --platforms=android --org com.gashtiar --project-name scannertext .

MANIFEST=android/app/src/main/AndroidManifest.xml

# 2) App name shown under the icon
sed -i 's/android:label="scannertext"/android:label="سکانەری زیرەک"/' "$MANIFEST"

# 3) Storage permission for saving to gallery on old Android (<= 9)
if ! grep -q WRITE_EXTERNAL_STORAGE "$MANIFEST"; then
  sed -i 's#<application#<uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE" android:maxSdkVersion="29"/>\n    <application#' "$MANIFEST"
  sed -i 's#<application#<application android:requestLegacyExternalStorage="true"#' "$MANIFEST"
fi

# 4) SDK levels: CameraX needs minSdk 23, plugins compile against 36 / NDK 27
for f in android/app/build.gradle android/app/build.gradle.kts; do
  [ -f "$f" ] || continue
  sed -i -E 's/minSdk( =|) flutter\.minSdkVersion/minSdk\1 23/' "$f"
  sed -i -E 's/compileSdk( =|) flutter\.compileSdkVersion/compileSdk\1 36/' "$f"
  sed -i -E 's/targetSdk( =|) flutter\.targetSdkVersion/targetSdk\1 35/' "$f"
  sed -i -E 's/ndkVersion( =|) flutter\.ndkVersion/ndkVersion\1 "27.0.12077973"/' "$f"
done

# 5) Newer Kotlin / AGP / Gradle (plugins are built with Kotlin 2.1)
for f in android/settings.gradle android/settings.gradle.kts; do
  [ -f "$f" ] || continue
  sed -i -E 's/(id[ (]+"org\.jetbrains\.kotlin\.android"\)? version )"[0-9.]+"/\1"2.1.0"/' "$f"
  sed -i -E 's/(id[ (]+"com\.android\.application"\)? version )"[0-9.]+"/\1"8.9.1"/' "$f"
done
sed -i -E 's#gradle-[0-9.]+-(all|bin)\.zip#gradle-8.11.1-all.zip#' android/gradle/wrapper/gradle-wrapper.properties

echo "----- AndroidManifest.xml -----"; cat "$MANIFEST"
echo "----- app gradle -----"; cat android/app/build.gradle* || true
echo "----- settings gradle -----"; cat android/settings.gradle* android/gradle/wrapper/gradle-wrapper.properties || true

flutter pub get
dart run flutter_launcher_icons

flutter build apk --release --split-per-abi --target-platform android-arm64,android-arm

mkdir -p dist
cp build/app/outputs/flutter-apk/app-arm64-v8a-release.apk dist/SmartScanner.apk
cp build/app/outputs/flutter-apk/app-armeabi-v7a-release.apk dist/SmartScanner-old-phones.apk
ls -la dist
