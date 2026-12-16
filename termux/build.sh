#!/data/data/com.termux/files/usr/bin/env bash
# MAYA AI - build the debug APK cleanly in Termux. Prints BUILD SUCCESSFUL only when the APK really exists.
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
RED=$'\e[31m'; GRN=$'\e[32m'; YLW=$'\e[33m'; RST=$'\e[0m'
BUILD_DIR="$HOME/maya_build"            # no spaces in this path, Gradle/AAPT dislike them
OUT_DIR="$HOME/MAYA AI"
OUT_APK="$OUT_DIR/MAYA_AI.apk"
DL_DIR="$HOME/storage/downloads"
LOG="$HOME/maya_build.log"
fail(){ echo; echo "${RED}BUILD FAILED${RST}: $*"; exit 1; }

echo "== 1/5 Validate project =="
for f in settings.gradle.kts build.gradle.kts app/build.gradle.kts app/src/main/AndroidManifest.xml; do
  [ -s "$ROOT/$f" ] || fail "missing $f. Re-clone from GitHub or re-extract the archive."
done
command -v java >/dev/null 2>&1 || fail "Java not found. Run: bash termux/setup.sh"
JV=$(java -version 2>&1 | head -1 | sed -E 's/.*"([0-9]+)[."].*/\1/')
[ "${JV:-0}" -ge 17 ] 2>/dev/null || fail "Java 17+ needed (found ${JV:-none})"

if [ ! -s "$ROOT/debug.keystore" ] && [ -s "$ROOT/debug.keystore.base64" ]; then
  base64 -d "$ROOT/debug.keystore.base64" > "$ROOT/debug.keystore" || fail "could not decode debug.keystore.base64"
fi
[ -s "$ROOT/debug.keystore" ] || fail "debug.keystore missing."

echo "== 2/5 Check Android SDK =="
SDK="${ANDROID_HOME:-$ANDROID_SDK_ROOT}"
if [ -z "$SDK" ] || [ ! -f "$SDK/platforms/android-34/android.jar" ]; then
  for cand in "$HOME/android-sdk" "$HOME/Android/Sdk" "/data/data/com.termux/files/home/android-sdk"; do
    if [ -f "$cand/platforms/android-34/android.jar" ]; then
      SDK="$cand"
      export ANDROID_HOME="$SDK"
      export ANDROID_SDK_ROOT="$SDK"
      break
    fi
  done
fi
[ -n "$SDK" ] && [ -f "$SDK/platforms/android-34/android.jar" ] || fail "Android SDK platform 34 not found (ANDROID_HOME='${SDK}'). Install ARM SDK in ~/android-sdk or use GitHub Actions: docs/TERMUX_GUIDE.md"

[ -s "$ROOT/app/google-services.json" ] && echo "Firebase google-services.json: OK" || echo "${YLW}Warning: app/google-services.json missing (local mode only)${RST}"

echo "== 3/5 Prepare build folder ($BUILD_DIR) =="
mkdir -p "$BUILD_DIR"
( cd "$ROOT" && tar \
  --exclude=./build \
  --exclude=./app/build \
  --exclude=./.gradle \
  --exclude=./mayav2 \
  --exclude=./maya \
  --exclude=./.git \
  --exclude=./.aistudio \
  --exclude=./.build-outputs \
  --exclude=./public \
  --exclude=./local.properties \
  -cf - . ) | ( cd "$BUILD_DIR" && tar -xf - ) || fail "could not copy project"
echo "sdk.dir=$SDK" > "$BUILD_DIR/local.properties"
chmod +x "$BUILD_DIR/gradlew"

echo "== 4/5 Gradle build (first run downloads dependencies, can take 10+ minutes) =="
GRADLE_ARGS=(--no-daemon --console=plain assembleDebug)

if command -v aapt2 >/dev/null 2>&1; then
  AAPT2_BIN="$(command -v aapt2)"
  GRADLE_ARGS+=("-Pandroid.aapt2FromMavenOverride=$AAPT2_BIN")
  echo "Using Termux aapt2: $AAPT2_BIN"
elif [ "$(uname -m)" = "aarch64" ] || [ "$(uname -m)" = "armv7l" ]; then
  echo "${YLW}Warning: Termux aapt2 not found. Run 'pkg install aapt2' if resource linking fails on ARM.${RST}"
fi

# Adjust heap automatically on devices with <= 6 GB total RAM so Termux doesn't get killed by Android LMK
if [ -r /proc/meminfo ]; then
  MEM_KB=$(awk '/MemTotal:/ {print $2}' /proc/meminfo 2>/dev/null)
  if [ "${MEM_KB:-0}" -gt 0 ] && [ "${MEM_KB:-0}" -lt 6291456 ]; then
    echo "Low-RAM safeguard active: capping Gradle JVM heap to 1536m"
    GRADLE_ARGS+=("-Dorg.gradle.jvmargs=-Xmx1536m -XX:MaxMetaspaceSize=512m -Dfile.encoding=UTF-8")
  fi
fi

cd "$BUILD_DIR" || fail "cd"
set -o pipefail
./gradlew "${GRADLE_ARGS[@]}" 2>&1 | tee "$LOG"
STATUS=${PIPESTATUS[0]}
if [ "$STATUS" -ne 0 ]; then
  echo; echo "---- last 30 log lines ----"; tail -n 30 "$LOG"; echo "---------------------------"
  grep -qi "aapt2" "$LOG" && echo "Hint: aapt2 problem. Install it: pkg install aapt2"
  grep -qi "SDK location not found\|platform.*not found\|android.jar" "$LOG" && echo "Hint: Android SDK path/platform problem. Check ANDROID_HOME."
  grep -qi "OutOfMemory\|Java heap" "$LOG" && echo "Hint: not enough memory. Close other apps, or set org.gradle.jvmargs=-Xmx1g in gradle.properties"
  grep -qi "UnknownHost\|Could not resolve\|timed out" "$LOG" && echo "Hint: network problem while downloading dependencies. Check internet and retry."
  fail "Gradle exited with code $STATUS. Full log: $LOG. See docs/TROUBLESHOOTING.md"
fi

echo "== 5/5 Verify and copy APK =="
APK="$BUILD_DIR/app/build/outputs/apk/debug/app-debug.apk"
[ -s "$APK" ] || fail "Gradle reported success but the APK file is missing: $APK"
mkdir -p "$OUT_DIR" && cp "$APK" "$OUT_APK" || fail "could not copy APK to $OUT_APK"
mkdir -p "$ROOT/mayav2" && cp "$APK" "$ROOT/mayav2/mayav2.apk" || true
mkdir -p "$ROOT/maya" && cp "$APK" "$ROOT/maya/maya.apk" || true
if [ -d "$DL_DIR" ]; then
  cp "$APK" "$DL_DIR/MAYA_AI.apk" && echo "Also copied to Downloads: $DL_DIR/MAYA_AI.apk"
fi
[ -s "$OUT_APK" ] || fail "APK copy is empty"
echo; echo "${GRN}BUILD SUCCESSFUL${RST}"; echo; echo "APK:"
echo "  $OUT_APK"
[ -s "$DL_DIR/MAYA_AI.apk" ] && echo "  $DL_DIR/MAYA_AI.apk"
echo "Install: bash termux/install-guide.sh"
