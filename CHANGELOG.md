# Changelog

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
