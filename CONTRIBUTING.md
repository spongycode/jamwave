# Contributing

Thanks for wanting to help. JamWave is a small hobby project, so keep changes focused.

## Before you start

- For anything bigger than a small fix, open an issue first so we can agree on the approach.
- The Android app, the web player and the server share one JSON protocol (see `docs/ARCHITECTURE.md`).
  A protocol change needs to keep older clients working, because the Android app updates on its own schedule.

## Running the tests

```bash
cd server && pip install -r requirements.txt && pytest -q
cd webapp && npm ci && npx tsc --noEmit && npm test
cd android && ./gradlew testDebugUnitTest
```

CI runs the same three on every pull request.

## Code style

Follow the style of the file you're in. Add a test for logic you change, especially sync math, the room state
machine and link parsing. Mobile layouts are checked at 375px width.

## License

By contributing, you agree that your contribution is licensed under the [GPL-3.0](LICENSE), like the rest of the project.
