#!/usr/bin/env bash
set -Eeuo pipefail

ROOT_DIR="$(pwd)"
TOOLS_DIR="$HOME/.render-android-tools"
SDK_ROOT="$HOME/android-sdk"
TMP_DIR="${TMPDIR:-/tmp}/render-android-build"
PROJECT_DIR="$ROOT_DIR/m4a-to-mp3-android"
PUBLISH_DIR="$ROOT_DIR/public"

mkdir -p "$TOOLS_DIR" "$SDK_ROOT" "$TMP_DIR" "$PUBLISH_DIR" "$HOME/.android"

echo "==> Installing JDK 17"
if [ ! -x "$TOOLS_DIR/jdk-17/bin/java" ]; then
  curl -fL --retry 3 --retry-delay 2 \
    "https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse" \
    -o "$TMP_DIR/jdk17.tar.gz"
  tar -xzf "$TMP_DIR/jdk17.tar.gz" -C "$TOOLS_DIR"
  JDK_EXTRACTED="$(find "$TOOLS_DIR" -maxdepth 1 -type d -name 'jdk-17*' | head -n 1)"
  test -n "$JDK_EXTRACTED"
  rm -rf "$TOOLS_DIR/jdk-17"
  mv "$JDK_EXTRACTED" "$TOOLS_DIR/jdk-17"
fi
export JAVA_HOME="$TOOLS_DIR/jdk-17"
export PATH="$JAVA_HOME/bin:$PATH"
java -version

echo "==> Installing Gradle 9.6.0"
if [ ! -x "$TOOLS_DIR/gradle-9.6.0/bin/gradle" ]; then
  curl -fL --retry 3 --retry-delay 2 \
    "https://services.gradle.org/distributions/gradle-9.6.0-bin.zip" \
    -o "$TMP_DIR/gradle.zip"
  unzip -q "$TMP_DIR/gradle.zip" -d "$TOOLS_DIR"
fi
export PATH="$TOOLS_DIR/gradle-9.6.0/bin:$PATH"

echo "==> Installing Android command-line tools"
if [ ! -x "$SDK_ROOT/cmdline-tools/latest/bin/sdkmanager" ]; then
  curl -fL --retry 3 --retry-delay 2 \
    "https://dl.google.com/android/repository/commandlinetools-linux-15859902_latest.zip" \
    -o "$TMP_DIR/android-tools.zip"
  echo "4e4c464f145a7512b57d088ac6c278c03c9eea610886b35a5e0804e74eedf583  $TMP_DIR/android-tools.zip" | sha256sum -c -
  mkdir -p "$TMP_DIR/android-tools-unpacked" "$SDK_ROOT/cmdline-tools/latest"
  unzip -q "$TMP_DIR/android-tools.zip" -d "$TMP_DIR/android-tools-unpacked"
  cp -a "$TMP_DIR/android-tools-unpacked/cmdline-tools/." "$SDK_ROOT/cmdline-tools/latest/"
fi
export ANDROID_HOME="$SDK_ROOT"
export ANDROID_SDK_ROOT="$SDK_ROOT"
export PATH="$SDK_ROOT/platform-tools:$SDK_ROOT/cmdline-tools/latest/bin:$PATH"

echo "==> Accepting Android SDK licenses"
set +o pipefail
yes | sdkmanager --sdk_root="$SDK_ROOT" --licenses >/tmp/android-sdk-licenses.log 2>&1
set -o pipefail

echo "==> Installing Android API 37"
sdkmanager --sdk_root="$SDK_ROOT" "platforms;android-37.2" "build-tools;36.0.0" "platform-tools"
# Compose BOM 2026.12.00 resolves AndroidX artifacts that require API 37.1+.
# Keep compileSdk=37 in Gradle and leave Android 37.2 at its canonical SDK package path.
# Do not symlink the package: AGP validates the SDK package path from source.properties.

