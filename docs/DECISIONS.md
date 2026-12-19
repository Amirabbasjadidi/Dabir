# Decisions

Decisions made while building Dabir without the owner available. Newest last. Each one can be revisited.

1. **Versions follow the owner's Simple-Cloud-Android project** (AGP 9.5.3, Kotlin 2.4.21, Compose BOM
   2026.11.01, Gradle 9.9.3, compileSdk 37.2, minSdk 26). They are current, known to build, and already in the
   local Gradle cache.
2. **Server: plain `sqlite3` plus numbered SQL migrations** (`server/dabir/migrations/NNN_*.sql`) instead of an
   ORM. Fewer dependencies; the schema is small.
3. **Web: Preact + Vite + TypeScript.** Small bundle for iPhones on slow links; Jalali dates and Persian digits
   come from `Intl` (`fa-IR-u-ca-persian-nu-arabext`), no date library.
4. **Fonts are self-hosted.** Google Fonts may be unreachable from Iran. Web: Vazirmatn + Inter (both OFL).
   Android: Vazirmatn for Persian; English uses the system Roboto, which Vazirmatn's Latin glyphs are derived
   from, so the two match and nothing extra is bundled.
5. **Icons:** Lucide (ISC) on the web, Material icons (Apache-2.0) on Android. Both outline-style.
6. **The server serves the built web app itself**; Caddy only terminates TLS (public mode) or forwards port 80
   (LAN mode). One origin, no CORS.
7. **Auth = device tokens.** Signing in with a password or claiming a pairing code creates a device with its
   own random token (only the SHA-256 is stored). The web app is just another device. Revoking a device
   invalidates its token at once.
8. **First-run admin password** goes to `data/initial-admin.txt` (mode 600), never to logs; the installer
   prints it once. The admin must change it on first sign-in (12+ characters with letters and digits).
9. **Pairing codes:** 10 characters from an alphabet without look-alikes (no 0/O, 1/I/L), shown as `ABCDE-23456`;
   dashes, case and Persian digits are ignored when typed. Stored hashed, one-time, 10 minutes.
10. **Rate limits are in memory** (one server process). LAN: 10 login/pair attempts per minute per IP and per
    username; public: 5 per minute plus a 15-minute lockout after 10 failed logins.
11. **Client IP** comes from `X-Forwarded-For` only when the direct peer is a private/loopback address (Caddy on
    the same host or Docker network).
12. **Sync** is a per-row revision feed with field-level patches; conflict rules are in `docs/SYNC.md`.
13. **Undo** uses an action log of before/after snapshots grouped by batch; undo writes new revisions so it syncs.
14. **Jalali calendar math** is a port of jalaali-js (MIT) in `server/dabir/dates.py`, tested against every day
    from 2000 to 2040.
15. **Voice = two calls** (transcribe, then plan) so the transcript appears as soon as it arrives; nothing from
    voice or a photo is saved before the user confirms the card. Plans live in memory for 30 minutes.
16. **Vision model default is empty.** Notebook photos need a model verified with "Test vision" in the admin
    panel; nothing is assumed about which AvalAI models accept images.
17. **Server text-to-speech is optional** (`ai_tts_model`, OpenAI-style `/audio/speech`) and only used by the web
    app; Android speaks on the device.
18. **The evaluation set is reported, not enforced, in CI**: a weaker model answer is not a code regression.
    Its checks are themselves tested with scripted ideal and wrong answers.
19. **One icon set everywhere: Lucide.** Android vector drawables are generated from the same Lucide SVGs the web
    uses (`tools/lucide_to_vector.py`); direction-bearing icons are auto-mirrored in RTL.
20. **The in-app language is applied in `attachBaseContext`** and a change re-creates the activity, so strings,
    dialogs, pickers and the layout direction always agree. Notifications use the same localized context.
21. **Android date picker is our own month grid** (Jalali months, weeks from Saturday; Gregorian weeks from Monday),
    because Material's picker is Gregorian only. The time picker is Material's typed `TimeInput` (24-hour).
22. **Reminders:** exact alarms via `USE_EXACT_ALARM` (Android 13+, granted at install for reminder apps) and
    `SCHEDULE_EXACT_ALARM` on 12/12L, with an inexact fallback when denied. Missed reminders up to 12 hours old
    show once after a reboot; persistent reminders repeat every 10 minutes until done; Snooze = 10 minutes.
23. **Completing a recurring task on the phone creates the next occurrence on the phone** (so its reminder works
    offline) and tells the server with `_next_created`, which then does not create another one.
24. **Before pairing the phone works alone**; categories appear after pairing (they come from the server), so no
    duplicate default categories are created.
