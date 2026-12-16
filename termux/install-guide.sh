#!/data/data/com.termux/files/usr/bin/env bash
# Shows how to install the APK. Opens the installer if the APK exists and termux-open is available.
APK_DL="$HOME/storage/downloads/MAYA_AI.apk"
APK_HOME="$HOME/MAYA AI/MAYA_AI.apk"
APK=""
if [ -s "$APK_DL" ]; then
  APK="$APK_DL"
elif [ -s "$APK_HOME" ]; then
  APK="$APK_HOME"
fi

cat <<TXT
== Install MAYA AI ==
1. APK location:  ${APK:-$APK_DL (or $APK_HOME)}
2. Install from Android Files / Downloads folder, or run:  termux-open "$APK"
3. If Android blocks installation: Settings -> Apps -> Special access -> Install unknown apps -> allow for Files / Termux.
4. Open MAYA AI, sign in with Google in Licence & Account if needed, or Menu -> API Key for your Gemini/OpenRouter key.
5. Menu -> Permissions: enable Microphone (and optional Accessibility / Overlay).
TXT

if [ -n "$APK" ] && [ -s "$APK" ]; then
  echo
  echo "APK found ($(du -h "$APK" | cut -f1)): $APK"
  command -v termux-open >/dev/null 2>&1 && termux-open "$APK"
else
  echo
  echo "APK not found yet. Run: bash termux/build.sh"
fi
