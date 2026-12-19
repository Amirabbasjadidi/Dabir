# Testing

| Part | Command | Notes |
|---|---|---|
| Android unit | `cd android && ./gradlew testDebugUnitTest` | Jalali math, URL rules, briefs, provider (fallback, timeout, bad key), agent tool loop, evaluation set (mock) |
| Android instrumented | `cd android && ./gradlew connectedDebugAndroidTest` | Needs an emulator or phone; CI job `e2e-android` |
| Agent evaluation, real API | `cd android && AVALAI_API_KEY=… ./gradlew :app:testDebugUnitTest --tests '*EvalTest*'` | See docs/AGENT.md |

CI runs the first two on every pull request (`.github/workflows/ci.yml`), and the third when the `AVALAI_API_KEY`
repository secret exists. No test needs network access or a real key: the AI is a MockWebServer mock
(`android/app/src/sharedTest/.../testing/MockAi.kt`).

### On the emulator

- `ReminderTest`: a reminder set offline fires through AlarmManager, "Done" completes it, persistent reminders
  repeat, the evening review notifies and moves what is left to tomorrow.
- `StandaloneTest`: the API key is stored encrypted with Android Keystore (no plain text on disk) and can be
  removed; a typed command lands in Room with a reminder and Undo; voice (transcribe → plan → confirm) changes
  nothing before confirming; a camera-size photo is shrunk to 1600 px and read; think-with-me keeps its
  conversation; the Room migration from version 1 keeps tasks; tasks work without a key.

## Manual checklist (real phone)

AI (needs a real key):
- [ ] Settings → AI settings: save the key, "Test connection" answers, "List models" lists them; removing the key disables the command bar.
- [ ] A Persian voice command with a correction («ساعت چهار، نه پنج») proposes the right task; Apply, then Undo.
- [ ] Set a vision model, "Test photo reading" answers; photograph a handwritten Persian notebook page, tap "Add the tasks on
  this page": Dabir lists them and asks; answer "yes" (typed, then by voice from the chat's mic); the tasks appear with Undo.
- [ ] Think with me: a longer chat answers in the chosen language and changes nothing unless asked.
- [ ] Turn on airplane mode: tasks, reminders, briefs and the widget still work; AI actions say the network is unreachable.

Phone:
- [ ] Read replies aloud → Download the Persian voice (or From file); a spoken reply uses it.
- [ ] The morning brief and evening review appear at their times; "Move to tomorrow" works and can be undone.
- [ ] Add the "Today" widget; ticking a task there removes it; + opens the add sheet; dark mode follows the phone.
- [ ] Reminders arrive with the screen off after a reboot (and after following the battery guide on Xiaomi/Samsung/Huawei).
- [ ] An alarm reminder rings with the chosen ringtone on the lock screen and with Do Not Disturb on; snooze rings again; Done stops it. An extra "1 hour before" alarm rings an hour early.
- [ ] Long-press two tasks, mark them done, Undo; move them to tomorrow.
- [ ] Settings → Backup: save a file, install on a second phone (or clear data), restore it; tasks, categories and settings come back, the AI key must be entered again.
- [ ] Settings → "Check for new version" reports the latest release.
