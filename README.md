# Noted

**Noted** is an offline-first Android personal assistant and notification triage app built in native Kotlin and Jetpack Compose with a Nothing OS–inspired light/dark UI. It passively captures incoming messaging/email notifications, extracts tasks, deadlines, and plans in English and Hinglish locally on-device, and turns them into a daily schedule with local reminders, direct reply drafts, and Glance home-screen widgets.

## Showcase

| | |
| :---: | :---: |
| ![Daily Brief](screenshots/01_Daily_Brief.png) | ![Schedule](screenshots/02_Schedule.png) |
| ![Light Mode](screenshots/03_Light_Mode.png) | ![Direct Reply](screenshots/04_Direct_Reply.png) |
| ![Assistant Commands](screenshots/05_Assistant_Commands.png) | ![AI Reply Drafts](screenshots/06_AI_Reply_Drafts.png) |
| ![Home Widgets](screenshots/07_Home_Widgets.png) | ![Priority Radar](screenshots/08_Priority_Radar.png) |
| ![Noise Filter](screenshots/09_Noise_Filter.png) | ![Monitored Apps](screenshots/10_Monitored_Apps.png) |
| ![Private On-Device AI](screenshots/11_Private_On_Device_AI.png) | ![Early Access & AI Tip](screenshots/12_Early_Access_And_AI_Tip.png) |

> **Note:** Noted is still in active development (early beta). For noticeably better reply drafts, Hinglish understanding, and multi-message accuracy, open **Profile & AI** inside the app and download the **Enhanced AI (Qwen2.5 1.5B)** option.
## Key Features

- **100% On-Device Capture & Extraction (`NotificationListenerService` + Room):**
  - Captures WhatsApp (`MessagingStyle`), Instagram Direct Messages (`com.instagram.android` / `com.instagram.lite`, DMs only with strict social/reel noise filtering), Gmail, Outlook, and Telegram notifications locally without cloud servers or API costs.
  - Handles WhatsApp/Instagram group summary deduplication, short-window message bundling, Hinglish/English date & time-range parsing, and DM vs. Group relevance rules (using configurable `My Name / Aliases`).
  - Preserves inline `RemoteInput` reply actions on WhatsApp & Instagram DM notifications for 1-tap **Direct Reply**.
  - Supports **WhatsApp Export Chat** imports via Android's Share Sheet (`text/plain`, `text/*`, `application/zip`).
- **4-Tab Workspace:**
  - **Home:** Daily Brief (with offline Android TTS playback), Daily Progress, Free Window & Focus timer, active `DO NOW` card, and Quick Inbox preview.
  - **Calendar (`Schedule` | `Important`):** Chronological day timeline, overlap/conflict alerts, optional read-only device calendar collision checks, and a dedicated `Important` radar for exams, deadlines, and schedule shifts.
  - **Inbox (`Pending` | `Raw Feed`):** Swipeable triage cards with Undo, expandable `View Source` drawer, VIP/Normal/Mute sender tiers, and direct notification reply drafts.
  - **Profile:** Free Window routine settings, alias configuration, local reminder cadence, permission health, Two-Tier On-Device AI controls, and local JSON backup/reset.
- **Assistant Command Sheet & Quick Settings Tile:**
  - Natural-language text and voice (`SpeechRecognizer`) command bar plus an Android Quick Settings tile (`Noted`) to set alarms, start Focus/DND, reschedule tasks, or ask questions over recent local notification memory.
- **Two-Tier Optional On-Device LLM (`LiteRT-LM` + ML Kit GenAI):**
  - Tier 1 (`SmolLM2-135M-Instruct`) and Tier 2 (`Qwen2.5-1.5B-Instruct`), plus custom `.litertlm` model import, used strictly for on-demand Assistant actions, memory Q&A, and reply drafts while core notification parsing and Daily Brief generation stay fast and deterministic in Kotlin.
- **Two Home-Screen Widgets (`Jetpack Glance`):**
  - `Noted · List`: Scrollable upcoming tasks & important deadlines with 1-tap completion.
  - `Noted · Assistant Flow`: Live daily brief readout with `Ask / Voice` and `Start 25m` quick actions.

## Tech Stack

- **Language & UI:** Kotlin, Jetpack Compose (Material 3 + custom `NothingTheme`), Jetpack Glance, `core-splashscreen`
- **Storage & Background:** Room (SQLite), WorkManager, `AlarmManager`, `NotificationListenerService`, `TileService`
- **On-Device AI:** Google AI Edge LiteRT-LM (`com.google.ai.edge.litertlm:litertlm-android`), ML Kit GenAI Prompt (`com.google.mlkit:genai-prompt`)
- **SDK Targets:** `minSdk = 26`, `targetSdk = 36`, `compileSdk = 37`

## Project Structure

```text
app/src/main/java/com/briefradar/app/
├── ai/         # Model registry, LiteRT-LM inference queue, grounder, reply drafts
├── assistant/  # Command bar engine, memory RAG search, OS action executor, QS tile
├── capture/    # NotificationListenerService, deduplication, WhatsApp export parser, reply cache
├── data/       # Room database, entities, DAOs, preferences, JSON backup
├── flow/       # Deterministic task extractor, summary generator, backward scheduler, daily brief
├── nlp/        # Hinglish/English chrono parser, stage filters, rule scorer
├── reminder/   # Local important-event AlarmManager scheduler, boot/action receivers
├── ui/         # Home, Calendar, Inbox, Profile, Onboarding, sheets & NothingTheme components
├── widget/     # Jetpack Glance List & Assistant Flow widgets
└── worker/     # Model download & background processing workers
```

## Building & Running Locally

### Prerequisites
- Android Studio (with JDK 17+)
- Android SDK (`minSdk 26` / `targetSdk 36`)

### Debug Build & Unit Tests (Windows PowerShell)
```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
```
Outputs `app/build/outputs/apk/debug/Noted-v1.0.0-debug.apk`.

### Optional Signed Release Build
Create `keystore.properties` in the project root (`briefradar/keystore.properties`, git-ignored):
```properties
storeFile=release-keystore.jks
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```
Then run:
```powershell
.\gradlew.bat assembleRelease --no-daemon
```
Outputs `app/build/outputs/apk/release/Noted-v1.0.0-release.apk` (when `keystore.properties` is present) or an unsigned release APK if omitted.
