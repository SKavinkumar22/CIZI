# Architecture and integration boundaries

## Runtime layers

- **Presentation:** native Android XML Views and screen-specific controllers. `CiziModel` owns current screen state and dispatches results back to the UI.
- **Local domain:** planner, deterministic command parsing, destructive-confirmation state, recurring schedule calculation, memory intent detection, recommendation policies and notification/briefing deduplication.
- **Persistence:** app-private SQLite repositories for planner and memory. Android Keystore protects encrypted memory values and the Geoapify key. Android preferences hold non-secret user settings.
- **Platform services:** AlarmManager, boot receivers, notification channels, system TTS, Android recognition service and user-selected document access for backup.
- **External boundaries:** consent-gated Gemini conversation, user-triggered Open-Meteo weather, user-triggered Geoapify search/routing and Gmail read-only OAuth/API client. Provider calls have injectable interfaces for deterministic tests.

## Data flow and consent

A message first goes through local memory and planner/alarm/weather intent handling. Supported local commands do not require Gemini. Ambiguous/destructive commands retain pending state and require explicit confirmation. Local Only conversation is the default. Online chat is a separate opt-in; saved memories, planner rows, alarms and location are not automatically attached to the chat request.

Weather and travel are independent provider permissions: weather city/coordinates go to Open-Meteo only after consent and a user-triggered search/refresh; a destination query or route coordinates go to Geoapify only after travel consent and an explicit action. Location access is one-shot and initiated by a user control; the design has no continuous GPS worker.

Gmail requests only `gmail.readonly`. Authorization tokens are short-lived runtime values and are not included in backup or Git. The mock/fixture test data is not a connected inbox. Scheduled briefings cannot be represented as live Gmail summaries until OAuth and retrieval are authorized and verified.

## Backup format

The user-selected backup codec uses a random 16-byte salt, 12-byte GCM nonce, AES-256-GCM with a 128-bit tag, and PBKDF2-HMAC-SHA256 (210,000 rounds) to derive a key from a passphrase. The encrypted archive is portable and does not depend on a device Keystore alias. Restoring is an explicit replace operation after validation; API credentials, OAuth data, provider consent and tokens are excluded.

## Notification and alarm reliability

Persisted schedules feed AlarmManager and app receivers. Boot recovery uses a device-protected store for eligible alert metadata, then re-arms from persisted schedule state. Android exact-alarm access, notification permission, Doze, force-stop and OEM battery policy can affect delivery. Physical testing has recorded one missed locked-screen post-reboot synthetic alarm. The recovery implementation is not a delivery guarantee; additional device acceptance is mandatory.

## Test boundaries

JVM tests inject fake provider transports and use synthetic values. Dev-only Android checks target `com.cizi.assistant.dev`; instrumentation generation is disabled for the main `com.cizi.assistant` flavor to protect its app data from test-runner cleanup. Builds, unit tests and mocked provider tests cannot establish live authorization, actual provider accuracy, physical audibility, or OEM reboot behavior.