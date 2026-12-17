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
