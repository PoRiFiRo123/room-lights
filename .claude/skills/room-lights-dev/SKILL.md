---
name: room-lights-dev
description: How to change, test, build and ship Room Lights (bridge on the Pi, web app, Android, iPhone). Use for ANY work in this repo.
---

# Room Lights dev

Read `CLAUDE.md` first.

## Loop
- `pip install -r requirements.txt`, then `python3 bridge.py --demo` and open `http://localhost:8090` (sample house, 6 pretend bulbs, 2 groups).
- Before every commit: `python3 -m pyflakes bridge.py roomlights`, `python3 -m pytest -q tests`,
  `for f in web/js/*.js web/sw.js; do node --check $f; done`, `node shared/make-expected.mjs --check`,
  `python3 .github/scripts/server-smoke.py`.
- Look at the web app at 390×844 with Playwright before calling UI work done (Chromium flags for WebGL:
  `--use-gl=angle --use-angle=swiftshader --enable-unsafe-swiftshader`).

## Adding a feature
1. API in `roomlights/web.py` (data in `roomlights/house.py` if it's about the house or groups), a case in `.github/scripts/server-smoke.py`.
2. Web (`web/js/app.js` and friends), then Android (`androidApp/.../ui/*.kt`, models in `logic/Models.kt`) and iPhone
   (`apple/App/*.swift`, models in `Models.swift`). Snake-case JSON keys: Kotlin `@SerialName`, Swift explicit CodingKeys.
3. A line in `CHANGELOG.md`.

## Builds
- Push → `app.yml`. `main` builds everything and publishes Release `build-<run>` (Lights.apk, Lights.ipa).
- `[shots]` in the commit message (or the dispatch call in CLAUDE.md) adds screenshots: read them with
  `gh api repos/PoRiFiRo123/room-lights/contents/ios-home.png?ref=ci-screenshots -q .download_url`.
- Android signing: same key every build (`LIGHTS_ANDROID_KEYSTORE_B64` secret, else the Actions cache).

## Easy to get wrong
- Swift: no tuple patterns in `if let`/`guard let` (`guard let (a, b) = …` doesn't compile); keep `.glassEffect` behind `#available(iOS 26.0, *)`.
- Kotlin: inside a `Canvas {}` lambda, a local `size` shadows `DrawScope.size`; use `this.size`.
- The bridge owns the Pi's Bluetooth: Home Assistant runs without Bluetooth passthrough on purpose.
- A bulb accepts one connection: the MyCrompton app can't connect while the bridge holds it.
- Never answer 502/504 from the API (Cloudflare replaces them with its own page): errors are 400/404/409/500.
