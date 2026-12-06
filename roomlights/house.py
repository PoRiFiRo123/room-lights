"""The house: floors, spaces (rooms, halls, stairs, balconies), doors and windows, and where each bulb sits.

Stored in data/house.json and edited from the Build tab of every app. Everything is in metres on a
top-down plan: x grows east, y grows south. Spaces are rectangles. Each space has four walls
(n, e, s, w); a door or window belongs to one wall but also cuts any wall of a neighbouring space that
lies on the same line, so two rooms sharing a wall get one doorway through both.

    {
      "rev": 7,
      "floors": [{"id": "f1", "name": "Ground floor", "level": 0, "height": 3.0, "spaces": [
          {"id": "s1", "name": "Bedroom", "kind": "room", "x": 0, "y": 0, "w": 4, "d": 3.5,
           "dir": "n",                     # stairs only: the way you walk up
           "openings": [{"id": "o1", "wall": "e", "kind": "door", "at": 1.2, "width": 0.9, "height": 2.1,
                         "sill": 0}]}]}],
      "fixtures": [{"id": "x1", "bulb": "ceiling_0001", "floor": "f1", "space": "s1",
                    "wall": "n", "at": 2.0, "h": 2.3, "at2": null}]   # wall "c" = ceiling (at, at2 = x, y in the room)
    }

The 3D model is built from this on each device (web/js/geometry.js, and the same code in Kotlin and Swift).
"""
import json
import os
import re
import tempfile
import time
from pathlib import Path

WALLS = ("n", "e", "s", "w")
KINDS = ("room", "hall", "kitchen", "bath", "stairs", "balcony")
OPENINGS = ("door", "window", "arch")


class Invalid(ValueError):
    pass


def _num(v, lo, hi, default=None, name="value"):
    if v is None or v == "":
        if default is None:
            raise Invalid(f"{name} is missing")
        return default
    try:
        f = float(v)
    except (TypeError, ValueError):
        raise Invalid(f"{name} must be a number") from None
    if f != f:  # NaN
        raise Invalid(f"{name} must be a number")
    return round(min(hi, max(lo, f)), 3)


def _id(v, prefix):
    s = str(v or "").strip()
    if re.fullmatch(r"[A-Za-z0-9_\-]{1,40}", s):
        return s
    return f"{prefix}{int(time.time() * 1000) % 10_000_000:07d}{os.urandom(2).hex()}"


def _name(v, default, limit=40):
    s = re.sub(r"\s+", " ", str(v or "")).strip()
    return (s or default)[:limit]


def empty():
    return {"rev": 0, "floors": [{"id": "f1", "name": "Ground floor", "level": 0, "height": 3.0,
                                  "spaces": []}], "fixtures": []}


