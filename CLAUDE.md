# Room Lights — project context

Controls Crompton Immensa Bluetooth bulbs from Frame (the user's Pi 4) and replaces the MyCrompton app.
Load the `room-lights-dev` skill (`.claude/skills/room-lights-dev/SKILL.md`) before changing anything.

## Layout
- `bridge.py` + `roomlights/` — the Pi side (Python, aiohttp): BLE drivers, MQTT/Home Assistant, the API and the web app on :8090.
  `--demo` runs a sample house with pretend bulbs and no MQTT.
- `web/` — the web app (PWA, plain ES modules, three.js vendored in `web/vendor/`, no build step). **The reference** for the native apps.
- `androidApp/` — native Android (Kotlin, Compose, own OpenGL ES 2 renderer), structured like Frame's and Paisa Pulse's.
- `apple/` — native iPhone (SwiftUI, SceneKit, XcodeGen `project.yml`), Liquid Glass via `.glassEffect` on iOS 26, material fallback on 18.
- `shared/fixtures/` — the house geometry fixture all three platforms test against.

## Rules
- **Parity:** every feature ships on web, Android and iPhone together, same behaviour. The web app is the reference.
- Look: iOS 26 Liquid Glass on all three (floating glass tab bar, glass cards and sheets, Apple Home yellow `#FFD60A`, dark).
  Tokens live in `web/css/app.css`, `ui/Theme.kt`, `Theme.swift`; change them together.
- **Geometry** (`geometry.js`, `Geometry.kt`, `Geometry.swift`) must give identical results. Change all three, then
  `node shared/make-expected.mjs` to rewrite the fixture on purpose; CI checks JS, Kotlin and Swift against it.
- The API is shared: change `roomlights/web.py` and all three clients together; bump `SERVER_VERSION` when an app needs something new.
- The iPhone app has **no extensions** (one free Apple ID app slot). Ask before adding one.
- `config.yaml` and `data/` never go to git.
- No Swift compiler or Android SDK in Claude's environment: push and read the CI run (`gh run list`, `gh run view <id> --log-failed`).
  `gh workflow run` needs GraphQL, which isn't available: dispatch with `gh api -X POST repos/PoRiFiRo123/room-lights/actions/workflows/app.yml/dispatches -f ref=main -f 'inputs[screenshots]=true'`.
