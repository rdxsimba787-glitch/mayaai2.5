# MAYA AI - Project Info
| | |
|---|---|
| App | MAYA AI (package `com.mrluma.maya`, v1.0.0) |
| Assistant | MAYA |
| Owner / Developer | Sohan |
| Company | Mr Luma |
| Stack | Kotlin 1.9.24, Jetpack Compose (BOM 2024.06), Material 3, MVVM, Room, DataStore, WorkManager, CameraX, ML Kit OCR, OkHttp, AGP 8.5.2, Gradle 8.9, compileSdk 34, minSdk 26 |

## Architecture
- `data/` Room database (chats, messages, memories, people, reminders, expenses, incoming messages, projects), DataStore settings, encrypted API-key store, `AiClient` (Gemini, OpenRouter, OpenAI-compatible), Open-Meteo weather.
- `voice/VoiceManager` Android SpeechRecognizer + TextToSpeech, audio focus, network retry, interruption.
- `Assistant` shared brain (chat, voice, floating panel). `tools/CommandRouter` handles phone commands before asking the AI.
- `service/` NotificationListener, AccessibilityService, FloatingService (bubble + mini panel + Edge Glow), ScreenCaptureService (MediaProjection, one frame).
- `tools/` Messaging (user-confirmed drafts), Termux bridge, project files/zip export, AI project parser, website and Android project templates, OCR.
- `ui/` Compose screens, one `MayaVM`.

## Honest status (nothing below has been compiled or run by the author)
The author had no Android SDK, no Gradle and no internet while writing this code. **The source has never been compiled.** Expect a few compile errors on the first build; they are usually one-line fixes (paste the error into MAYA's "Diagnose log" or into any AI).

| Area | Status |
|---|---|
| Gradle files, manifest, resources | XML well-formed (checked); Gradle **untested** |
| Kotlin sources | **not compiled** (brace balance checked only) |
| Termux scripts | syntax checked with `bash -n`; failure path tested without SDK; success path **untested** |
| Home, menu, chat, memory, people, reminders, expenses | **untested** |
| Voice STT/TTS (bn/en/hi) | **untested** (needs Google speech service + voice data) |
| Camera Vision, OCR, Screen Scan | **untested** |
| Floating bubble, Edge Glow, Notification listener, Accessibility | **untested** |
| Code/Website/APK builders, Termux RUN_COMMAND | **untested** |
| Gemini Live streaming | **not implemented** (Android TTS fallback only) |
| Bengali/Hindi on-device OCR | **not implemented** (use AI vision) |
| Automatic replies | **intentionally not implemented** (drafts only, you press Send) |
| `gradle-wrapper.jar` | **not included** (it must be downloaded from Gradle; `termux/setup.sh` creates it) |