def validate(raw):
    """Clean a house sent by an app. Raises Invalid with a readable message."""
    if not isinstance(raw, dict):
        raise Invalid("house must be an object")
    floors_in = raw.get("floors")
    if not isinstance(floors_in, list) or not floors_in:
        raise Invalid("a house needs at least one floor")
    if len(floors_in) > 12:
        raise Invalid("at most 12 floors")
    floors, ids = [], set()
    for i, f in enumerate(floors_in):
        if not isinstance(f, dict):
            raise Invalid("each floor must be an object")
        fid = _id(f.get("id"), "f")
        if fid in ids:
            raise Invalid(f"duplicate id {fid}")
        ids.add(fid)
        spaces = []
        for s in f.get("spaces") or []:
            if not isinstance(s, dict):
                raise Invalid("each space must be an object")
            sid = _id(s.get("id"), "s")
            if sid in ids:
                raise Invalid(f"duplicate id {sid}")
            ids.add(sid)
            kind = s.get("kind") if s.get("kind") in KINDS else "room"
            w = _num(s.get("w"), 0.6, 40, name="width")
            d = _num(s.get("d"), 0.6, 40, name="depth")
            openings = []
            for o in s.get("openings") or []:
                if not isinstance(o, dict) or o.get("wall") not in WALLS:
                    continue
                okind = o.get("kind") if o.get("kind") in OPENINGS else "door"
                length = w if o["wall"] in ("n", "s") else d
                width = _num(o.get("width"), 0.3, length, 0.9 if okind != "window" else 1.2, "opening width")
                oid = _id(o.get("id"), "o")
                if oid in ids:
                    raise Invalid(f"duplicate id {oid}")
                ids.add(oid)
                openings.append({
                    "id": oid, "wall": o["wall"], "kind": okind,
                    "at": _num(o.get("at"), 0, max(0.0, length - width), (length - width) / 2, "opening position"),
                    "width": width,
                    "height": _num(o.get("height"), 0.3, 5, 2.1 if okind != "window" else 1.2, "opening height"),
                    "sill": _num(o.get("sill"), 0, 3, 0.9 if okind == "window" else 0, "sill") if okind == "window" else 0,
                })
            space = {"id": sid, "name": _name(s.get("name"), kind.capitalize()), "kind": kind,
                     "x": _num(s.get("x"), -200, 200, 0, "x"), "y": _num(s.get("y"), -200, 200, 0, "y"),
                     "w": w, "d": d, "openings": openings}
            if kind == "stairs":
                space["dir"] = s.get("dir") if s.get("dir") in WALLS else "n"
            spaces.append(space)
        if len(spaces) > 80:
            raise Invalid("at most 80 spaces on a floor")
        floors.append({"id": fid, "name": _name(f.get("name"), f"Floor {i + 1}"),
                       "level": int(_num(f.get("level"), -3, 20, i, "level")),
                       "height": _num(f.get("height"), 2.2, 6, 3.0, "floor height"),
                       "spaces": spaces})
    floors.sort(key=lambda f: f["level"])
    space_index = {s["id"]: (f, s) for f in floors for s in f["spaces"]}
    fixtures = []
    for x in raw.get("fixtures") or []:
        if not isinstance(x, dict) or x.get("space") not in space_index:
            continue  # its room was deleted
        floor, space = space_index[x["space"]]
        wall = x.get("wall") if x.get("wall") in WALLS + ("c",) else "c"
        length = space["w"] if wall in ("n", "s", "c") else space["d"]
        xid = _id(x.get("id"), "x")
        if xid in ids:
            raise Invalid(f"duplicate id {xid}")
        ids.add(xid)
        fixtures.append({
            "id": xid, "bulb": str(x["bulb"])[:60] if x.get("bulb") else None,
            "floor": floor["id"], "space": space["id"], "wall": wall,
            "at": _num(x.get("at"), 0, length, length / 2, "bulb position"),
            "at2": _num(x.get("at2"), 0, space["d"], space["d"] / 2, "bulb position") if wall == "c" else None,
            "h": _num(x.get("h"), 0.2, floor["height"], min(2.3, floor["height"] - 0.3), "bulb height"),
        })
    if len(fixtures) > 200:
        raise Invalid("at most 200 bulbs")
    return {"rev": int(raw.get("rev") or 0), "floors": floors, "fixtures": fixtures}


def sample():
    """A two-floor demo house (demo mode, screenshots, and the 'Start from an example' button)."""
    return validate({
        "floors": [
            {"id": "f1", "name": "Ground floor", "level": 0, "height": 3.0, "spaces": [
                {"id": "living", "name": "Living", "kind": "room", "x": 0, "y": 0, "w": 5.2, "d": 4.2,
                 "openings": [{"id": "o_lw1", "wall": "n", "kind": "window", "at": 1.6, "width": 2.0},
                              {"id": "o_lk", "wall": "e", "kind": "arch", "at": 1.4, "width": 1.4},
                              {"id": "o_lh", "wall": "s", "kind": "door", "at": 3.9, "width": 0.9}]},
                {"id": "kitchen", "name": "Kitchen", "kind": "kitchen", "x": 5.2, "y": 0, "w": 3.2, "d": 4.2,
                 "openings": [{"id": "o_kw", "wall": "e", "kind": "window", "at": 1.5, "width": 1.2}]},
                {"id": "hall", "name": "Hall", "kind": "hall", "x": 0, "y": 4.2, "w": 5.2, "d": 1.6,
                 "openings": [{"id": "o_front", "wall": "w", "kind": "door", "at": 0.35, "width": 1.0}]},
                {"id": "stairs", "name": "Stairs", "kind": "stairs", "dir": "e", "x": 5.2, "y": 4.2, "w": 3.2, "d": 1.6,
                 "openings": []},
            ]},
            {"id": "f2", "name": "First floor", "level": 1, "height": 2.9, "spaces": [
                {"id": "bedroom", "name": "Bedroom", "kind": "room", "x": 0, "y": 0, "w": 4.6, "d": 4.2,
                 "openings": [{"id": "o_bw", "wall": "n", "kind": "window", "at": 1.3, "width": 2.0},
                              {"id": "o_bd", "wall": "s", "kind": "door", "at": 3.4, "width": 0.9}]},
                {"id": "study", "name": "Study", "kind": "room", "x": 4.6, "y": 0, "w": 3.8, "d": 4.2,
                 "openings": [{"id": "o_sw", "wall": "e", "kind": "window", "at": 1.4, "width": 1.4},
                              {"id": "o_sd", "wall": "s", "kind": "door", "at": 0.4, "width": 0.9}]},
                {"id": "landing", "name": "Landing", "kind": "hall", "x": 0, "y": 4.2, "w": 8.4, "d": 1.6,
                 "openings": []},
                {"id": "balcony", "name": "Balcony", "kind": "balcony", "x": 0, "y": 5.8, "w": 4.6, "d": 1.4,
                 "openings": [{"id": "o_bal", "wall": "n", "kind": "door", "at": 1.8, "width": 1.0}]},
            ]},
        ],
        "fixtures": [
            {"id": "x_living", "bulb": "living_ceiling", "space": "living", "wall": "c"},
            {"id": "x_lamp", "bulb": "living_lamp", "space": "living", "wall": "w", "at": 2.0, "h": 1.6},
            {"id": "x_kitchen", "bulb": "kitchen", "space": "kitchen", "wall": "c"},
            {"id": "x_bed", "bulb": "bedroom_ceiling", "space": "bedroom", "wall": "c"},
            {"id": "x_bedside", "bulb": "bedside", "space": "bedroom", "wall": "e", "at": 3.2, "h": 1.2},
            {"id": "x_desk", "bulb": "desk", "space": "study", "wall": "n", "at": 1.9, "h": 1.8},
        ],
    })