echo "==> Preparing a separate-install variant"
python3 - <<'PY'
from pathlib import Path
p = Path("m4a-to-mp3-android/app/build.gradle.kts")
s = p.read_text()
old = 'applicationIdSuffix = ".debug"'
new = 'applicationIdSuffix = ".render"'
if old not in s:
    raise SystemExit("Expected debug applicationIdSuffix was not found; refusing to alter the package identity silently.")
s = s.replace(old, new, 1)

# AndroidX Compose BOM 2026.12.00 needs API 37.1+. Install platform 37.2
# and explicitly select its minor API level so AGP does not fall back to 37.0.
compile_sdk = "    compileSdk = 37\n"
minor_sdk = "    compileSdkMinor = 2\n"
if s.count(compile_sdk) != 1:
    raise SystemExit("Expected exactly one compileSdk = 37 declaration.")
if s.count(minor_sdk) > 1:
    raise SystemExit("Duplicate compileSdkMinor declarations found.")
if minor_sdk not in s:
    s = s.replace(compile_sdk, compile_sdk + minor_sdk, 1)
p.write_text(s)
PY

echo "==> Applying build-only source fixes"
python3 - <<'PY'
from pathlib import Path

worker = Path("m4a-to-mp3-android/app/src/main/java/ru/pirtech/m4atomp3/VKDownloadWorker.kt")
source = worker.read_text()
override = """    override fun onStopped() {
        runCatching { YoutubeDL.getInstance().destroyProcessById(PROCESS_ID) }
        super.onStopped()
    }

"""
if override not in source:
    raise SystemExit("Expected obsolete CoroutineWorker.onStopped override was not found.")
worker.write_text(source.replace(override, "", 1))

test_source = Path("m4a-to-mp3-android/app/src/main/java/ru/pirtech/m4atomp3/VKLinkNormalizerTest.kt")
test_target = Path("m4a-to-mp3-android/app/src/test/java/ru/pirtech/m4atomp3/VKLinkNormalizerTest.kt")
if test_source.exists():
    test_target.parent.mkdir(parents=True, exist_ok=True)
    if test_target.exists() and test_target.read_text() != test_source.read_text():
        raise SystemExit("Conflicting destination exists for VKLinkNormalizerTest.")
    test_target.write_text(test_source.read_text())
    test_source.unlink()
elif not test_target.exists():
    raise SystemExit("VKLinkNormalizerTest was not found in either source set.")

print("Removed obsolete onStopped override and moved JUnit test into src/test.")
PY

echo "==> Applying Android native-library packaging fix"
python3 - <<'PY'
from pathlib import Path

manifest = Path("m4a-to-mp3-android/app/src/main/AndroidManifest.xml")
manifest_text = manifest.read_text()
old_manifest = '        android:usesCleartextTraffic="false"\n        android:extractNativeLibs="true">'
new_manifest = '        android:usesCleartextTraffic="false">'
if old_manifest in manifest_text:
    manifest_text = manifest_text.replace(old_manifest, new_manifest, 1)
elif 'android:extractNativeLibs="true"' in manifest_text:
    raise SystemExit("Unexpected extractNativeLibs manifest layout; refusing a broad replacement.")
manifest.write_text(manifest_text)

gradle_file = Path("m4a-to-mp3-android/app/build.gradle.kts")
gradle_text = gradle_file.read_text()
old_jni = '        jniLibs { pickFirsts += "**/libc++_shared.so" }'
new_jni = '''        jniLibs {
            useLegacyPackaging = true
            pickFirsts += "**/libc++_shared.so"
        }'''
if old_jni in gradle_text:
    gradle_text = gradle_text.replace(old_jni, new_jni, 1)
elif "useLegacyPackaging = true" not in gradle_text:
    raise SystemExit("Expected jniLibs packaging block was not found.")
gradle_file.write_text(gradle_text)

