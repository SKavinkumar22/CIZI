# CIZI for Android

**A privacy-conscious personal companion for Android.** CIZI combines a local planner, reminders, alarms, personal memory, and an optional AI conversation behind a dark violet visual identity.

> **Status: Phase 10 release candidate (debug build).** This is a development project, not a production release. Some integrations are mock-only or device-dependent; see the verification and limitations below.

## Why CIZI

Personal assistants often send more context than a request needs, while reminders and personal planning should remain useful without an AI service. CIZI keeps deterministic planning, alarms, memory, and suggestions on-device. Online conversation is a separate, explicit choice; Gmail in this build is sample data only.

## Capabilities and status

| Area | Current implementation | Verification status |
| --- | --- | --- |
| Conversation | Local planner and alarm commands, clarification, explicit destructive confirmation, optional Gemini path | Local command flows exercised with synthetic device data; no live Gemini request in final validation |
| Planner | Persistent activities, date/time, recurring patterns, completion, preparation reminders | JVM suite and device instrumentation passed |
| Alarms | Native Android scheduling, enable/cancel, repeat settings, notification delivery | Synthetic create/cancel and duplicate checks passed; reboot delivery not physically verified |
| Personal memory | Local SQLite records; memory values encrypted with Android Keystore AES-GCM | JVM and isolated device persistence checks passed |
| Proactive assistance | Local schedule summaries, preparation reminders, deterministic suggestions | Automated and synthetic device checks passed |
| Gmail | Mock inbox, local classification, summary/actions and opt-in briefing schedule UI | Mock-only; no OAuth authorization or live email access |
| Voice | Android TTS preferences and English/Tamil selection; native speech-recognition integration | Voice output was physically evaluated in the earlier acceptance stage; this final automated run does not establish audible quality. Recognition may depend on the installed service and is not certified offline. |
| Travel | User-initiated external navigation link | No live route, traffic, weather or GPS refresh |

## Architecture

```mermaid
flowchart TD
    UI[Native Android Views] --> State[Conversation and screen state]
    State --> Commands[Deterministic command parser]
    Commands --> Planner[Planner repository]
    Commands --> Alarms[Alarm repository and AlarmManager]
    UI --> Memory[Memory repository]
    Memory --> SQLite[(Private SQLite database)]
    Memory --> Keystore[Android Keystore AES-GCM]
    Planner --> SQLite
    Alarms --> SQLite
    Planner --> Local[Local insights and reminders]
    GmailUI[Gmail mock interface] --> Mail[Mockable read-only mail boundary]
    Mail --> Briefings[Opt-in local briefing scheduler]
    State -. explicit online consent .-> Gemini[Gemini client]
```

## Technology

- Kotlin, native Android XML Views, Android SDK 36; minimum Android API 29.
- Java 17 toolchain and Gradle Wrapper.
- AndroidX Activity, SQLite, Android Keystore, AlarmManager, notifications and platform speech services.
- JVM tests use JUnit 4. Android device checks use the project's custom instrumentation runner.
- No large bundled AI or speech model. The debug APK is about 6.45 MB.

## Privacy and security

- Local Only is the default for new conversations. Online Gemini use requires an explicit mode choice and consent. Changing modes does not send earlier local messages.
- Planner, alarm and memory operations are local. Memory values are encrypted; subject/category metadata remains readable to the app database reader and is not encrypted in this version.
- App-private data is excluded from Android cloud/device backup rules. Compatible APK updates use Android app storage and preserve data.
- The app does not continuously record audio. Speech recognition behavior depends on Android's installed recognizer; network use has not been proven absent for all recognizer providers. Avoid sensitive dictation unless the selected service's behavior is understood.
- Gmail content is not retrieved in this build. The sample inbox is labelled mock data. No Gmail content is sent to Gemini or TTS.
- No live Gemini or Gmail requests were made for final validation. Gemini service terms and privacy practices still apply when online mode is deliberately used; technical integration does not establish suitability for sensitive information.
- API keys, OAuth tokens, local databases, signing keys, models, SDK state and APK outputs are excluded by Git ignore rules. Never add credentials to source or documentation.

## Build and install

The checked build is a **debug-signed APK**, not a production-signed package. This repository's local toolchain uses an existing init script to place generated files in the system temporary directory and avoid OneDrive build-output locks.

```powershell
.\gradlew.bat -I gradle\phase9-output.init.gradle testDebugUnitTest assembleDebug assembleDebugAndroidTest --rerun-tasks --offline --console=plain
adb install -r .\dist\CIZI-V1.0-RC1-debug.apk
```

