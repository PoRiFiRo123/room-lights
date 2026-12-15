"""Bulb drivers.

mock      - a pretend bulb that draws its colour in the terminal (works today, no bulb)
template  - a real Bluetooth LE bulb driven by a YAML profile (profiles/*.yaml)
wiz       - a Philips WiZ Wi-Fi bulb, over the home network (roomlights/wiz.py)
google    - a bulb only Google Home can reach, driven through Home Assistant (roomlights/google.py)
"""
import asyncio
import logging
import time
from pathlib import Path

from .colors import kelvin_to_rgb, scale_rgb
from .profile import Profile

log = logging.getLogger("roomlights.driver")


class BaseDriver:
    has_brightness = False
    has_white = False
    supports_effects = True   # scenes and music sync; Google bulbs can't

    def __init__(self, cfg):
        self.id = cfg["id"]
        self.name = cfg.get("name", self.id)
        self.address = cfg.get("address")
        self.quiet = False  # set during music mode to keep logs readable

    @property
    def connected(self):
        raise NotImplementedError

    async def connect(self):
        raise NotImplementedError

    async def disconnect(self):
        pass

    async def power(self, on):
        raise NotImplementedError

    async def rgb(self, r, g, b):
        raise NotImplementedError

    async def brightness(self, pct):
        raise NotImplementedError

    async def white(self, kelvin, pct):
        # Fallback for bulbs without a white command: approximate with RGB.
        await self.rgb(*scale_rgb(kelvin_to_rgb(kelvin), pct))

    async def scene(self, scene_id, rgb, pct):
        # A bulb that can't run WiZ dynamic scenes shows the scene's representative colour instead.
        await self.rgb(*(scale_rgb(rgb, pct) if not self.has_brightness else rgb))
        if self.has_brightness:
            await self.brightness(pct)


class MockDriver(BaseDriver):
    """Prints a coloured block in the terminal instead of talking to a bulb."""

    has_brightness = True
    has_white = True

    def __init__(self, cfg):
        super().__init__(cfg)
        self._connected = False
        self.on = False
        self.color = (255, 255, 255)
        self.pct = 100

    @property
    def connected(self):
        return self._connected

    async def connect(self):
        await asyncio.sleep(0.2)
        self._connected = True
        log.info("[%s] mock bulb connected", self.id)
        return True

    async def disconnect(self):
        self._connected = False

    def _show(self, what):
        if self.quiet:
            return
        r, g, b = scale_rgb(self.color, self.pct) if self.on else (0, 0, 0)
        block = f"\x1b[48;2;{r};{g};{b}m        \x1b[0m"
        log.info("[%s] %s %s %s rgb=%s bri=%d%%", self.id, block, what,
                 "ON" if self.on else "OFF", self.color, self.pct)

    async def power(self, on):
        self.on = on
        self._show("power")

    async def rgb(self, r, g, b):
        self.color = (r, g, b)
        self._show("rgb")

    async def brightness(self, pct):
        self.pct = pct
        self._show("brightness")

    async def white(self, kelvin, pct):
        self.color = kelvin_to_rgb(kelvin)
        self.pct = pct
        self._show(f"white {kelvin}K")

    async def scene(self, scene_id, rgb, pct):
        self.color = rgb
        self.pct = pct
        self._show(f"scene {scene_id}")


class TemplateDriver(BaseDriver):
    """A Bluetooth LE bulb whose bytes come from a profile file."""

    def __init__(self, cfg, profile):
        super().__init__(cfg)
        if not self.address:
            raise ValueError(f"bulb {self.id}: 'address' is required for the template driver")
        self.profile = profile
        missing = profile.missing()
        if missing:
            raise ValueError(f"profile {profile.source} still needs: {', '.join(missing)}")
        self.has_brightness = profile.has("brightness")
        self.has_white = profile.has("white")
        self.client = None
        self._lock = asyncio.Lock()
        self._last_write = 0.0

    @property
    def connected(self):
        return bool(self.client and self.client.is_connected)

    def _on_disconnect(self, _client):
        log.warning("[%s] bulb disconnected", self.id)

    async def connect(self):
        from bleak import BleakClient, BleakScanner

        log.info("[%s] looking for %s ...", self.id, self.address)
        dev = await BleakScanner.find_device_by_address(self.address, timeout=10.0)
        if dev is None:
            log.warning("[%s] not found (is it powered, and is the phone app disconnected?)", self.id)
            return False
        self.client = BleakClient(dev, disconnected_callback=self._on_disconnect)
        await self.client.connect(timeout=15.0)
        for data in self.profile.init_bytes():
            await self._write(data)
        log.info("[%s] connected", self.id)
        return True

    async def disconnect(self):
        if self.client:
            try:
                await self.client.disconnect()
            except Exception:  # noqa: BLE001
                pass

    async def _write(self, data):
        if data is None:
            return
        async with self._lock:
            gap = self.profile.min_interval_ms / 1000 - (time.monotonic() - self._last_write)
            if gap > 0:
                await asyncio.sleep(gap)
            await self.client.write_gatt_char(
                self.profile.write_char, data, response=self.profile.write_with_response)
            self._last_write = time.monotonic()
            if not self.quiet:
                log.debug("[%s] -> %s", self.id, data.hex())

    async def power(self, on):
        await self._write(self.profile.build("power_on" if on else "power_off"))

    async def rgb(self, r, g, b):
        await self._write(self.profile.build("rgb", r=r, g=g, b=b))

    async def brightness(self, pct):
        p = self.profile
        await self._write(p.build("brightness", level=p.level_for(pct), pct=int(pct)))

    async def white(self, kelvin, pct):
        p = self.profile
        if not p.has("white"):
            return await super().white(kelvin, pct)
        await self._write(p.build("white", temp=p.temp_for(kelvin), level=p.level_for(pct),
                                  pct=int(pct), kelvin=int(kelvin)))


def make_driver(cfg, base_dir="."):
    kind = cfg.get("driver", "mock")
    if kind == "mock":
        return MockDriver(cfg)
    if kind == "wiz":
        from .wiz import WizDriver
        return WizDriver(cfg)
    if kind == "google":
        from .google import GoogleDriver
        return GoogleDriver(cfg)
    if kind == "template":
        path = Path(base_dir) / cfg.get("profile", "profiles/crompton-immensa.yaml")
        return TemplateDriver(cfg, Profile.load(path))
    raise ValueError(f"unknown driver '{kind}' for bulb {cfg.get('id')}")
