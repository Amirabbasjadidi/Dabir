# Testing

| Part | Command | Notes |
|---|---|---|
| Server | `cd server && pip install -e '.[test]' && python -m pytest --cov=dabir` | |
| Web unit | `cd web && npm ci && npm test` | Vitest + coverage |
| Android unit | `cd android && ./gradlew testDebugUnitTest` | |

CI runs all of them on every pull request (`.github/workflows/ci.yml`) and writes coverage to the job summary.
| Android instrumented | `cd android && ./gradlew connectedDebugAndroidTest` | Needs an emulator or phone; CI job `e2e-android` |
| Web end-to-end | `cd web && npm run build && npx playwright test` | Starts `python -m dabir.dev` (server + mock AI) |
| Agent evaluation | `AVALAI_API_KEY=… python -m dabir.evals` | Real provider; reported, not enforced |

### Android against a real server (emulator)

`ServerTest` pairs the app with a code, uploads a task made before pairing, keeps a change in the outbox while the
server is unreachable and sends it later, adds a task by text and by voice (transcribe → plan → confirm), receives
a change made elsewhere, and notices a revoked device. CI starts `python -m dabir.dev` and passes its address.

### Web app (Playwright, desktop Chrome and iPhone 13 sizes)

`web/e2e/user.spec.ts`: add by text and by hand, tick and undo; offline edits wait and sync when the network is
back, survive a reload and are removed on sign-out; plain-HTTP mode hides the microphone and sends an audio file
through the confirmation card (nothing saved before confirming); secure context shows the microphone and
registers the service worker. Unit tests (`npm test`): Jalali math (every day 2000–2040 against Intl), the local
store (patches, pending rows, offline, undo, per-user copies) and the view filters.

## Briefs, review, weekly report, Web Push (Milestone 8)

Automated: `server/tests/test_briefs.py` (brief texts, move to tomorrow + undo, isolation, weekly report, push
subscribe rules, scheduler sends each brief/reminder once, persistent repeat, dead subscriptions dropped);
`web/e2e/user.spec.ts` (evening review moves tasks, weekly report, honest notification message without HTTPS);
Android `BriefTest` (unit) and `ReminderTest.eveningReviewNotifiesAndMovesLeftToTomorrow` (emulator).

Manual (needs a real HTTPS deployment, so not in CI):
- [ ] On an HTTPS server, Settings → Notifications → Turn on; "Send a test notification" arrives.
- [ ] A reminder set from the phone also arrives in the browser at its time (best effort, may be late).
- [ ] On iPhone, the app added to the home screen can turn notifications on (iOS 16.4+); in Safari it says why not.
- [ ] Phone: the morning brief appears at the set time with the server off; the evening review's "Move to tomorrow" works.

## Notebook photo, widget, think-with-me (Milestone 9)

Automated: `server/tests/test_photo.py` (vision not configured, read then plan then apply, bad uploads);
`web/e2e/user.spec.ts` (photo → editable lines → apply; think conversation survives reload);
Android `ServerTest.notebookPhotoIsShrunkAndRead`, `ServerTest.thinkWithMeKeepsTheConversation` (emulator).

Manual (real phone, real vision model):
- [ ] Photograph a handwritten Persian notebook page; the lines are right, the proposed tasks are sensible.
- [ ] Add the "Today" widget; ticking a task there removes it and it syncs; + opens the add sheet; dark mode follows the phone.
- [ ] Think with me: a longer chat answers in the chosen language and changes nothing unless asked.
