# The agent

Everything runs on the phone (`android/app/src/main/java/.../agent/`, `.../ai/`). The phone calls an
OpenAI-compatible API directly with the key the user entered in Settings → AI settings.

## Flow

| Input | Mode | Applied? |
|---|---|---|
| Typed command | `apply` | Yes, at once. The snackbar offers Undo (one undo for everything the command changed). |
| Voice chat | transcribe → `talk` | After the user says yes: the agent asks first, then applies; each change shows with Undo. |
| Photo chat | the photo goes with every turn → `chat` (typed) or `talk` (voice) | Same as voice chat: asks, then applies on "yes", with Undo. The photo is sent to the vision model each turn and never stored. |
| Think with me | `think` | Uses the think model; changes only when explicitly asked (with Undo). |

In plan mode the tools validate their arguments but change nothing; the confirmed plan is run again for real.
Conversations are stored in Room: the command bar continues the same conversation for 30 minutes of quiet (so an
answer to a clarifying question works), think-with-me keeps its conversation until the user starts a new one.
History sent to the model is capped at 40 messages.

## Tool loop

The model gets the tools (`add_task`, `find_tasks`, `complete_task`, `reschedule_task`, `update_task`,
`delete_task`, `add_followup`, `add_idea`, `add_category`, `weekly_report`). `add_task` and `update_task` also
take `alarm` (ring like an alarm clock instead of a notification) and `extra_reminders`
(`[{minutes_before, alarm}]`, for "an hour before and a quarter before"). Every tool result (or error) is fed
back to the model until it answers in text (at most 8 rounds). If it ends without words, it is asked once more for
a short spoken reply, and failing that a reply is built from the actions. Identical mutating calls within one turn
are applied once.

## Dates

Calendar math is done in code (`agent/Prompt.kt`, `core/Jalali.kt`). The system prompt contains the current local
time, a table of the next 14 days (weekday, Gregorian, Jalali) and the next three Jalali month starts. Tools take
Gregorian `YYYY-MM-DD` and `HH:MM`, or `in_minutes` for relative times («یه ربع دیگه» = 15). A time without a date
that has already passed today means tomorrow. A date far from now (for example a Jalali date passed as Gregorian,
`1405-09-27`) is rejected back to the model.

## Provider and fallback

`ai/Provider.kt` speaks `/chat/completions`, `/audio/transcriptions` and `/models`. The main model gets
"Switch to the fallback model after" seconds (8); on an error or timeout the fallback model is asked once with the
full timeout. Tool calls are only executed from the answer that was actually returned, so an abandoned main-model
answer can never apply anything. A 401/403 (bad key) does not fall back. Plain `http` is refused unless the host is
on the local network (`ai/UrlRules.kt`). Every call is logged locally (model, tokens, duration, error; kept 90 days)
and AI settings shows the last 30 days per model.

Speech to text sends `language` (the user's language) and the user's vocabulary as `prompt`. The photo-reading
model only reads lines; the agent plans from the text.

## The key

`ai/SecretStore.kt`: an AES-256-GCM key generated in Android Keystore (never leaves it) encrypts the API key; only
the ciphertext and IV are stored, in app-private preferences, and app backup is off. The key is never logged, never
in the APK and never in git.

## Evaluation set

`android/app/src/test/resources/evals/cases.json` (fictional names only) covers self-correction, two commands in
one sentence, delete, reschedule, weekly recurrence, follow-up, idea, vague date, vague task, missing item,
relative time, priority question, drafting a message, speech-recognition errors, "what's left?", "I did X" and
English. `EvalTest` runs it:

```
cd android
AVALAI_API_KEY=... ./gradlew :app:testDebugUnitTest --tests '*EvalTest*'   # optional: DABIR_EVAL_BASE_URL, DABIR_EVAL_MODEL
```

The table is written to `android/app/build/reports/evals.md`. With a key, any failed case fails the test. Without
one it runs against the rule-based mock, which only proves the runner and the checks work. CI passes the
`AVALAI_API_KEY` repository secret when it exists and uploads the report.

## Mock AI

`android/app/src/sharedTest/.../testing/MockAi.kt` is a MockWebServer dispatcher used by JVM and emulator tests:
scripted answers first, otherwise simple Persian/English rules; model names with `slow` or `broken` and the key
`bad-key` simulate failures; test audio carries its transcript after `DABIR-TRANSCRIPT:`.