25. **Plain HTTP on Android is allowed by the network security config and restricted in code.** The XML cannot say
    "private addresses only", so `net/Pairing.kt` refuses `http://` unless the host is a private IPv4/IPv6 literal,
    `localhost`, or ends in `.lan`/`.local` (unit tested). The CGNAT range 100.64.0.0/10 counts as private because
    VPNs such as Tailscale use it.
26. **After pairing the phone takes the profile from the server** (language, theme, calendar, tone, vocabulary,
    brief times); later changes on the phone are sent back with `PATCH /api/me`. Tasks made before pairing are
    uploaded to the account on the first sync. Disconnecting first tries to send what is waiting, then clears the
    phone's copy (the server keeps everything).
27. **Sync on Android** runs in the app right after a change and, if that fails, as a WorkManager job that waits
    for the network; another job runs every 30 minutes. A 401 means the device was revoked: the app says so and
    offers to pair again instead of retrying.
28. **The microphone button works by holding (push-to-talk) and by tapping** (tap to start, tap to send), because
    screen-reader users cannot hold. Audio is AAC/MP4 at 16 kHz.
29. **Spoken replies** use the phone's own voice when it has the language, otherwise the server's `/api/tts` when
    the admin enabled it; on-device Piper is added separately (see the next decisions).
30. **On-device Persian voice: Piper fa_IR ganji_adabi through sherpa-onnx 1.13.8**, chosen by comparing the four
    CC0 Persian voices (docs/VOICE.md). The 67 MB voice is served by the Dabir server and downloaded once by the
    app, so the APK stays small and phones never need GitHub. The AAR is downloaded at build time with a pinned
    SHA-256 (it is not on Maven Central) and not committed.
31. **The web app keeps its own offline copy in localStorage** (per user, removed on sign-out so a shared browser
    keeps nothing) and syncs with the same `/api/sync` protocol as Android. localStorage is enough for a personal
    task list and needs no library; IndexedDB can replace it if lists grow past a few MB.
32. **Plain HTTP (LAN mode) degrades instead of failing:** browsers give no microphone and no service worker
    without a secure context, so the command bar offers "send an audio file" (recorded with the phone's recorder)
    with an explanation, and the page works only while open. Everything else (lists, edits, typed commands,
    offline queue) works the same. On HTTPS the app is an installable PWA with an offline shell.
33. **Web Push and server-sent reminders are part of Milestone 8** (they need the server scheduler that also sends
    the morning brief); until then the web app shows tasks and reminders only while it is open.
34. **The dev/test harness (`python -m dabir.dev`) raises the login and pairing rate limits 20×** through
    `Config.rate_limit_scale`, because browser and emulator suites sign in many times a minute. Production
    never sets it; the limits themselves are tested in `server/tests/test_auth.py`.
35. **Briefs are built in code, not by the AI model.** Morning brief and evening review are short fixed sentences
    from the task lists, so they arrive even when the provider is down and cost nothing. (`server/dabir/briefs.py`)
36. **Android schedules its own briefs and reminders; the server pushes only to browsers.** The phone uses local
    exact alarms from its local copy (works with the server off); the server scheduler (30 s tick, `sent_marks`
    so each brief/reminder is sent once, persistent reminders every 10 minutes, a 12-hour window for missed ones)
    sends Web Push only to users with a browser subscription. Both can fire for a user with both; that is accepted.
37. **Evening review "Move to tomorrow" keeps each task's time and moves its reminder with it**, and is one undo.
    The evening brief is not sent when nothing is left.
38. **VAPID key pair is generated on first use** and the private key kept in the encrypted settings store.
    Push services that answer 404/410 have their subscription deleted.
39. **Notebook photos go in two steps: read, then plan.** The vision model only writes the page's lines
    (`/api/agent/read-photo`); the user sees and can edit them, then the normal agent plans tasks that are applied
    only after confirmation, exactly like voice. If no vision model is set, the error says the admin must choose
    and test one. Phones and browsers shrink photos to 1600 px JPEG first (handwriting stays readable, uploads
    stay small); the server accepts JPEG/PNG/WebP up to 8 MB.
40. **The Android widget uses plain RemoteViews, not Jetpack Glance**, to avoid another library for one list.
    It reads the local copy (works offline), ticks tasks in place, and refreshes on every local change.
41. **Think-with-me keeps one conversation per device** (its id stored locally, the messages on the server) until
    the user starts a new one; it uses the "think" model and may change tasks only when asked, always with Undo.

## Scope change: standalone Android app (2026-12-18)

The owner changed the scope: Dabir is now one Android app with no server, web app, admin panel, pairing or
installers. The app calls the OpenAI-compatible API itself. Decisions 2, 3, 6–13, 15 (server parts), 16–18 (server
parts), 23–34, 36 (server part) and 38 no longer apply; their code was removed. The rest stand unless changed below.

42. **The API key is protected by the Android Keystore.** An AES-256-GCM key is generated inside the Keystore
    (non-exportable); the API key is stored only as ciphertext + IV in app-private preferences, which are excluded
    from Android backup and device transfer. The key is never logged, never shown again after saving (only "set"),
    and never part of the repository or APK.
43. **Same provider behaviour as the server had, now in Kotlin** (`ai/`): main model with an 8 s budget, then the
    fallback model once on error or timeout (not on 401/403); tool calls are executed only from the answer that was
    kept, and the agent never applies the same mutating call twice in one turn.
44. **The agent's tools run on the local Room database**, inside the same Undo groups as manual edits. Voice and
    photo use plan mode: mutating tool calls are recorded, not run, and are applied only after the user confirms
    the card (all or a selection). Text commands apply at once with Undo.
45. **Conversations are kept on the phone** (Room): the command bar's conversation lasts 30 minutes of quiet;
    think-with-me keeps one conversation until the user starts a new one.
46. **Usage log is local**: each AI call records model, kind, duration, success and token counts; Settings shows
    the last 30 days. Cost is not guessed: prices differ per provider and are not in the API.
47. **Plain `http://` base URLs are allowed only for private addresses and `.lan`/`.local` hosts** (enforced in
    code, the former pairing rule), so a self-hosted model server on the LAN works; everything else needs HTTPS
    with normal certificate checks.
48. **The Persian Piper voice is downloaded by the app** from this repository's GitHub release (a zip with a pinned
    SHA-256) or imported from a file the user picked, instead of from a Dabir server. Until then, and if it fails,
    the phone's own TTS speaks. The APK stays small.
