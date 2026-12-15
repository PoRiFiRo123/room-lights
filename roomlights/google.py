"""Google bulbs: lights that only Google Home can reach (like the Crompton Immensa on MyCrompton).

Frame can't talk to these bulbs, but Google Assistant can. Home Assistant's Google Assistant SDK integration
(google_assistant_sdk.send_text_command) sends Google a sentence as if you'd said it out loud, so a Google bulb
is driven with sentences: "turn on Crompton bulb", "set Crompton bulb to 40 percent", "set Crompton bulb to blue".

What follows from that:
- on/off and brightness work; colour snaps to a colour name Google knows; white is 4 steps (warm ... daylight)
- no scenes and no music sync (no way to start them, and each command takes 1-3 s through Google's cloud)
- no feedback: Frame assumes the command worked

The link to Home Assistant (its address and a long-lived access token) lives in data/google.json, set from
Settings > Google Home in the apps (PUT /api/google). The token never leaves Frame again.
"""
import asyncio
import colorsys
import json
import logging
from pathlib import Path

import aiohttp

from .drivers import BaseDriver

log = logging.getLogger("roomlights.google")

FILE = "google.json"
PREFIX = "google:"            # a Google bulb's address is "google:<its name in Google Home>"
DEFAULT_URL = "http://localhost:8123"   # Home Assistant on Frame (lights.sh homeassistant)


class Link:
    """Where Home Assistant is, and the token to call it. One per bridge."""

    def __init__(self):
        self.path = None
        self.url = ""
        self.token = ""
        self.demo = False         # demo house: pretend, and remember what would have been said
        self.said = []            # demo/test: sentences sent
        self.ok = None            # last check: True, False, or None (not checked)
        self.error = ""

    @property
    def linked(self):
        return self.demo or bool(self.url and self.token)

    def load(self, data_dir):
        self.path = Path(data_dir) / FILE
        try:
            d = json.loads(self.path.read_text())
        except (OSError, ValueError):
            return
        self.url = (d.get("url") or "").rstrip("/")
        self.token = d.get("token") or ""

    def save(self, url, token):
        self.url = (url or DEFAULT_URL).strip().rstrip("/")
        if token:                 # an empty token keeps the saved one (the apps never get it back)
            self.token = token.strip()
        if self.path:
            self.path.write_text(json.dumps({"url": self.url, "token": self.token}, indent=1))
            try:
                self.path.chmod(0o600)
            except OSError:
                pass

    def forget(self):
        self.url, self.token, self.ok, self.error = "", "", None, ""
        if self.path and self.path.exists():
            self.path.unlink()

    def api(self):
        return {"linked": self.linked, "url": self.url or DEFAULT_URL, "ok": self.ok, "error": self.error,
                "demo": self.demo}

    def _headers(self):
        return {"Authorization": f"Bearer {self.token}", "Content-Type": "application/json"}

    async def check(self):
        """Can Frame reach Home Assistant, and does it have the Google Assistant SDK set up?"""
        if self.demo:
            self.ok, self.error = True, ""
            return True
        if not self.linked:
            self.ok, self.error = False, "Not linked yet."
            return False
        try:
            async with aiohttp.ClientSession(timeout=aiohttp.ClientTimeout(total=8)) as s:
                async with s.get(f"{self.url}/api/services", headers=self._headers()) as r:
                    if r.status == 401:
                        raise RuntimeError("Home Assistant refused the token. Make a new one and paste it again.")
                    if r.status != 200:
                        raise RuntimeError(f"Home Assistant answered {r.status}.")
                    services = await r.json()
            if not any(x.get("domain") == "google_assistant_sdk" for x in services):
                raise RuntimeError("Home Assistant is linked, but its Google Assistant SDK integration isn't set up.")
            self.ok, self.error = True, ""
        except aiohttp.ClientError:
            self.ok, self.error = False, f"Couldn't reach Home Assistant at {self.url}."
        except asyncio.TimeoutError:
            self.ok, self.error = False, f"Home Assistant at {self.url} didn't answer."
        except RuntimeError as e:
            self.ok, self.error = False, str(e)
        return self.ok

    async def say(self, sentence):
        """Send Google a sentence, as if spoken."""
        if self.demo:
            self.said.append(sentence)
            log.info("google (demo): %s", sentence)
            return
        if not self.linked:
            raise RuntimeError("Google Home isn't linked (Settings > Google Home)")
        async with aiohttp.ClientSession(timeout=aiohttp.ClientTimeout(total=15)) as s:
            async with s.post(f"{self.url}/api/services/google_assistant_sdk/send_text_command",
                              headers=self._headers(), json={"command": sentence}) as r:
                if r.status >= 400:
                    raise RuntimeError(f"Home Assistant answered {r.status} to '{sentence}'")
        log.info("google: %s", sentence)


LINK = Link()

# Colour names Google Assistant understands for lights, by hue (degrees).
HUES = [(15, "red"), (40, "orange"), (65, "yellow"), (150, "green"), (195, "cyan"), (250, "blue"),
        (290, "purple"), (335, "pink"), (360, "red")]


def colour_name(r, g, b):
    """The nearest colour word Google knows for an RGB colour."""
    h, s, _v = colorsys.rgb_to_hsv(r / 255, g / 255, b / 255)
    if s < 0.18:
        return "white"
    deg = h * 360
    return next(name for top, name in HUES if deg < top)


def white_name(kelvin):
    """Google's white steps for a colour temperature."""
    if kelvin < 3000:
        return "warm white"
    if kelvin < 4000:
        return "soft white"
    if kelvin < 5200:
        return "cool white"
    return "daylight"


class GoogleDriver(BaseDriver):
    """A bulb Google Home controls, driven with spoken-style sentences through Home Assistant."""

    has_brightness = True
    has_white = True
    supports_effects = False   # no scenes, no music sync

    def __init__(self, cfg):
        super().__init__(cfg)
        addr = self.address or ""
        self.gname = cfg.get("google_name") or (addr[len(PREFIX):] if addr.startswith(PREFIX) else self.name)

    @property
    def connected(self):
        return LINK.linked

    async def connect(self):
        if not LINK.linked:
            log.warning("[%s] Google Home isn't linked yet (Settings > Google Home)", self.id)
            return False
        return True

    async def power(self, on):
        await LINK.say(f"turn {'on' if on else 'off'} {self.gname}")

    async def rgb(self, r, g, b):
        if (r, g, b) == (0, 0, 0):
            return await self.power(False)
        await LINK.say(f"set {self.gname} to {colour_name(r, g, b)}")

    async def brightness(self, pct):
        await LINK.say(f"set {self.gname} brightness to {int(max(1, min(100, round(pct))))} percent")

    async def white(self, kelvin, pct):
        await LINK.say(f"set {self.gname} to {white_name(kelvin)}")
        await self.brightness(pct)
