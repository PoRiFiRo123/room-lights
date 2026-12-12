"""Timed schedules and Away mode, stored in data/schedules.json.

A schedule applies an action to a target at a clock time on chosen weekdays:

    {"id": "...", "name": "Lights off", "enabled": true,
     "target": {"kind": "all"|"bulb"|"group"|"space"|"floor", "id": "..."},
     "time": "23:30", "days": [0,1,2,3,4],      # 0=Mon .. 6=Sun; [] = every day
     "action": {"state": "ON", "brightness": 160, "effect": "Cozy"}}

The action is an ordinary control command; the bridge re-validates it (clamps ranges, checks the
effect), so this module only keeps the known keys with sane types.

Away mode makes the house look lived-in while you're out. Within [start, end] the bridge randomly
turns the target's bulbs on and off; when the window ends it turns them all off:

    {"enabled": false, "start": "18:30", "end": "23:00", "target": {"kind": "all"}}

The bridge runs both (bridge.py scheduler_loop); this module is only the data.
"""
import json
import os
import re
import tempfile
import time as _time
from pathlib import Path

TARGET_KINDS = ("all", "bulb", "group", "space", "floor")
_TIME_RE = re.compile(r"^([01]\d|2[0-3]):[0-5]\d$")


class Invalid(ValueError):
    pass


def _name(v, default, limit=40):
    s = re.sub(r"\s+", " ", str(v or "")).strip()
    return (s or default)[:limit]


def _id(prefix):
    return f"{prefix}{int(_time.time() * 1000) % 10_000_000:07d}{os.urandom(2).hex()}"


def _time_str(v, name="time"):
    s = str(v or "").strip()
    if not _TIME_RE.match(s):
        raise Invalid(f"{name} must be HH:MM (24-hour)")
    return s


def _target(raw):
    raw = raw or {}
    kind = raw.get("kind")
    if kind not in TARGET_KINDS:
        raise Invalid("pick what the schedule controls")
    if kind == "all":
        return {"kind": "all"}
    tid = str(raw.get("id") or "").strip()
    if not tid:
        raise Invalid("that target needs an id")
    return {"kind": kind, "id": tid[:60]}


def _days(raw):
    if not isinstance(raw, list):
        return []
    out = sorted({int(d) for d in raw if isinstance(d, (int, float)) and 0 <= int(d) <= 6})
    return out  # [] means every day


def clean_action(raw):
    """Keep only the control keys we understand, with safe types. The bridge clamps and checks them."""
    if not isinstance(raw, dict):
        raise Invalid("the action is missing")
    out = {}
    state = str(raw.get("state", "")).upper()
    if state in ("ON", "OFF"):
        out["state"] = state
    if isinstance(raw.get("brightness"), (int, float)):
        out["brightness"] = int(raw["brightness"])
    if isinstance(raw.get("effect"), str) and raw["effect"]:
        out["effect"] = raw["effect"][:40]
    if isinstance(raw.get("color_temp"), (int, float)):
        out["color_temp"] = int(raw["color_temp"])
    c = raw.get("color")
    if isinstance(c, dict) and all(k in c for k in "rgb"):
        out["color"] = {k: int(c[k]) for k in "rgb"}
    if not out:
        raise Invalid("the action does nothing")
    return out


def clean_schedule(raw, sid=None):
    if not isinstance(raw, dict):
        raise Invalid("each schedule must be an object")
    return {
        "id": sid or _id("sch_"),
        "name": _name(raw.get("name"), "Schedule"),
        "enabled": raw.get("enabled", True) is not False,
        "target": _target(raw.get("target")),
        "time": _time_str(raw.get("time")),
        "days": _days(raw.get("days")),
        "action": clean_action(raw.get("action")),
    }


def clean_away(raw):
    raw = raw or {}
    return {
        "enabled": bool(raw.get("enabled")),
        "start": _time_str(raw.get("start") or "18:30", "start"),
        "end": _time_str(raw.get("end") or "23:00", "end"),
        "target": _target(raw.get("target") or {"kind": "all"}),
    }


def in_window(hm, start, end):
    """Is clock time hm (HH:MM) within [start, end)? Handles windows that cross midnight."""
    if start <= end:
        return start <= hm < end
    return hm >= start or hm < end


class Store:
    """data/schedules.json: {"schedules": [...], "away": {...}}, written atomically."""

    def __init__(self, data_dir):
        self.dir = Path(data_dir)
        self.dir.mkdir(parents=True, exist_ok=True)
        self.path = self.dir / "schedules.json"
        self.schedules = []
        self.away = clean_away({})
        raw = self._read()
        for s in raw.get("schedules") or []:
            try:
                self.schedules.append(clean_schedule(s, sid=s.get("id")))
            except Invalid:
                pass  # drop a schedule we can't make sense of rather than refuse to start
        try:
            self.away = clean_away(raw.get("away"))
        except Invalid:
            pass

    def _read(self):
        try:
            data = json.loads(self.path.read_text())
            return data if isinstance(data, dict) else {}
        except (OSError, ValueError):
            return {}

    def _write(self):
        data = {"schedules": self.schedules, "away": self.away}
        fd, tmp = tempfile.mkstemp(dir=self.dir, prefix=".schedules-")
        with os.fdopen(fd, "w") as f:
            json.dump(data, f, indent=1)
        os.replace(tmp, self.path)

    def add(self, raw):
        if len(self.schedules) >= 100:
            raise Invalid("at most 100 schedules")
        s = clean_schedule(raw)
        self.schedules.append(s)
        self._write()
        return s

    def update(self, sid, raw):
        for i, s in enumerate(self.schedules):
            if s["id"] == sid:
                merged = {**s, **{k: v for k, v in raw.items() if v is not None}}
                self.schedules[i] = clean_schedule(merged, sid=sid)
                self._write()
                return self.schedules[i]
        raise KeyError(sid)

    def delete(self, sid):
        before = len(self.schedules)
        self.schedules = [s for s in self.schedules if s["id"] != sid]
        if len(self.schedules) == before:
            raise KeyError(sid)
        self._write()

    def set_away(self, raw):
        self.away = clean_away(raw)
        self._write()
        return self.away