49. **The weekly report, briefs and the widget are computed from the local database**; no network needed.
50. **The evaluation set runs as a JVM test** against a scripted mock provider (checks the tool loop and the
    checks themselves); with `AVALAI_API_KEY` set it also runs against the real API and prints a report.
51. **Out-of-range dates from the model are rejected** (year outside last year … ten years ahead), because a Jalali
    date sent as Gregorian (`1405-09-27`) parses as a valid date. The error goes back to the model, which retries.
52. **One mock AI for JVM and emulator tests** (`android/app/src/sharedTest`, a MockWebServer dispatcher ported
    from the old Python mock), added to both test source sets. With a real key the eval test fails on any failed
    case; against the mock it only requires the runner and the simple cases to work.
53. **App backup stays off** (`allowBackup="false"`), which already keeps the encrypted key (and the Keystore-bound
    ciphertext that could not be decrypted on another phone anyway) out of backups; no separate backup rules.
54. **The voice zip** `dabir-voice-fa-ganji_adabi.zip` (sherpa-onnx's model directory repacked as zip, SHA-256
    `d7f5290c…9a56`) is published on the GitHub release `voice-fa-1`, separate from app releases so its URL is stable.
55. **Tested against the real AvalAI API on 2026-12-18** with a test key the owner provided (not stored): the
    evaluation set passed 17/17 with `gpt-6-luna`. `gpt-6-luna` and `gpt-6.1-sol` read images, so `gpt-6-luna` is
    the default photo-reading model. Providers reject a 1×1 image, so "Test photo reading" sends a 64×64 one.
56. **Releases are built by GitHub Actions on a `v*` tag** with the keystore from repository secrets; the version
    comes from the tag, the job checks the signer's CN before publishing, and notes come from
    `docs/release-notes/<tag>.md`. The keystore backup stays with the owner, outside git (`docs/RELEASING.md`).
57. **README screenshots use fictional sample data** seeded into the emulator's database, so no real tasks appear.
58. **The voice download runs in a foreground service (`dataSync`)** with a progress notification instead of in the
    screen's coroutine, so leaving the screen or the app no longer stops it. A foreground service rather than the
    system DownloadManager, because installing (checksum and unzip) must run right after the download.
59. **The installed voice can be saved as a zip** in the layout "From file" reads (re-zipped from the installed
    files, so no second 67 MB copy is kept on the phone).
60. **New logo**: the letter dāl (د, the first letter of دبیر) as one rounded white stroke on teal, with an amber
    reminder dot (`design/logo.svg`, launcher `ic_launcher_foreground.xml`).
61. **Screens with text fields pad for the keyboard** (`imePadding` before `verticalScroll`), so the focused field
    scrolls above the keyboard.
62. **Logo changed again to a spiral notebook** (teal cover, white label, amber bookmark ribbon on a mint background),
    replacing decision 60's letter mark at the owner's request. The launcher icon has a **monochrome layer**, so
    Android 13+ themed icons tint it with the wallpaper colours.
