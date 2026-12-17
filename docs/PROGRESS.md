# Progress

Read this first when resuming. Milestones from the build brief, one PR each.

| # | Milestone | State |
|---|---|---|
| 1 | Scaffold, CI, design system | done (PR #1) |
| 2 | Server: data model, auth, users, pairing | done (PR #2) |
| 3 | Server: provider layer, agent, voice, evaluation set | in progress (branch `m3-agent`); evals only run against the mock (no key during the build) |
| 4 | Admin panel | not started |
| 5 | Android: offline tasks and reminders | not started |
| 6 | Android: pairing, sync, chat, voice, TTS | not started |
| 7 | Web PWA for users | not started |
| 8 | Follow-ups, briefs, reports, recurring, persistent reminders | not started |
| 9 | Notebook photo, widget, think-with-me | not started |
| 10 | Both installers, backup, docs | not started |
| 11 | Full end-to-end pass, fixes, release v1.0.0 | not started |

## Local environment notes

- Windows dev box: Python 3.12 (`server/.venv`), Node 24, JDK 23, Android SDK in `%LOCALAPPDATA%\Android\Sdk`,
  no Docker (Docker-based checks run in CI only).
- Android builds offline from the local Gradle cache: `cd android && ./gradlew --offline assembleDebug`.
