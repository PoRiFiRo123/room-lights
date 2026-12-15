# Changelog

## 2.9 (Dec 2026)
- **Google bulbs:** add a light that only Google Home can reach (like the Crompton Immensa on MyCrompton). Add bulb › "A light in Google Home", type its name as Google Home shows it. Frame then drives it with sentences through Home Assistant's Google Assistant SDK integration ("turn on Crompton bulb", "set Crompton bulb to 40 percent", "set Crompton bulb to blue"). On/off, brightness, colour (nearest named colour) and 4 whites; works in groups, rooms, All lights, schedules, Away, Siri ("… in Lights") and Home Assistant/HomeKit. No scenes or music sync; the controls say so. `roomlights/google.py`, `tests/test_google.py`.
- **Settings › Google Home** (web, iPhone, Android): Home Assistant's address and a long-lived access token, with a test. Stored in `data/google.json` on Frame, never sent back to the apps. `GET/PUT/DELETE /api/google`; `/api/status` has `google`, and each bulb has `effects`. SERVER_VERSION 6.

## 2.8 (Dec 2026)
- **Siri scenes (iPhone):** "Hey Siri, Ocean in Lights", "Run Fireplace in Lights", "Stop the scene in Lights". App Intents in the app itself (no extension, no extra app slot), so all 24 scenes are also ready-made actions in the Shortcuts app, with an optional "Lights" choice (all, a group, a room or a bulb). They go through Frame, so they work wherever the app does. `apple/App/SiriIntents.swift`; `test_scenes.py` checks it lists every scene.
- **Android:** long-press the Lights icon for Ocean, Sunset, Party and Fireplace (runs on all lights and opens the Scenes tab). Voice through Google Assistant needs a Play Store listing, so it's not possible for a side-loaded app. Web: no voice (browsers can't register with Siri).
- `lights homeassistant` installs Docker itself when it's missing.

## 2.7 (Dec 2026)
- **Scenes tab** (web, iPhone, Android): every scene as a big animated card in its own art style — rolling waves for Ocean and Deep dive, flickering flames for Fireplace/Cozy/Candlelight, sweeping beams for Party/Club, a setting sun for Sunset/Summer/Wake up, drifting leaves for Forest/Spring/Fall/Jungle, soft breathing glows for Relax/Romance/TV time, twinkling lights for Halloween/Christmas. Pick All lights, a group, a room or a bulb at the top, tap a card to run it; the playing scene is outlined. Each scene's style + second colour come from `roomlights/scenes.py` (`anim`, `accent`; `ANIMS`), drawn by `web/js/sceneart.js`, `SceneArt.swift`, `SceneArt.kt`.
- Tabs are now Home · Lights · Scenes · Groups · Settings; the house plan (Build) moved to Settings › House plan.
- Home page: press and hold the "All lights" tile to open colour/brightness/scenes (tap still toggles).
- Fix: switching a light off could flip the button back on a few seconds later. When the phone controlled the bulb directly, Frame wasn't told, so its next status (and its reconnect resync) put the old "on" back. The apps now always tell Frame too.
- Fix (iPhone): phone-mic music sync put the phone in call mode (audio from the earpiece, low quality). The audio session now keeps normal speaker/Bluetooth playback while listening.

## 2.6 (Dec 2026)
- 24 WiZ scenes (up from 12): added Wake up, True colors, Spring, Summer, Fall, Jungle, Mojito, Club, Deep dive, Plant growth, Halloween, Steampunk.
- Livelier Scenes grid: the scene dots shimmer in their own colour and the active scene breathes (web, iPhone, Android; respects reduced-motion on web).
- Siri & Gemini: `lights homeassistant` sets up Mosquitto + Home Assistant on Frame and turns on MQTT, so the bulbs (scenes included) flow into Home Assistant and from there to the Apple Home app (Siri) and Google Home (Gemini). The bridge already publishes full HA discovery; no app extension needed. `lights start` now keeps MQTT on when a system Mosquitto is running.

