"""WiZ dynamic scenes, shared by the bridge (bridge.py) and the API (web.py).

A scene is a lighting mode the bulb runs by itself: setPilot {"sceneId": N}. Picking one is just
another value of the Home-Assistant "effect" field, alongside "none" and "music", so scenes flow
through the whole command pipeline (MQTT effect_list, the apps, state restore) with no new plumbing.

Each scene also carries a representative colour so a bulb that can't run WiZ scenes (the mock bulb,
a Bluetooth bulb) can still show *something* when the scene is picked, and the apps can tint the
scene button. WiZ scene ids are stable across the WiZ ecosystem.
"""
from collections import namedtuple

Scene = namedtuple("Scene", "name scene_id rgb")

# name, WiZ sceneId, representative RGB (used for the swatch and as the fallback colour on non-WiZ bulbs).
# The WiZ scene ids are stable across the ecosystem. Ordered crowd-pleasers first.
SCENES = [
    Scene("Ocean", 1, (0, 127, 180)),
    Scene("Sunset", 3, (255, 110, 40)),
    Scene("Party", 4, (204, 0, 160)),
    Scene("Forest", 7, (34, 160, 70)),
    Scene("Cozy", 6, (255, 160, 85)),
    Scene("Romance", 2, (214, 60, 110)),
    Scene("Fireplace", 5, (255, 95, 20)),
    Scene("Relax", 16, (255, 180, 120)),
    Scene("Pastel", 8, (235, 150, 200)),
    Scene("Candlelight", 29, (255, 120, 35)),
    Scene("TV time", 18, (60, 90, 170)),
    Scene("Wake up", 9, (255, 200, 120)),
    Scene("True colors", 17, (170, 80, 220)),
    Scene("Spring", 20, (120, 200, 80)),
    Scene("Summer", 21, (255, 170, 60)),
    Scene("Fall", 22, (200, 90, 30)),
    Scene("Jungle", 24, (40, 150, 50)),
    Scene("Mojito", 25, (130, 200, 70)),
    Scene("Club", 26, (190, 0, 180)),
    Scene("Deep dive", 23, (0, 80, 160)),
    Scene("Plant growth", 19, (220, 70, 200)),
    Scene("Halloween", 28, (230, 110, 20)),
    Scene("Christmas", 27, (200, 30, 40)),
    Scene("Steampunk", 32, (200, 140, 60)),
]
_BY_NAME = {s.name: s for s in SCENES}


def names():
    return [s.name for s in SCENES]


def by_name(name):
    return _BY_NAME.get(name)


def api():
    """What the apps get from /api/status: name + swatch colour."""
    return [{"name": s.name, "color": {"r": s.rgb[0], "g": s.rgb[1], "b": s.rgb[2]}} for s in SCENES]
