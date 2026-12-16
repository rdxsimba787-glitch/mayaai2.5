# Termux & GitHub Build Guide

## Route A — GitHub Actions (cloud APK build, works from any phone browser)
1. Push this repository to GitHub (private or public).
2. Open the repo on GitHub → **Actions** → *Build MAYA AI APK* → **Run workflow** (or push a commit).
3. Download the **MAYA-AI-APK** artifact (`app-debug.apk`) and install it.

## Route B — Build inside Termux from GitHub
Termux has Java 17, Gradle, Git, and ARM `aapt2`. It does **not** pre-install Android SDK platform 34, so you need an ARM Android SDK (e.g., `~/android-sdk/platforms/android-34/android.jar`).

```bash
termux-setup-storage
pkg update -y && pkg install -y git openjdk-17 gradle aapt2 unzip zip
git clone https://github.com/<USERNAME>/<REPO>.git ~/MAYA_AI
cd ~/MAYA_AI
bash termux/setup.sh      # verifies Java 17, aapt2, SDK 34, debug.keystore, wrapper
bash termux/build.sh      # builds cleanly in ~/maya_build and copies APK to ~/storage/downloads/MAYA_AI.apk
bash termux/install-guide.sh
```

`termux/build.sh` automatically:
- Excludes `.git/`, `mayav2/`, and old build folders when staging into `~/maya_build`.
- Restores `debug.keystore` from `debug.keystore.base64` if missing.
- Passes `-Pandroid.aapt2FromMavenOverride=$(command -v aapt2)` for ARM Android.
- Caps Gradle JVM memory on low-RAM phones so Termux does not get killed mid-build.
- Copies the finished APK to `~/storage/downloads/MAYA_AI.apk` and `~/MAYA AI/MAYA_AI.apk`.

## Moving projects made inside the app to Termux
The Code/Website/APK builders export `Download/MAYA/<name>.zip`. In Termux:
1. `termux-setup-storage`
2. `echo "allow-external-apps=true" >> ~/.termux/termux.properties && termux-reload-settings`
3. In MAYA AI: Permissions → *Run commands in Termux* → Enable.
