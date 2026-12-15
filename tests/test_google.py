import asyncio

from roomlights import google
from roomlights.drivers import make_driver


def test_colour_names():
    assert google.colour_name(255, 0, 0) == "red"
    assert google.colour_name(255, 140, 0) == "orange"
    assert google.colour_name(0, 200, 0) == "green"
    assert google.colour_name(0, 80, 255) == "blue"
    assert google.colour_name(150, 60, 255) == "purple"
    assert google.colour_name(255, 80, 180) == "pink"
    assert google.colour_name(250, 245, 240) == "white"


def test_white_steps():
    assert google.white_name(2700) == "warm white"
    assert google.white_name(3500) == "soft white"
    assert google.white_name(4500) == "cool white"
    assert google.white_name(6500) == "daylight"


def test_driver_sentences():
    google.LINK.demo, google.LINK.said = True, []
    d = make_driver({"id": "c", "driver": "google", "address": "google:Crompton bulb"})
    assert d.supports_effects is False

    async def go():
        assert await d.connect()
        await d.power(True)
        await d.rgb(0, 80, 255)
        await d.brightness(40)
        await d.white(2700, 60)
        await d.rgb(0, 0, 0)
    asyncio.run(go())
    assert google.LINK.said == ["turn on Crompton bulb", "set Crompton bulb to blue",
                                "set Crompton bulb brightness to 40 percent", "set Crompton bulb to warm white",
                                "set Crompton bulb brightness to 60 percent", "turn off Crompton bulb"]
    google.LINK.demo = False


def test_link_saves_token(tmp_path):
    link = google.Link()
    link.load(tmp_path)
    assert not link.linked
    link.save("http://ha.local:8123/", "abc")
    again = google.Link()
    again.load(tmp_path)
    assert again.linked and again.url == "http://ha.local:8123" and again.token == "abc"
    again.save("http://ha.local:8123", "")      # empty token keeps the saved one
    assert again.token == "abc"
    assert "token" not in again.api()
