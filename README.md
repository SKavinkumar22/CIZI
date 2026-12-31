# CIZI for Android

CIZI is a privacy-conscious Android personal assistant with a native dark-violet interface. This repository contains the neutral-identity Android application source and automated tests. It is a development snapshot; it is not a production-signed or reliability-certified release.

## Included functionality

| Area | In this source snapshot | Validation status / limitation |
|---|---|---|
| Conversation | Local Only is the default; explicit consent gates Gemini requests. Deterministic planner, alarm, weather and memory intents avoid unnecessary AI calls. | Unit-tested. No live Gemini request is claimed by this publication check. Unpaid Gemini terms and possible project charges require review before online use. |
| Personal memory | Local create, search, category filtering, edit/delete and persistence; sensitive-data checks and encrypted memory values. | Unit tests included. Subject/category metadata remains readable in the local database. Heuristic sensitive-data and intent detection cannot catch every case. |
| Planner | Persistent activities, recurring schedules, completion, reminders, summaries and local suggestions. | Unit-tested; Android scheduling still depends on OS policy. |
| Alarms and proactive assistance | Native scheduling, notifications, preparation reminders, briefing schedules and reboot-recovery code. | Automated tests included. **Locked-screen alarm delivery after reboot remains incomplete**; see Known limitations. |
| English and Tamil voice | Native Android TTS preferences and system speech recognition integration. | Voice inventory and recognition behavior depend on installed Android services. Recognition may use an external provider; offline behavior and language accuracy are not guaranteed. Software callbacks do not prove audibility. |
| Weather and location | Consent-gated, user-triggered Open-Meteo geocoding/forecast client, cached forecasts, one-shot location selection and reverse-geocoding boundary. | Code and mock tests included. No current forecast accuracy or device GPS result is certified by this publication. Weather requests are off until the user opts in. |
| Travel | User-triggered Geoapify search, reverse geocoding and driving, motorcycle and walking route requests; credential storage uses Android Keystore. | Provider tests included. No live route is certified here. Live traffic incidents are not included; transit is explicitly approximated. An API key and in-app consent are required. |
| Gmail | Gmail read-only OAuth boundary, bounded message metadata/snippet retrieval, classification, summaries, action extraction, and local 07:00/14:00/21:00 briefing scheduling. | **Live account authorization and real inbox retrieval are incomplete.** Mock data is not a real inbox. Google Cloud OAuth setup and owner consent are required. |
| Encrypted backup | User-selected export/restore of supported personal data using a passphrase, AES-GCM and PBKDF2-HMAC-SHA256; credentials and provider consent are excluded. | Synthetic codec/document round-trip tests included. User must safeguard the passphrase; it cannot be recovered. |
| UI | Native XML Views and the Dark Classic Aura visual system, with English/Tamil resources. | Source and UI smoke checks included; device-specific accessibility and performance still require physical acceptance. |

## Architecture

```mermaid
flowchart TD
    UI[Native Views] --> Conversation[Conversation and screen state]
    Conversation --> Local[Local intent and confirmation policy]
    Local --> Planner[Planner repository]
    Local --> Alarm[Alarm repository and AlarmManager]
    Local --> Memory[Memory repository]
    Memory --> DB[(App-private SQLite)]
    Memory --> KS[Android Keystore]
    UI --> Weather[Consent-gated Open-Meteo client]
    UI --> Location[One-shot Android location]
    UI --> Travel[Consent-gated Geoapify client]
    UI --> Gmail[Read-only Gmail boundary]
    Gmail --> Briefing[Local briefing scheduler]
    Conversation -. explicit online consent .-> Gemini[Gemini client]
    Backup[User-selected encrypted backup] --> DB
```

Deterministic local operations are handled before any optional Gemini request. The Gmail boundary requests only the `gmail.readonly` scope. No service credential or OAuth token belongs in source control. Local app data is private to Android application storage; user-controlled backup archives are encrypted separately with a passphrase.

## Build and test

Requirements: Windows or a compatible host, JDK 17, Android SDK platform/build-tools 36, and accepted Android SDK licenses. The app has minimum SDK 29. Build outputs are directed to the OS temporary directory to reduce OneDrive file-lock issues.

```powershell
.\gradlew.bat -I gradle\phase9-output.init.gradle :app:testPersonalDebugUnitTest :app:testDevDebugUnitTest --rerun-tasks --offline --console=plain
.\gradlew.bat -I gradle\phase9-output.init.gradle :app:lintPersonalDebug :app:lintDevDebug :app:assemblePersonalDebug :app:assembleDevDebug :app:assembleDevDebugAndroidTest --offline --console=plain
```

The `personal` flavor uses `com.cizi.assistant`; the isolated `dev` flavor uses `com.cizi.assistant.dev`. Android instrumentation is disabled for the personal flavor because Android's test runner may uninstall its target. The custom device runner also refuses to run unless its target is exactly the `.dev` package. Use only synthetic data with the dev flavor.

