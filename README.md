# LectureScribe (v1.0.0)

Native Android app (Kotlin + Jetpack Compose Material 3) for Persian/English bilingual university students to transcribe lecture recordings with **Gemini Transcribe (`gemini-transcribe-1`)** and generate structured exam-ready study guides with **Gemini Flash-Lite (`gemini-3.5-flash-lite`)**.

## Features
- **Import & Share Receiver:** Pick audio/video via SAF (`MP3, MP4, M4A, WAV, OGG, OPUS, AAC, FLAC, WebM, AMR`) or share voice notes directly into LectureScribe from any app.
- **On-Device Audio Preprocessing:** Extracts AAC tracks from MP4/MOV/WebM with `MediaExtractor` + `MediaMuxer` (lossless remux when AAC; `MediaCodec` transcoding when needed) and converts AMR to M4A on-device. Never modifies the original file.
- **Resumable Uploads & Background Mode:** Uses the Gemini Files API with 4 MB chunked resumable uploads (`>= 15 MB`) and automatic `background: true` polling for lectures over 20 minutes inside an Android Foreground Service.
- **Bilingual Persian/English Support:** UTF-8 byte-offset word parsing for Persian, per-paragraph RTL/LTR direction detection, Vazirmatn + bundled offline NotoSansArabic/Inter fonts, and Jalali (Solar Hijri) session dates with Gregorian toggle.
- **Study Tools & Export:** Structured 9-section study summary, pause-split searchable transcript with tap-to-show timestamps, key-terms glossary, tap-to-reveal exam Q&A, flip flashcards with persisted mastery state, and `.txt` / `.md` / `.srt` / RTL-correct `.pdf` export.
- **Privacy & Security:** API key stored encrypted via `EncryptedSharedPreferences` (Android Keystore), never logged, cleartext HTTP disabled (`usesCleartextTraffic="false"`).

## How to Get a Gemini API Key
1. Open [Google AI Studio](https://aistudio.google.com/apikey) and sign in with your Google account.
2. Click **Create API key** and copy the generated key.
3. Open **LectureScribe → Settings**, paste the key, tap **Save Key**, and tap **Test Connection** to verify.

Free-tier limits (reset daily at midnight Pacific Time):
- `gemini-transcribe-1`: 300 requests/day, 30 RPM, 100k tokens/min (~1 hour of audio ≈ 90k tokens).
- `gemini-3.5-flash-lite`: ~500 requests/day.

## Building the Project
### Requirements
- JDK 17
- Android SDK 35 (`compileSdk = 35`, `targetSdk = 35`, `minSdk = 26`)
- Gradle 8.11.1

### Local Build
If `gradle/wrapper/gradle-wrapper.jar` is not yet generated in your clone, run once:
```bash
gradle wrapper --gradle-version 8.11.1
```
Then build the debug APK:
```bash
./gradlew assembleDebug
```
The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

### CI Note (GitHub Actions)
In your GitHub Actions workflow, use `gradle/actions/setup-gradle@v4` (or commit `gradle/wrapper/gradle-wrapper.jar` once) before running `./gradlew assembleDebug`.