class Store:
    """data/house.json and data/groups.json, written atomically."""

    def __init__(self, data_dir):
        self.dir = Path(data_dir)
        self.dir.mkdir(parents=True, exist_ok=True)
        self.house_path = self.dir / "house.json"
        self.groups_path = self.dir / "groups.json"
        self.house = self._read(self.house_path, None)
        if self.house is None:
            self.house = empty()
        else:
            try:
                rev = self.house.get("rev", 0)
                self.house = validate(self.house)
                self.house["rev"] = rev
            except Invalid:
                self.house = empty()
        self.groups = [g for g in self._read(self.groups_path, []) if isinstance(g, dict) and g.get("id")]

    @staticmethod
    def _read(path, default):
        try:
            return json.loads(path.read_text())
        except (OSError, ValueError):
            return default

    def _write(self, path, data):
        fd, tmp = tempfile.mkstemp(dir=self.dir, prefix=f".{path.stem}-")
        with os.fdopen(fd, "w") as f:
            json.dump(data, f, indent=1)
        os.replace(tmp, path)

    # --- house ------------------------------------------------------------
    def save_house(self, raw, base_rev=None):
        if base_rev is not None and int(base_rev) != self.house["rev"]:
            raise Conflict(self.house)
        house = validate(raw)
        house["rev"] = self.house["rev"] + 1
        self.house = house
        self._write(self.house_path, house)
        return house

    def space_of_bulb(self, bulb_id):
        for x in self.house["fixtures"]:
            if x.get("bulb") == bulb_id:
                for f in self.house["floors"]:
                    for s in f["spaces"]:
                        if s["id"] == x["space"]:
                            return f, s
        return None, None

    def bulbs_in(self, kind, target_id):
        if kind == "space":
            return [x["bulb"] for x in self.house["fixtures"] if x["space"] == target_id and x.get("bulb")]
        if kind == "floor":
            return [x["bulb"] for x in self.house["fixtures"] if x["floor"] == target_id and x.get("bulb")]
        return []

    def forget_bulb(self, bulb_id):
        changed = False
        for x in self.house["fixtures"]:
            if x.get("bulb") == bulb_id:
                x["bulb"] = None
                changed = True
        if changed:
            self.house["rev"] += 1
            self._write(self.house_path, self.house)
        for g in self.groups:
            if bulb_id in g["bulbs"]:
                g["bulbs"].remove(bulb_id)
        self._write(self.groups_path, self.groups)

    # --- groups -----------------------------------------------------------
    def clean_group(self, raw, known_bulbs, gid=None):
        bulbs = []
        for b in raw.get("bulbs") or []:
            if b in known_bulbs and b not in bulbs:
                bulbs.append(b)
        if not bulbs:
            raise Invalid("pick at least one bulb")
        icon = raw.get("icon") if isinstance(raw.get("icon"), str) and len(raw["icon"]) <= 24 else "lightbulb"
        return {"id": gid or _id(None, "g"), "name": _name(raw.get("name"), "Group"), "icon": icon,
                "bulbs": bulbs}

    def add_group(self, raw, known_bulbs):
        if len(self.groups) >= 100:
            raise Invalid("at most 100 groups")
        g = self.clean_group(raw, known_bulbs)
        self.groups.append(g)
        self._write(self.groups_path, self.groups)
        return g

    def update_group(self, gid, raw, known_bulbs):
        for i, g in enumerate(self.groups):
            if g["id"] == gid:
                merged = {**g, **{k: v for k, v in raw.items() if v is not None}}
                self.groups[i] = self.clean_group(merged, known_bulbs, gid)
                self._write(self.groups_path, self.groups)
                return self.groups[i]
        raise KeyError(gid)

    def delete_group(self, gid):
        before = len(self.groups)
        self.groups = [g for g in self.groups if g["id"] != gid]
        if len(self.groups) == before:
            raise KeyError(gid)
        self._write(self.groups_path, self.groups)


class Conflict(Exception):
    def __init__(self, house):
        super().__init__("the house was changed on another device")
        self.house = house
