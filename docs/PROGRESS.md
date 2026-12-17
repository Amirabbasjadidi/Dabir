# Progress

Read this first when resuming. Milestones from the build brief, one PR each.

| # | Milestone | State |
|---|---|---|
| 1 | Scaffold, CI, design system | done (PR #1) |
| 2 | Server: data model, auth, users, pairing | done (PR #2) |
| 3 | Server: provider layer, agent, voice, evaluation set | done (PR #3); evals only run against the mock so far (no key during the build) |
| 4 | Admin panel | done (PR #4) |
| 5 | Android: offline tasks and reminders | done (PR #5) |
| 6 | Android: pairing, sync, chat, voice, TTS | in progress (branch `m6-android-pairing-sync`; Piper voice still to do) |
| 7 | Web PWA for users | not started |
| 8 | Follow-ups, briefs, reports, recurring, persistent reminders | not started |
| 9 | Notebook photo, widget, think-with-me | not started |
| 10 | Both installers, backup, docs | not started |
| 11 | Full end-to-end pass, fixes, release v1.0.0 | not started |

## Local environment notes

- Windows dev box: Python 3.12 (`server/.venv`), Node 24, JDK 23, Android SDK in `%LOCALAPPDATA%\Android\Sdk`,
  no Docker (Docker-based checks run in CI only).
- Android builds offline from the local Gradle cache: `cd android && ./gradlew --offline assembleDebug`.

## Running locally

- Dev server with mock AI and the built web app: `cd web && npm run build`, then
  `server/.venv/Scripts/python -m dabir.dev --data server/data-dev --web web/dist` → http://127.0.0.1:8000
  (admin / AdminPass1234, sara / SaraPass1234).
- Web e2e: `cd web && npx playwright test` (starts its own dev server on port 8123).
- Emulator: AVD `Dabir_API36` (created for this project). `adb` screenshots via `adb exec-out screencap -p`.
  Instrumented tests: `cd android && ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.dabirServer=http://10.0.2.2:8123`
  with `python -m dabir.dev --reset --data web/e2e-data --port 8123 --mock-port 9123` running (ServerTest needs it).