### Local provider setup

- **Gemini:** configure a key locally in the app, review applicable Google AI service terms and project billing status, then explicitly opt in for online conversation. This repository contains no key. Do not send personal, confidential or sensitive content unless the applicable service terms permit it.
- **Weather:** read current [Open-Meteo API terms](https://open-meteo.com/en/terms) and provide the required CC BY 4.0 attribution. The free API is non-commercial and has request limits/no uptime guarantee. A city search or refresh sends that city or selected coordinates only after in-app consent and user action. No background refresh is started.
- **Travel:** enter a Geoapify key directly in the app and opt in before searching or calculating a route. The provider receives the entered search text or selected route coordinates. Free-tier limits and terms can change. The key is protected with Android Keystore on device; never commit it.
- **Gmail:** configure a Google Cloud project, enable Gmail API, create an Android OAuth client matching the package and signing certificate, configure consent/test users and satisfy Google restricted-scope/user-data requirements. Then complete consent on device. The checked-in code does not include client credentials, and no live OAuth/inbox validation is claimed.

## Privacy and security

- Local Only is the new-conversation default. Explicit informed consent is required for online Gemini use; switching modes does not send older local turns.
- GPS is not continuously tracked. Location is requested only from an explicit user action, subject to Android permission. External weather/travel services also require their own consent and foreground action.
- Gmail is read-only by design. The source contains integration boundaries, not an authorized account or real email cache.
- Encrypted backup uses a user passphrase (minimum 12 characters); the passphrase is never sent to a provider. Provider credentials and OAuth authorization are intentionally excluded from backup.
- Memory values are encrypted at rest with Android Keystore; subject and category metadata remain readable. Local detection is heuristic, not a guarantee against storing every sensitive secret.
- The app does not bundle a speech model. Android speech recognition may transmit audio/transcripts according to the selected recognition service; Local Only chat mode does not by itself prove recognizer traffic is offline.
- No billing is enabled by this repository. Providers may impose changing limits, eligibility rules or costs; check each account and current terms.

## Known limitations

1. **Alarm reliability:** a user-confirmed locked-screen synthetic alarm was not heard after a device reboot. A source correction and software rearm tests do not establish real delivery. Do not use CIZI as the sole channel for critical alarms until boot/locked-screen delivery passes physical acceptance.
2. **Gmail:** OAuth authorization and real inbox retrieval remain unverified/incomplete. Google Cloud configuration, restricted-scope policy compliance and user consent are outstanding.
3. **Traffic:** Geoapify route estimates do not provide verified live traffic incident coverage. Transit is an approximation. No TomTom or other live traffic provider is integrated.
4. **Weather/location:** network responses, current forecasts, GPS permission behavior and location accuracy have not been verified in this publication run. Cached data may be stale.
5. **Background work:** Android Doze and OEM battery policies can defer alarms/briefings. ColorOS may require user-managed battery and notification settings.
6. **Speech:** offline recognition, English/Tamil accuracy, pronunciation quality and physical audibility vary by device services and need user/device acceptance.
7. **Performance:** OPPO A33 sustained battery/thermal behavior and final navigation-jank targets are not certified here.
8. **Release:** this source has no production signing key. Release signing must be created and secured by the owner; do not commit it.

## Verification in this publication snapshot

Fresh offline validation was run on this sanitized source tree:

- JVM tests: `testPersonalDebugUnitTest` **144/144 passed** and `testDevDebugUnitTest` **144/144 passed**; zero failures, errors or skips. Both tasks were run with `--rerun-tasks`.
- Lint: completed for both debug flavors, **89 warnings and 0 errors per flavor**. Warnings are retained for follow-up rather than represented as a clean lint report.
- Application and dev instrumentation APK assembly: successful. No instrumentation APK is generated for the personal flavor.
- Personal debug APK: 8,626,458 bytes; SHA-256 `E9DE718F53C4AAF8F1FB784E5CE2ABAB018AA9D3DE51CDAA04FCCE3850F72FE9`.
- Isolated dev debug APK: 8,626,486 bytes; SHA-256 `C51B7AEC66A400DB5A0B44BC0D4E9375E9B036FA5404AF1E75112EC5B44D56D1`.
- Dev instrumentation APK: 163,020 bytes; SHA-256 `29DB12B99D997AD073D686068CDFBC2DE7247141848041B15CB0D285AC66E0D3`.
- All three APKs passed `zipalign -c 4` and `apksigner verify`. They are debug-signed, not production-signed. APKs are build artifacts and are not committed.

Automated validation does not establish live Gmail authorization, current weather accuracy, GPS behavior, live route accuracy, physical speech quality, locked-screen alarm delivery or reboot recovery.
## License

No project license has been selected. Do not assume permission to redistribute outside the repository's owner-approved use. Review dependency licenses and select a project license before broader distribution.
