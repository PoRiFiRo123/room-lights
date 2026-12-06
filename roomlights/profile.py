"""Bulb protocol profiles.

A profile is a YAML file that says which Bluetooth characteristic to write to and
what bytes each command is. Byte templates are hex strings with Python format
fields, for example  "56{r:02x}{g:02x}{b:02x}00f0aa".  Spaces, colons, dashes and
underscores in the hex are ignored.

Fields available in templates:
  rgb:         r, g, b            (0-255)
  brightness:  level              (0..brightness_max), pct (0-100)
  white:       temp (0..temp_max, warm->cool unless temp_warm_is_zero is false),
               level, pct, kelvin
"""
import re
from pathlib import Path

import yaml

from .colors import MAX_K, MIN_K, clamp

REQUIRED = ("power_on", "power_off", "rgb")


def _checksum(kind, data):
    if kind in (None, "", "none"):
        return b""
    if kind == "sum8":
        return bytes([sum(data) & 0xFF])
    if kind == "xor8":
        x = 0
        for b in data:
            x ^= b
        return bytes([x])
    raise ValueError(f"unknown checksum type: {kind}")


class Profile:
    def __init__(self, data, source="<inline>"):
        self.source = source
        self.write_char = data.get("write_char")
        self.write_with_response = bool(data.get("write_with_response", False))
        self.commands = data.get("commands") or {}
        self.brightness_max = int(data.get("brightness_max", 100))
        self.temp_max = int(data.get("temp_max", 100))
        self.temp_warm_is_zero = bool(data.get("temp_warm_is_zero", True))
        self.init = data.get("init") or []
        self.checksum = data.get("checksum", "none")
        self.min_interval_ms = int(data.get("min_interval_ms", 40))
        m = data.get("match") or {}
        self.match_name = m.get("name_regex")
        self.match_manufacturers = {int(x) for x in (m.get("manufacturer_ids") or [])}
        self.match_services = {str(x).lower() for x in (m.get("service_uuids") or [])}

    @property
    def can_match(self):
        return bool(self.match_name or self.match_manufacturers or self.match_services)

    def matches(self, name, manufacturer_ids, service_uuids):
        """True if an advertising device looks like this kind of bulb."""
        if self.match_name and name and re.search(self.match_name, name, re.I):
            return True
        if self.match_manufacturers & set(manufacturer_ids):
            return True
        shorts = {u.lower()[4:8] if len(u) > 8 else u.lower() for u in service_uuids}
        return bool(self.match_services & (shorts | {u.lower() for u in service_uuids}))

    @classmethod
    def load(cls, path):
        path = Path(path)
        with open(path) as f:
            return cls(yaml.safe_load(f) or {}, source=str(path))

    def has(self, name):
        tpl = self.commands.get(name)
        return bool(tpl) and "TODO" not in str(tpl).upper()

    def missing(self):
        out = [c for c in REQUIRED if not self.has(c)]
        if not self.write_char or "TODO" in str(self.write_char).upper():
            out.insert(0, "write_char")
        return out

    def build(self, name, **vals):
        """Return the bytes for a command, or None if the profile does not define it."""
        if not self.has(name):
            return None
        text = str(self.commands[name]).format(**vals)
        text = re.sub(r"[\s:_\-]", "", text)
        data = bytes.fromhex(text)
        return data + _checksum(self.checksum, data)

    # Convenience builders -------------------------------------------------
    def level_for(self, pct):
        return int(round(clamp(pct, 0, 100) * self.brightness_max / 100))

    def temp_for(self, kelvin):
        frac = (clamp(kelvin, MIN_K, MAX_K) - MIN_K) / (MAX_K - MIN_K)
        if not self.temp_warm_is_zero:
            frac = 1 - frac
        return int(round(frac * self.temp_max))

    def init_bytes(self):
        return [bytes.fromhex(re.sub(r"[\s:_\-]", "", h)) for h in self.init]
