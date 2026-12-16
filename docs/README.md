# MAYA AI - native Android AI assistant (Kotlin + Jetpack Compose)

বাংলা সারসংক্ষেপ: এটি MAYA AI অ্যাপের পূর্ণ সোর্স কোড। এই কোড লেখার সময় Android SDK ছিল না, তাই এটি **এখনো কম্পাইল করে পরীক্ষা করা হয়নি**। ফোনের Termux-এ সম্পূর্ণ Android বিল্ড সাধারণত চলে না। সবচেয়ে সহজ পথ: ZIP GitHub-এ আপলোড করুন, *Actions → Build MAYA AI APK* চালান, তৈরি APK ফোনে ডাউনলোড করুন। বিস্তারিত: `TERMUX_GUIDE.md`।

## What it contains
Home screen with animated original avatar, listening/speaking animation, weather (Open-Meteo) and clock; AI chat with Markdown, memory, rename/delete/copy/share; voice conversation (Bengali, English, Hindi) with interruption, continuous mode, retry on network loss; camera vision and OCR; screen scan (MediaProjection, user-consented, one frame); reminders; BDT expenses; saved people; message drafts for WhatsApp/Messenger/Telegram (you press Send); floating bubble, Edge Glow, permission dashboard; Code Builder, Website Builder (real WebView preview), APK Builder, Termux bridge.

Original branding only: the avatar, logo and layout are drawn in code. No third-party assets.

## Build routes
1. **GitHub Actions (recommended)**: upload this folder to a GitHub repo → Actions → *Build MAYA AI APK* → download artifact `MAYA_AI_APK`.
2. **Termux** (only if you have an ARM Android SDK): `bash termux/setup.sh && bash termux/build.sh`.
3. **Android Studio** (PC): open the folder, press Run.

First read `PROJECT_INFO.md` for what is tested and what is not.
