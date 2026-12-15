"""The scene table and the fallback a non-WiZ bulb uses for a scene."""
import asyncio

from roomlights import scenes
from roomlights.drivers import MockDriver


def test_scene_table():
    assert "Party" in scenes.names()
    party = scenes.by_name("Party")
    assert party.scene_id == 4 and party.rgb == (204, 0, 160)
    assert scenes.by_name("nope") is None
    api = scenes.api()
    ocean = next(x for x in api if x["name"] == "Ocean")
    assert ocean["color"] == {"r": 0, "g": 127, "b": 180} and ocean["anim"] == "waves" and "accent" in ocean
    assert len(api) == len(scenes.names())
    assert all(x["anim"] in scenes.ANIMS for x in api)   # every style must be drawable by the apps


def test_mock_scene_fallback():
    """A bulb that can't run WiZ scenes shows the scene's representative colour."""
    d = MockDriver({"id": "m"})
    sc = scenes.by_name("Forest")
    asyncio.run(d.scene(sc.scene_id, sc.rgb, 80))
    assert d.color == sc.rgb and d.pct == 80
