#!/usr/bin/env bash
# App Maker APK — manual build, no Gradle, no Android Studio.
# Needs: JDK 17+ (javac, keytool) and Android SDK (android.jar + build-tools).
# Set ANDROID_HOME to your SDK, e.g. ~/Android/Sdk
#   export ANDROID_HOME=$HOME/Android/Sdk
#   ./build.sh
# Output: appmaker.apk (signed, sideloadable).
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK path}"
PLATFORM="$ANDROID_HOME/platforms/android-34/android.jar"
BT="$ANDROID_HOME/build-tools/34.0.0"
[ -f "$PLATFORM" ] || { echo "Missing $PLATFORM — install: sdkmanager \"platforms;android-34\" \"build-tools;34.0.0\""; exit 1; }
rm -rf build && mkdir -p build/gen build/obj build/dex
"$BT/aapt2" compile --dir app/src/main/res -o build/res.zip
"$BT/aapt2" link -o build/appmaker-unsigned.apk \
  -I "$PLATFORM" --manifest app/src/main/AndroidManifest.xml \
  --java build/gen build/res.zip --auto-add-overlay
# NOTE: android.jar must be on -classpath, NOT -bootclasspath.
# -bootclasspath replaces the JDK bootstrap classes, hiding
# java.lang.invoke.LambdaMetafactory, so javac fails on lambdas:
# "cannot find symbol: method metafactory ... interface LambdaMetafactory".
javac -source 8 -target 8 -classpath "$PLATFORM" \
  -d build/obj build/gen/com/ostral/appmaker/R.java \
  app/src/main/java/com/ostral/appmaker/MainActivity.java
# --lib android.jar so d8 can resolve the interfaces lambdas desugar
# against (Runnable, View$OnClickListener, Activity). Without it d8
# warns they "were not found" and the desugaring may be incomplete.
"$BT/d8" --lib "$PLATFORM" --output build/dex build/obj/com/ostral/appmaker/*.class
python3 -c "import zipfile; z=zipfile.ZipFile('build/appmaker-unsigned.apk','a'); z.write('build/dex/classes.dex','classes.dex'); z.close()"
"$BT/zipalign" -f 4 build/appmaker-unsigned.apk build/appmaker-aligned.apk
# Release signing: in CI the permanent keystore arrives as the
# KEYSTORE_BASE64 secret, so updates install in place. Locally, with
# no secret present, fall back to the throwaway debug keystore as before.
if [ -n "${KEYSTORE_BASE64:-}" ]; then
  printf '%s' "$KEYSTORE_BASE64" | tr -d ' \t\r\n' | base64 -d > build/release.keystore
  "$BT/apksigner" sign --ks build/release.keystore --ks-type PKCS12 \
    --ks-pass "pass:$KEYSTORE_PASSWORD" --ks-key-alias "${KEY_ALIAS:-appmaker}" \
    --key-pass "pass:$KEY_PASSWORD" \
    --out appmaker.apk build/appmaker-aligned.apk
  rm -f build/release.keystore
else
  # keytool does not create parent dirs: a fresh runner has no ~/.android/.
  mkdir -p ~/.android
  [ -f ~/.android/appmaker-debug.keystore ] || keytool -genkeypair -v -keystore ~/.android/appmaker-debug.keystore -storepass android -alias appmaker -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=App Maker, O=Ostral"
  "$BT/apksigner" sign --ks ~/.android/appmaker-debug.keystore --ks-pass pass:android --out appmaker.apk build/appmaker-aligned.apk
fi
"$BT/apksigner" verify appmaker.apk && ls -l appmaker.apk
