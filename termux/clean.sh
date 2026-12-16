#!/data/data/com.termux/files/usr/bin/env bash
# Removes build folders and logs. Your source and the finished APK in ~/MAYA AI are kept.
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
rm -rf "$HOME/maya_build" "$HOME/maya_build.log" "$ROOT/build" "$ROOT/app/build" "$ROOT/.gradle"
echo "Cleaned. (Kept: source files and ~/MAYA AI/MAYA_AI.apk)"
