# Dabir — build brief

This is the project's first prompt, kept so a new session can see what is being built. It was revised on
2026-12-18 when the owner changed the scope to an **Android-only standalone app** (no server, web app, admin
panel, pairing or installers). The original server/web brief is in git history (commit `4c14635` and earlier).

# Build "Dabir" (دبیر, Persian for scribe/secretary) end to end, unattended

You are building a complete product from an empty folder. The owner is asleep and will not answer.
Do not ask questions. Make sensible decisions, record them in `docs/DECISIONS.md`, and keep going.


Repository: https://github.com/Amirabbasjadidi/Dabir (use `gh`).
Product: a Persian AI secretary as one standalone Android app. The owner is in Iran.

Language rules:
- The app, its notifications and the agent's replies are bilingual Persian and English, switchable in the app.
  **Persian (RTL) is the default.** Persian UI uses the Jalali calendar and Persian digits; English UI uses LTR and
  Gregorian by default (calendar selectable).
- Light and dark mode, plus "follow system".
- GitHub is an international platform, so **English comes first there**: code, comments, commits, branches, PRs,
  issues, release notes, docs and design notes are all in English. Persian appears on GitHub only in the UI
  translations, the agent prompts and test sentences, and `README.fa.md`.

## 0. Working rules
- Keep `docs/PROGRESS.md` current after every step, so a new session can resume from it. On start, read it first.
- One feature branch and PR per milestone (section 9). Wait for CI to be green, then squash-merge yourself and delete the branch.
- Never commit secrets, API keys, keystores, real audio, or anything from `_reference/` (gitignore it in the first commit).
- Never weaken, skip or delete a failing test to get green. If something cannot be finished, leave it clearly marked as unfinished.
- Do not touch anything outside this folder, apart from installing needed developer tools. No force-push to main.
- Check current library and tool versions instead of relying on memory.
- UI/UX: ALL design work must use the ui-ux-pro-max skill
  (https://github.com/nextlevelbuilder/ui-ux-pro-max-skill). If missing, you have permission to install it in this
  project (`npx ui-ux-pro-max-cli init --ai claude`, needs Python 3). Write the design system to `design/` first
  and follow it everywhere. Vazirmatn for Persian, a matching Latin font, light and dark themes, accessible touch targets and contrast.

## 1. Architecture
- `android/`: Kotlin, Jetpack Compose, Room, fully on the device. Min SDK 26. No server, no web app, no admin panel,
  no pairing, no installers.
- The app calls the OpenAI-compatible API directly over HTTPS (plain HTTP only for private addresses and
  `.lan`/`.local` hosts, enforced in code, for self-hosted model servers).
- `docs/`, `design/`, `.github/workflows/`.

## 2. AI provider (all editable in the app's settings, no restart)
Any OpenAI-compatible API. Fields: base URL, API key, model names, timeout, "test connection" button, model list
from `/v1/models`, a local usage/cost log.
- The API key is entered by the user and stored encrypted with a key from the **Android Keystore**. It is never in
  the repository, the APK, logs, or Android backups.
Defaults:
- base URL `https://api.avalai.ir/v1`
- main model `gpt-6-luna`
- fallback `gpt-6.1-sol` (on error or after 8 s; never apply the same action twice)
- "think with me" model `gpt-6.1-sol`
- speech to text `gpt-4o-mini-transcribe` via `/audio/transcriptions`, `language=fa`
- vision model (for notebook photos): configurable; verify support before relying on a default
No real key is available during the build: develop against a mock provider. If `AVALAI_API_KEY` exists in the
environment, also run the evaluation set against it; never write the key anywhere.

## 3. Agent behavior
- Tools: add/list/complete/reschedule/delete task, reminders, recurrence, categories, follow-ups, ideas, reports.
- Real tool loop: feed tool results back to the model until it produces a reply. Multi-turn: answers to its
  clarifying questions continue the same conversation.
- Dates: timezone Asia/Tehran, Jalali calendar in the UI. Calendar math is done in code. Give the model the current
  date/time plus a table of the next 14 days (weekday, Gregorian, Jalali) and Jalali month starts.
- Speech-to-text output has errors (e.g. «رنگ بزنم» meaning «زنگ بزنم»). Pass a per-user editable vocabulary
  (names, brands such as «ماهگون») to transcription where supported and to the system prompt.
- Self-corrections: the last statement wins («ساعت چهار، نه پنج»).
- If the task or day is unclear, ask a short question; do not invent. «یه ربع دیگه» / «یه ربعی» = in 15 minutes.
- If a referenced item does not exist, say so and offer to add it, while still doing the rest of the command.
- Do not answer "what's left?" with only a tool call: always end with a spoken-friendly reply.
- Confirmation card before applying changes from voice or photo: shows the transcript (editable) and the actions.
  Text commands may apply directly. Every agent action has Undo.
- Tone selectable per user: formal, casual, short, friendly.

## 4. Features (all required)
- Add by voice, text or by hand. Tick off by hand.
- Today / tomorrow / overdue / someday views. "What's left?" and "I did X".
- Reminders with Done and Snooze actions on the notification; persistent reminders for important tasks.
- Recurring tasks. Categories (defaults: کارخونه، ماهگون، شخصی; editable).
- Follow-ups for promises made by others, which prompt the user on the due day.
- Morning brief and evening review (move unfinished items to tomorrow), times configurable.
- Idea inbox. Photo of a paper notebook page -> proposed tasks, confirmed before saving.
- Android home-screen widget. Weekly "what did I get done" report.
- "Think with me" chat that can see the user's tasks.
- Spoken replies when the user talks by voice (text input gets text). Show the transcript as soon as it arrives.
- NOT in scope: assigning work to colleagues.

## 5. Android specifics
- Everything works offline except the AI calls: tasks, reminders, briefs, widget, manual edits.
- Reminders: exact alarms, reboot and time-change rescheduling, notification permission, an in-app guide for
  battery restrictions (Xiaomi etc.).
- Do not depend on Google Play services or Firebase.
- Spoken Persian must work without relying on the phone's TTS: prefer on-device Piper Persian voice through
  sherpa-onnx. Check the voice model's license before shipping it; document the choice and a fallback.
- Push-to-talk recording.

## 6. CI, release, tests
- GitHub Actions on every PR: Android unit tests, lint/build, and an emulator run (add by text against a mock AI
  provider, reminder fires, voice/photo plans need confirmation). Report coverage.
- Release on tag `v*`: signed APK attached to a GitHub Release. Generate the keystore, store it in repo secrets
  with `gh secret set`, keep a backup in `_reference/keystore/` (never committed) and tell the owner to save it.
- Evaluation set (fictional names only) covering: self-correction, two commands in one sentence, delete,
  reschedule, weekly recurrence, follow-up, idea, vague date, vague task, missing item, relative time, priority
  question, drafting a message. `_reference/` may contain the owner's earlier test scripts and results; use them
  as input, never commit them.

Testing is part of every milestone: each PR adds tests for what it adds, including failure cases such as provider
timeout, bad key, no network and a model that calls the same tool twice. `docs/TESTING.md` explains how to run
everything and has a manual checklist for a real phone.

## 7. Milestones
1–9 were built for the original server design (PR #1–#9); their Android parts are kept.
10. Standalone Android: direct AI client, Keystore-protected key, AI settings, on-device agent (voice, photo,
    think-with-me, weekly report); remove the server, web app, pairing and sync.
11. Full pass on a device/emulator, fixes, release v1.0.0, READMEs, screenshots.
If time or usage runs short, a smaller thing that works beats a large broken one: each merged PR must leave main usable.

## 10. Repository presentation
- `LICENSE`: **GPL-3.0**, "Copyright (c) 2026 Amirabbasjadidi". **Voice quality has priority**: choose the best
  sounding Persian TTS, even if it needs GPL components such as espeak-ng. Every bundled dependency, font, model
  and voice must still be GPL-3.0 compatible (no non-commercial or unclear licenses inside the repo or APK; such a
  voice may only be an optional download by the user). List them in `THIRD_PARTY_NOTICES.md`. Compare candidate
  voices, record why one was chosen, and save sample WAV files in `_reference/voice-samples/` for the owner.
- Set the About section yourself (`gh repo edit`): a one-line English description and topics.
- `README.md` in English and `README.fa.md` in Persian, each linking to the other. Follow the style of
  https://github.com/Amirabbasjadidi/Simple-Cloud-Android: centered logo and tagline, badges, quick links,
  "What it is", two-column feature table, install, AI setup, build from source. Add an original logo and real
  screenshots (light and dark, both languages) taken from the running app with sample data.

## 9. When done (or blocked)
Write `_reference/MORNING.md` (local only, never committed) in Persian: what works, what was only tested with mocks
or an emulator, what is unfinished, how to install the APK and set the API key, and what the owner must do himself
(API key, keystore backup).