63. *(Superseded by 65.)* **First run follows the phone's language**: Persian on a Persian phone, English (with the Gregorian calendar)
    otherwise. An existing install that saved settings before the language key existed stays Persian. New
    English installs get "Work" and "Personal" categories instead of the Persian ones.
64. **The first day of the week is a setting** (Saturday, Sunday or Monday). Until chosen it defaults to Saturday
    for the Jalali calendar and Monday for the Gregorian. The weekly report stays a rolling last-7-days view.
65. **Persian stays the default language** on every phone (owner's call; reverts 63). Default categories are
    generic and per language ("کار"/"شخصی", "Work"/"Personal", index-aligned in `DEFAULT_CATEGORIES`); when the
    language changes, a default category the user has not renamed is renamed to the other language's name.
66. **Categories are managed in Settings** (add, rename, delete with confirmation). Deleting is a soft delete;
    tasks keep everything else and show no category.
67. **A voice per language.** English gets its own Piper voice (`en_US-ljspeech-medium`, public-domain dataset),
    published as release `voice-en-1` with a pinned SHA-256, downloaded the same way as the Persian one. The
    Persian voice keeps its old folder (`voice/current`), English uses `voice/en`. Replies use the voice of the
    app's language, then the phone's own text-to-speech.
68. **New-version notice, never self-update.** At most once a day (on app start) the release build asks the
    GitHub API for the latest release; if its `vX.Y.Z` tag is newer, it posts one notification per version that
    opens the release page. The app downloads and installs nothing (Play Protect flags apps that install APKs).
    A Settings switch turns it off; debug builds never check.
69. **Voice chat instead of push-to-talk.** The mic opens a full-screen, hands-free conversation: on-device
    end-of-speech detection, transcription, the agent in "talk" mode, the reply spoken, then listening again. The
    agent asks before changing anything and acts on "yes"; changes are applied directly with Undo (no plan card).
    It is half-duplex (no barge-in by voice) to avoid echo; tap to interrupt. The OpenAI Realtime API would be
    closer to ChatGPT's voice mode but AvalAI does not offer it (checked 2026-12-19). Notebook photos keep the
    plan card.
70. **AI voices are optional and paid.** Spoken replies use either the free device voice (Piper / phone) or an AI
    voice through the user's own AI service (ElevenLabs via `/audio/speech`, OpenAI marin/cedar via an audio chat
    completion). Users can add ElevenLabs voices by link; no ElevenLabs key is needed, the provider proxies it.
71. **Photos open a chat instead of a confirmation card.** A photo opens a full-screen chat about it: the user
    types or talks (the chat's mic opens the voice screen on the same conversation), and the agent asks before
    changing anything and acts on "yes" ("chat" mode, or "talk" by voice), like the voice chat. The photo itself is
    sent to the vision model with every turn, so follow-up questions still see it, and is never stored in the
    conversation history. This costs image tokens on each turn; the plan card is no longer used by the UI.
72. **Two kinds of reminder: notification or alarm.** An alarm reminder rings like the phone's clock app: it is
    scheduled with `setAlarmClock`, uses an alarm-usage channel per chosen ringtone with an insistent sound and a
    full-screen screen (Done, snooze 5/10/30 min, stop), and stops ringing by itself after 5 minutes. Alarm-usage
    sound passes Do Not Disturb in its default "priority" mode; "total silence" can still block it. A task can also
    have extra reminders before its time (for example an alarm 1 hour before and a notification 15 minutes before),
    stored as `alertsBefore` ("60a,15n"). An earlier reminder missed by more than 5 minutes is not shown late.
73. **Bulk changes by selection.** A long press selects tasks; the top bar then offers select all, done, move date,
    category, important and delete, each with Undo. Swipes are off while selecting.
74. **On-time statistics come from the due-date history.** Each task keeps the list of days it was due
    (`dueHistory`, appended when the due date changes). A due day that was later moved counts as "postponed"; the
    last due day counts as "done that day" if the task was finished by then, "postponed" if finished later, and
    "not done" if it is still open and the day has passed. Today's open tasks are not counted yet. Older tasks start
    with their current due date only.
75. **Backup is a plain JSON file chosen by the user.** It holds tasks, categories and the app's settings, but never
    the AI key (it stays in the encrypted store, and must be entered again after restoring on a new phone). Restore
    replaces everything after a confirmation and reschedules reminders.
76. **The new-version check runs when the app opens and with the morning brief**, at most every 3 hours, plus a
    "Check now" button in Settings. Before, it ran only at process start once a day, so a phone that kept the app in
    memory never checked. It still only notifies with a link; it never downloads.
77. **Mitra was removed** because AvalAI returns 503 for it with every model; a saved choice falls back to the
    default voice.
