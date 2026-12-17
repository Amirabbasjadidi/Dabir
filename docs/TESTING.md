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
