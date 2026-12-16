#!/data/data/com.termux/files/usr/bin/env bash
# MAYA AI - Termux setup. Checks environment, restores debug keystore if needed, installs Termux tools.
# Usage:  cd ~/MAYA_AI && bash termux/setup.sh
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
RED=$'\e[31m'; GRN=$'\e[32m'; YLW=$'\e[33m'; RST=$'\e[0m'
ok(){ echo "${GRN}[ OK ]${RST} $*"; }; warn(){ echo "${YLW}[WARN]${RST} $*"; WARNS=$((WARNS+1)); }; bad(){ echo "${RED}[FAIL]${RST} $*"; FAILS=$((FAILS+1)); }
FAILS=0; WARNS=0
echo "== MAYA AI setup =="; echo "Project: $ROOT"

# 1. Termux?
if [ -n "$TERMUX_VERSION" ] || [ -d /data/data/com.termux/files/usr ]; then
  ok "Termux detected ${TERMUX_VERSION:-}"; IN_TERMUX=1
else
  warn "This does not look like Termux. Package installation is skipped; only checks are done."; IN_TERMUX=0
fi
echo "CPU: $(uname -m)"

# 2. Storage access
if [ "$IN_TERMUX" = 1 ]; then
  if [ -d "$HOME/storage/downloads" ]; then
    ok "Storage access granted (~/storage)"
  else
    warn "No storage access. Run: termux-setup-storage  (then re-run this script)"
  fi
fi

# 3. Termux packages
need=""
for c in java unzip zip git wget; do command -v "$c" >/dev/null 2>&1 || need="$need $c"; done
if [ -n "$need" ]; then
  if [ "$IN_TERMUX" = 1 ]; then
    echo "Installing missing tools:$need"
    pkg update -y >/dev/null 2>&1
    pkg install -y openjdk-17 unzip zip git wget >/dev/null 2>&1 || warn "pkg install had problems"
  else
    bad "Missing commands:$need"
  fi
fi
if [ "$IN_TERMUX" = 1 ]; then
  command -v gradle >/dev/null 2>&1 || { echo "Installing gradle..."; pkg install -y gradle >/dev/null 2>&1; }
  command -v aapt2 >/dev/null 2>&1 || { echo "Installing aapt2 (Termux Android ARM resource compiler)..."; pkg install -y aapt2 >/dev/null 2>&1 || warn "aapt2 package not available"; }
fi

for c in java unzip zip git; do
  command -v "$c" >/dev/null 2>&1 && ok "$c found" || bad "$c missing"
done
command -v gradle >/dev/null 2>&1 && ok "gradle found: $(gradle --version 2>/dev/null | grep -m1 '^Gradle')" || warn "gradle not found"
command -v aapt2 >/dev/null 2>&1 && ok "aapt2 found ($(command -v aapt2))" || warn "aapt2 not found: official Gradle aapt2 cannot run on Android ARM; run 'pkg install aapt2'"

# 4. Java version
if command -v java >/dev/null 2>&1; then
  JV=$(java -version 2>&1 | head -1 | sed -E 's/.*"([0-9]+)[."].*/\1/')
  if [ "${JV:-0}" -ge 17 ] 2>/dev/null; then
    ok "Java $JV"
  else
    bad "Java 17+ required, found: ${JV:-unknown}. Run: pkg install openjdk-17"
  fi
fi

# 5. Android SDK auto-detection
SDK="${ANDROID_HOME:-$ANDROID_SDK_ROOT}"
if [ -z "$SDK" ] || [ ! -f "$SDK/platforms/android-34/android.jar" ]; then
  for cand in "$HOME/android-sdk" "$HOME/Android/Sdk" "/data/data/com.termux/files/home/android-sdk"; do
    if [ -f "$cand/platforms/android-34/android.jar" ]; then
      SDK="$cand"
      break
    fi
  done
fi

if [ -n "$SDK" ] && [ -f "$SDK/platforms/android-34/android.jar" ]; then
  ok "Android SDK platform 34 at $SDK"
  echo "sdk.dir=$SDK" > "$ROOT/local.properties"
  ok "local.properties written"
else
  bad "Android SDK (platform android-34) not found. Termux does NOT ship it."
  echo "      Options: (a) Install an ARM Android SDK (platforms/android-34) at ~/android-sdk or set ANDROID_HOME"
  echo "               (b) Cloud build via GitHub Actions (.github/workflows/build.yml) — see docs/TERMUX_GUIDE.md"
fi

# 6. Restore debug.keystore from debug.keystore.base64 if missing
if [ ! -s "$ROOT/debug.keystore" ] && [ -s "$ROOT/debug.keystore.base64" ]; then
  if base64 -d "$ROOT/debug.keystore.base64" > "$ROOT/debug.keystore" 2>/dev/null; then
    ok "Restored debug.keystore from debug.keystore.base64"
  else
    warn "Could not decode debug.keystore.base64"
  fi
elif [ -s "$ROOT/debug.keystore" ]; then
  ok "debug.keystore present"
else
  bad "debug.keystore missing"
fi

# 7. Gradle wrapper
if [ -s "$ROOT/gradle/wrapper/gradle-wrapper.jar" ]; then
  ok "gradle-wrapper.jar present"
elif command -v gradle >/dev/null 2>&1; then
  echo "Creating Gradle wrapper (needs internet)..."
  (cd "$ROOT" && gradle wrapper --gradle-version 8.9 >/dev/null 2>&1) && ok "wrapper created" || warn "could not create wrapper; ./gradlew will fall back to 'gradle' on PATH"
else
  warn "gradle-wrapper.jar missing and gradle not installed"
fi

# 8. Core project files
for f in settings.gradle.kts build.gradle.kts app/build.gradle.kts app/src/main/AndroidManifest.xml app/src/main/java/com/mrluma/maya/MainActivity.kt; do
  [ -s "$ROOT/$f" ] && ok "$f" || bad "missing/empty: $f"
done
[ -s "$ROOT/app/google-services.json" ] && ok "app/google-services.json" || warn "app/google-services.json missing (Firebase cloud login disabled; local mode works)"
chmod +x "$ROOT/gradlew" "$ROOT"/termux/*.sh 2>/dev/null

echo; echo "== Summary: $FAILS blocker(s), $WARNS warning(s) =="
if [ "$FAILS" -gt 0 ]; then
  echo "${RED}Fix the [FAIL] items above, then run setup again.${RST}"
  exit 1
fi
echo "${GRN}Ready. Next: bash termux/build.sh${RST}"