if 'android:extractNativeLibs="true"' in manifest_text:
    raise SystemExit("extractNativeLibs remained in AndroidManifest.xml.")
if "useLegacyPackaging = true" not in gradle_text:
    raise SystemExit("Legacy native-library packaging was not configured.")
print("Moved extractNativeLibs from AndroidManifest.xml to jniLibs.useLegacyPackaging.")
PY

echo "==> Restoring persistent Render signing key"
if [ -n "${ANDROID_DEBUG_KEYSTORE_B64:-}" ]; then
  printf '%s' "$ANDROID_DEBUG_KEYSTORE_B64" | base64 -d > "$HOME/.android/debug.keystore"
else
  keytool -genkeypair -v -keystore "$HOME/.android/debug.keystore" \
    -storetype PKCS12 -storepass android -alias androiddebugkey -keypass android \
    -dname "CN=Android Debug,O=Android,C=US" -keyalg RSA -keysize 2048 -validity 10000
fi

echo "==> Compiling, linting and testing"
cd "$PROJECT_DIR"
gradle --no-daemon --console=plain --stacktrace :app:assembleDebug :app:lintDebug :app:testDebugUnitTest

SOURCE_APK="$PROJECT_DIR/app/build/outputs/apk/debug/app-debug.apk"
test -s "$SOURCE_APK"
APKSIGNER="$(find "$SDK_ROOT/build-tools" -type f -name apksigner | sort -V | tail -n 1)"
test -n "$APKSIGNER" && test -x "$APKSIGNER"
"$APKSIGNER" verify --verbose "$SOURCE_APK"
unzip -t "$SOURCE_APK" >/dev/null
APK_SIZE="$(stat -c '%s' "$SOURCE_APK")"
test "$APK_SIZE" -gt 15000000
# Materialize the entry list first so grep's early exit cannot SIGPIPE unzip
# while pipefail is enabled.
unzip -Z1 "$SOURCE_APK" > "$TMP_DIR/apk-entries.txt"
grep -q '^lib/arm64-v8a/' "$TMP_DIR/apk-entries.txt"
grep -q '^lib/x86_64/' "$TMP_DIR/apk-entries.txt"

APK_NAME="M4A-to-MP3-Android-v1.5.0-render.apk"
cp "$SOURCE_APK" "$PUBLISH_DIR/$APK_NAME"
sha256sum "$PUBLISH_DIR/$APK_NAME" > "$PUBLISH_DIR/SHA256SUMS.txt"

cat > "$PUBLISH_DIR/index.html" <<'HTML'
<!doctype html>
<html lang="ru">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>Конвертер медиа — Android 1.5.0</title>
  <style>
    body{margin:0;min-height:100vh;display:grid;place-items:center;background:#101116;color:#f5f5f7;font:16px system-ui,sans-serif}
    main{width:min(560px,calc(100% - 40px));padding:28px;box-sizing:border-box;border:1px solid #343640;border-radius:26px;background:#1a1b22}
    h1{font-size:25px;margin:0 0 8px}p{color:#bfc1ca;line-height:1.55}
    a{display:block;margin-top:22px;padding:15px 18px;border-radius:16px;background:#e8e9ef;color:#171820;text-align:center;text-decoration:none;font-weight:700}
    small{display:block;margin-top:18px;color:#9295a1;line-height:1.5}
  </style>
</head>
<body>
  <main>
    <h1>Конвертер медиа 1.5.0</h1>
    <p>Android APK, собранный через Render. Этот вариант устанавливается отдельно и не заменяет версию, подписанную GitHub.</p>
    <a href="/M4A-to-MP3-Android-v1.5.0-render.apk" download>Скачать APK</a>
    <small>Перед установкой проверьте, что Android разрешает установку из используемого браузера или файлового менеджера.</small>
  </main>
</body>
</html>
HTML

echo "==> APK ready: $PUBLISH_DIR/$APK_NAME ($APK_SIZE bytes)"