## 2.5 (Dec 2026)
- Direct control at home (iPhone & Android): on the home Wi-Fi the apps talk to WiZ bulbs straight over UDP, so a single-bulb tap/slider works even when Frame is down, with less lag. They fetch the signing key + bulb IP from Frame (`/api/wiz-local`, SERVER_VERSION 5) and fall back to Frame automatically when the bulb can't be reached directly (e.g. on mobile data). Scenes, music, groups, schedules, away and remote still go through Frame. The web app is unchanged (browsers can't do UDP).
- Signing is cross-checked against the bridge by a shared test vector (`test_wiz.py`, `WizLocalTests.swift`, `WizLocalTest.kt`).
- Lights & Groups tiles: **tap toggles on/off, press and hold opens** the colour/brightness/scenes controls (web, iPhone, Android).

## 2.4 (Dec 2026)
- Schedules: turn any light, group or room on or off at a time on chosen days (with a scene and brightness). Settings › Schedules & Away. The bridge fires them every minute. On web, Android and iPhone.
- Away mode: while you're out, the bridge turns lights on and off at random within a time window so the place looks lived-in, then switches them off at the end.
- `/api/schedules` (list/add/edit/delete) and `/api/away`; `/api/status` carries both (SERVER_VERSION 4). `roomlights/schedules.py`, scheduler loop in `bridge.py`.

## 2.3 (Dec 2026)
- WiZ scenes: a "Scenes" tab in the control sheet with the bulb's dynamic scenes (Ocean, Sunset, Party, Fireplace, Forest, Relax, TV time, Candlelight and more). The bulb runs the scene itself; brightness still works. On web, Android and iPhone.
- A bulb that can't run WiZ scenes (a Bluetooth bulb) shows the scene's representative colour instead.
- The tile and group subtitles name the scene that's running. `/api/status` lists the scenes (SERVER_VERSION 3). `roomlights/scenes.py`.

## 2.2 (Dec 2026)
- WiZ firmware 1.34+/1.38+: signed setPilot (sigTs + HMAC-SHA256 with the home's udp_signing_key); `wiz_key.py` saves the key from the WiZ app's local-integration export.
- WiZ discovery falls back to asking every address on the network when the router drops broadcasts.
- Philips WiZ Wi-Fi bulbs: found on the home network in Add bulb, controlled locally (on/off, colour, brightness, whites, music sync, groups). No cloud, no keys. `roomlights/wiz.py`, driver `wiz`.
- Add bulb lists Wi-Fi bulbs first and hides Bluetooth devices until a Bluetooth bulb profile is filled in.
- Pi helpers: `pi/lights.sh` (app, start, bulb, scan, sniff, send), `sniff.py`, `replay.py`.
- Crompton Immensa turned out to be a Tuya Beacon Mesh bulb locked to MyCrompton; it stays on MyCrompton.

## 2.1 (Dec 2026)
- Look: light and dark follow the system, with a Settings override; pick an accent (8 presets or your own colour). Same on web, Android and iPhone.
- Content sits on solid surfaces; Liquid Glass only on floating controls (tab bar, toolbars, tiles over the 3D house), after Paisa Pulse.
- 3D house and plan have light palettes (pale studio floor, daylight); bright accents get dark text.
- Web on laptop and desktop: a glass sidebar instead of the tab bar, and controls dock on the right without covering the house.
- Settings rows with coloured icons, like iOS Settings.

## 2.0 (Dec 2026)
- Native apps: Android (Compose, OpenGL ES 3D) and iPhone (SwiftUI, SceneKit, Liquid Glass on iOS 26), same features as the web app.
- Home: the house in 3D; lights glow and light their rooms; tap a bulb or room to control it.
- Build: plan editor with attach-a-room on any wall (rooms, halls, kitchens, baths, stairs, balconies), doors, windows,
  openings, sizes, multiple floors, bulbs on walls or ceilings; undo; autosave with conflict check; 3D view.
- Groups: any bulbs as one light, with names and icons.
- API: `/api/house`, `/api/groups`, `/api/control` (bulb, group, space, floor, all), bearer token for the apps; `bridge.py --demo`.
- CI: server smoke test, shared geometry fixture checked on JS, Kotlin and Swift, APK + IPA releases.

## 1.x (Dec 2026)
- Bridge to Home Assistant over MQTT, web app with rooms and Add bulb, bulb mapping tools (scan, probe, snoop parser).
