# Testing

| Part | Command | Notes |
|---|---|---|
| Server | `cd server && pip install -e '.[test]' && python -m pytest --cov=dabir` | |
| Web unit | `cd web && npm ci && npm test` | Vitest + coverage |
| Android unit | `cd android && ./gradlew testDebugUnitTest` | |

CI runs all of them on every pull request (`.github/workflows/ci.yml`) and writes coverage to the job summary.
