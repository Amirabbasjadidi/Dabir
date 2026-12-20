# Progress

Read this first when resuming. The brief is `PROMPT.md`. On 2026-12-18 the owner changed the scope to an
**Android-only standalone app** (decisions 42–50). Milestones 1–9 were built for the old server design; their
Android parts are kept.

| # | Milestone | State |
|---|---|---|
| 1 | Scaffold, CI, design system | done (PR #1) |
| 2–4 | Server, agent, admin panel | done (PR #2–#4), **removed by the scope change**; the agent is ported to Android in 10 |
| 5 | Android: offline tasks and reminders | done (PR #5) |
| 6 | Android: pairing, sync, chat, voice, TTS | done (PR #6, #7); pairing and sync removed in 10 |
| 7 | Web PWA for users | done (PR #8), **removed by the scope change** |
| 8 | Follow-ups, briefs, reports, recurring, persistent reminders | done (PR #9); Android parts kept |
| 9 | Notebook photo, widget, think-with-me | Android parts carried into 10 (PR #10 closed, superseded) |
| 10 | Standalone Android: direct AI client, Keystore key, on-device agent; remove server/web/pairing/sync | done (PR #11) |
| 11 | Real-API check, release workflow and signing, READMEs, notices, screenshots, v1.0.0 | done (PR #12); v1.0.0 released by the workflow, signed APK installed on the emulator over the locally signed build |
| 12 | Fixes from first use: keyboard covering fields, background voice download, voice save-as-file, new logo; v1.0.1 | done (PR #14), v1.0.1 released |
| 13 | Notebook logo with a themed-icon layer | done (PR #15), shipped in v1.2.0 |
| 14 | English and Gregorian by default on non-Persian phones, week-start setting; v1.2.0 | done (PR #16), v1.2.0 released |
| 15 | Persian default again, category management, English voice, new-version notice, README/screenshots; v1.3.0 | done (PR #18), v1.3.0 released |
| 16 | Voice chat screen (hands-free, asks then acts), AI reply voices (ElevenLabs, OpenAI), custom ElevenLabs voices; v1.4.0 | done (PR #20), v1.4.0 released; the owner tried it on the phone (samples work; Mitra gets 503 from AvalAI) |
| 17 | Photo chat (typed or by voice, asks then acts), Persian names for Marin/Cedar; v1.5.0 | done (PR #22), v1.5.0 released; photo chat not yet tried with a real key and photo |
| 18 | Alarm reminders (ringtone, snooze, several per task), multi-select bulk changes, on-time statistics, backup/restore, update-check fix, Mitra removed; v1.6.0 | done (PR #24), v1.6.0 released; checked on the emulator (alarm rang on the lock screen and again in DND after snooze, bulk done, stats, backup and restore), not yet on a real phone |
| 22 | v1.9.0: sentence-by-sentence voice replies (two sentences made ahead, stopped requests cancelled, offline fallback per sentence), per-sentence cache with a switch and per-engine exceptions, prices only for paid engines, original voice names with descriptions | PRs #39–#43 merged; release v1.9.0 published and verified (APK, sha256, signing cert, versionCode 10900); settings screens checked on the emulator; sentence playback with paid engines not tried (no keys); streaming the first sentence not done |
| 21 | v1.8.1: speech-to-text models AvalAI accepts (default gpt-4o-mini-transcribe), migration of retired ones, clear unsupported-model message, STT test button | PR merged; release v1.8.1 tagged |
| 20 | v1.8.0: tiny-ava offline engine (replaces the Pocket-TTS plan), diacritics for tiny-ava, pertts Persian Piper voice, README and release notes | PRs #34–#37 merged; release v1.8.0 tagged |
| 19 | v1.7.0: no emoji, STT model dropdown, debug mode, TTS engines (Gemini, OpenAI audio, ElevenLabs, Edge, Avasho, Ariana, Talkbot, custom HTTP, Piper) with fallback, audio cache, usage and cost, full-screen chat, About; Pocket-TTS Farsi not done (see PR #29) | done (PRs #26 to #32), v1.7.0 released; Edge checked live on the emulator, the other engines only against mocks (no real keys) |

## Local environment notes

- Windows dev box: JDK 23, Android SDK in `%LOCALAPPDATA%\Android\Sdk`.
- Android builds offline from the local Gradle cache: `cd android && ./gradlew --offline assembleDebug`.

## Running locally

- Unit tests and build: `cd android && ./gradlew testDebugUnitTest assembleDebug`.
- Emulator: AVD `Dabir_API36`. Instrumented tests (use an in-process mock AI server, no Python):
  `cd android && ./gradlew connectedDebugAndroidTest`.
- Evals against the real API: set `AVALAI_API_KEY`, then `./gradlew testDebugUnitTest --tests '*EvalTest*'`.

## Milestone 10 notes

- Voice zip for the release asset is built locally at
  `%TEMP%\claude\...\scratchpad\dabir-voice-fa-ganji_adabi.zip` (rebuild from `_reference/voices/` if gone:
  zip the contents of `vits-piper-fa_IR-ganji_adabi-medium/`, check the SHA-256 in `Piper.kt`).
- `adb devices` can hang when an old adb server is stuck: kill `adb.exe` and start it again.

## Milestone 11 notes

- Release: `docs/RELEASING.md`. Keystore and its passwords are in `_reference/keystore/` (git-ignored); the four
  signing secrets are set on the repository.
- README screenshots (`docs/screenshots/`) were taken on the emulator from the release build with fictional
  sample tasks written straight into the app's database (root `adb` + `sqlite3`), and a dummy key so the
  command bar shows its normal state. App data was cleared afterwards.