`adb install -r` updates the compatible application without clearing its app data. For development, use the installed JDK 17 and Android SDK; the Android SDK licenses must be accepted by the developer through the official SDK tools. Do not commit `local.properties` or SDK paths.

## Verification recorded for this RC

- Fresh Gradle run: **97 JVM tests passed; 0 failures, 0 errors, 0 skipped**. `compileDebugKotlin`, `assembleDebug`, `assembleDebugAndroidTest`, and `lintDebug` succeeded. Lint reported **40 warnings and 0 errors**.
- OPPO A33 (Android 10/API 29): app and test APK installed with `adb install -r`. The custom device runner passed checks for primary navigation, mock Gmail schedule toggles, an isolated scheduled mock notification and duplicate suppression, Local Only, task create/list/complete, destructive confirmation/cancellation, alarm persistence/cancellation, Conversation memory create/read/delete, preparation reminder scheduling, and state refresh. Synthetic records were cleaned and test settings restored.
- The runner directly tested scheduler restoration routines. **No device reboot was performed**, so boot-time delivery remains unverified.
- Latest app APK: `dist/CIZI-V1.0-RC1-debug.apk` (**6,453,064 bytes**, SHA-256 `5470B35EE1D741BD2E3E62F40F03AD2A90A867A3B894C9DAFFB3AC7FE514C3A1`). Alignment and Android APK Signature Scheme v2 verification passed. A debug signature is not a production signature.
- Previously measured process-cold starts were 1,017–1,190 ms (median 1,054 ms); foreground PSS was 60,551 KiB. A controlled 60-tab navigation sample measured 146 janky frames of 1,792 (8.15%), above the 5% target. These are device samples, not guarantees. No 15-minute sustained battery/thermal run was completed.
- Automated notification completion does not prove that audio was physically audible. No human voice-quality, microphone accuracy, or real Gmail acceptance is claimed by this RC test run.

### Device instrumentation command

With an authorized Android device connected and USB debugging enabled:

```powershell
adb install -r .\dist\CIZI-V1.0-RC1-debug.apk
adb install -r "$env:TEMP\cizi-phase9-release-app\outputs\apk\androidTest\debug\app-debug-androidTest.apk"
adb shell am instrument -w -r com.cizi.assistant.test/com.cizi.assistant.memory.MemoryDeviceChecks
```

When Gradle's connected test task cannot resolve an uncached offline UTP host artifact, the final instrumentation APK can be installed and run directly with the command above. Do not spoof protected Android broadcasts; invoke the app's restoration routine in isolated tests.

## Known limitations and release work

- Live Gmail requires enabling the Gmail API, configuring OAuth consent and an Android OAuth client for the package/signing certificate, then adding a user-authorized `gmail.readonly` flow and protected token lifecycle. Windows desktop OAuth files/tokens are not reused.
- Briefings use Android inexact scheduling and may be deferred by Doze, permission state or ColorOS background restrictions. Exact alarms and notifications are subject to OS policy. Physical reboot recovery and long-duration delivery remain to be checked.
- Offline speech recognition is not verified across installed recognition services. English/Tamil transcription accuracy and microphone permission/cancellation acceptance remain device/user-dependent. TTS callbacks describe software state, not physical audibility.
- Navigation's 8.15% jank sample exceeds target. Memory list performance, offscreen animation suspension, prolonged battery/thermal behavior and ColorOS background execution need further measurement.
- The Gemini SDK/service terms and network privacy controls require review before sensitive use. No automated heuristic can guarantee detection of every sensitive memory instruction.
- Release signing still needs an owner-created production keystore and secure CI/local secret handling. The current APK is debug-signed.
- No project license is assigned. Review the licenses of Android Gradle Plugin, Kotlin, AndroidX Activity and JUnit before redistributing.

## Repository publication

The intended GitHub visibility is **private**. The linked GitHub connector cannot create repositories and no authenticated Git remote is configured in this local checkout. Publication therefore remains blocked until an empty private `CIZI` repository is created under the intended account and a secure Git authentication method is configured. Do not paste tokens into chat. No source, APK, screenshots, or history has been pushed.

The README intentionally omits screenshots from the personal device: its available capture included a personal home-screen wallpaper and status area. Add new screenshots only from synthetic app data and after checking the complete image for personal information.

## Project license

No license has been selected. All rights remain with the respective authors unless a license is added by the project owner.