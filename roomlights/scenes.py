"""WiZ dynamic scenes, shared by the bridge (bridge.py) and the API (web.py).

A scene is a lighting mode the bulb runs by itself: setPilot {"sceneId": N}. Picking one is just
another value of the Home-Assistant "effect" field, alongside "none" and "music", so scenes flow
through the whole command pipeline (MQTT effect_list, the apps, state restore) with no new plumbing.

Each scene also carries a representative colour so a bulb that can't run WiZ scenes (the mock bulb,
a Bluetooth bulb) can still show *something* when the scene is picked, and the apps can tint the
scene button. WiZ scene ids are stable across the WiZ ecosystem.
"""
from collections import namedtuple

Scene = namedtuple("Scene", "name scene_id rgb anim accent")

# Animation styles the apps draw on each scene card (Scenes tab). Keep in step with
# web/js/sceneart.js, apple/App/SceneArt.swift, androidApp/.../ui/SceneArt.kt.
ANIMS = ("waves", "flame", "disco", "sunset", "float", "breathe", "twinkle")

# name, WiZ sceneId, representative RGB (used for the swatch and as the fallback colour on non-WiZ bulbs).
# The WiZ scene ids are stable across the ecosystem. Ordered crowd-pleasers first.
SCENES = [
    Scene("Ocean", 1, (0, 127, 180), "waves", (90, 200, 230)),
    Scene("Sunset", 3, (255, 110, 40), "sunset", (140, 40, 120)),
    Scene("Party", 4, (204, 0, 160), "disco", (0, 200, 255)),
    Scene("Forest", 7, (34, 160, 70), "float", (170, 220, 90)),
    Scene("Cozy", 6, (255, 160, 85), "flame", (255, 210, 140)),
    Scene("Romance", 2, (214, 60, 110), "breathe", (255, 120, 160)),
    Scene("Fireplace", 5, (255, 95, 20), "flame", (255, 200, 60)),
    Scene("Relax", 16, (255, 180, 120), "breathe", (255, 220, 170)),
    Scene("Pastel", 8, (235, 150, 200), "breathe", (150, 200, 255)),
    Scene("Candlelight", 29, (255, 120, 35), "flame", (255, 200, 110)),
    Scene("TV time", 18, (60, 90, 170), "breathe", (140, 90, 220)),
    Scene("Wake up", 9, (255, 200, 120), "sunset", (255, 150, 90)),
    Scene("True colors", 17, (170, 80, 220), "disco", (0, 220, 160)),
    Scene("Spring", 20, (120, 200, 80), "float", (255, 180, 210)),
    Scene("Summer", 21, (255, 170, 60), "sunset", (255, 90, 60)),
    Scene("Fall", 22, (200, 90, 30), "float", (240, 170, 40)),
    Scene("Jungle", 24, (40, 150, 50), "float", (200, 230, 80)),
    Scene("Mojito", 25, (130, 200, 70), "float", (220, 255, 200)),
    Scene("Club", 26, (190, 0, 180), "disco", (60, 80, 255)),
    Scene("Deep dive", 23, (0, 80, 160), "waves", (0, 180, 200)),
    Scene("Plant growth", 19, (220, 70, 200), "float", (120, 60, 200)),
    Scene("Halloween", 28, (230, 110, 20), "twinkle", (130, 40, 180)),
    Scene("Christmas", 27, (200, 30, 40), "twinkle", (30, 160, 70)),
    Scene("Steampunk", 32, (200, 140, 60), "flame", (140, 90, 40)),
]
_BY_NAME = {s.name: s for s in SCENES}


def names():
    return [s.name for s in SCENES]


def by_name(name):
    return _BY_NAME.get(name)


def api():
    """What the apps get from /api/status: name, swatch colour, accent colour and animation style."""
    def c(rgb):
        return {"r": rgb[0], "g": rgb[1], "b": rgb[2]}
    return [{"name": s.name, "color": c(s.rgb), "accent": c(s.accent), "anim": s.anim} for s in SCENES]
