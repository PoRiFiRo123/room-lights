#!/usr/bin/env python3
"""Starts the bridge in demo mode and checks every API endpoint the apps use. Exit code 1 on any failure."""
import json
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PORT = 8097
BASE = f"http://127.0.0.1:{PORT}"
fails = []


def call(method, path, body=None, expect=200):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method,
                                 headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=15) as r:
            code, text = r.status, r.read().decode()
    except urllib.error.HTTPError as e:
        code, text = e.code, e.read().decode()
    if code != expect:
        fails.append(f"{method} {path}: HTTP {code}, wanted {expect}: {text[:200]}")
    try:
        return json.loads(text)
    except ValueError:
        return text


def check(cond, what):
    if not cond:
        fails.append(what)


proc = subprocess.Popen([sys.executable, str(ROOT / "bridge.py"), "--demo", "--port", str(PORT)],
                        stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
try:
    for _ in range(60):
        try:
            urllib.request.urlopen(BASE + "/api/status", timeout=1)
            break
        except OSError:
            time.sleep(0.25)
    st = call("GET", "/api/status")
    check(st.get("server", 0) >= 2, "status: server version")
    check(len(st.get("bulbs", [])) == 6, "status: 6 demo bulbs")
    check(len(st.get("groups", [])) == 2, "status: 2 demo groups")
    page = call("GET", "/")
    check(isinstance(page, str) and "<html" in page.lower(), "index page")
    for asset in ("/static/js/app.js", "/static/js/geometry.js", "/static/css/app.css", "/sw.js",
                  "/static/manifest.json"):
        call("GET", asset)

    house = call("GET", "/api/house")
    check(len(house["floors"]) == 2 and len(house["fixtures"]) == 6, "house: sample")
    rev = house["rev"]
    house["floors"][0]["spaces"].append({"id": "garage", "name": "Garage", "kind": "room",
                                         "x": -3, "y": 0, "w": 3, "d": 4.2, "openings": []})
    saved = call("PUT", "/api/house", {"base_rev": rev, "house": house})
    check(saved.get("rev") == rev + 1, "house: saved with new rev")
    call("PUT", "/api/house", {"base_rev": rev, "house": house}, expect=409)
    call("PUT", "/api/house", {"house": {"floors": []}}, expect=400)
    bad = json.loads(json.dumps(saved))
    bad["floors"][0]["spaces"][0]["w"] = "wide"
    call("PUT", "/api/house", {"house": bad}, expect=400)

    r = call("POST", "/api/control", {"target": {"kind": "group", "id": "g_bed"},
                                      "cmd": {"state": "ON", "color": {"r": 10, "g": 200, "b": 90}}})
    check(sorted(r.get("updated", [])) == ["bedroom_ceiling", "bedside"], "control: group")
    on = {b["id"]: b["state"] for b in r["bulbs"]}
    check(on["bedside"]["color"] == {"r": 10, "g": 200, "b": 90}, "control: group colour reached both bulbs")
    r = call("POST", "/api/control", {"target": {"kind": "space", "id": "living"}, "cmd": {"state": "OFF"}})
    check(sorted(r["updated"]) == ["living_ceiling", "living_lamp"], "control: space")
    r = call("POST", "/api/control", {"target": {"kind": "floor", "id": "f2"}, "cmd": {"brightness": 40}})
    check(len(r["updated"]) == 3, "control: floor")
    r = call("POST", "/api/control", {"target": {"kind": "all"}, "cmd": {"effect": "music", "state": "ON"}})
    check(len(r["updated"]) == 6, "control: all")
    call("POST", "/api/control", {"target": {"kind": "moon"}, "cmd": {}}, expect=400)

    check(isinstance(st.get("scenes"), list) and len(st["scenes"]) >= 8, "status: scene list")
    check(any(x["name"] == "Party" for x in st.get("scenes", [])), "status: a known scene")
    r = call("POST", "/api/control", {"target": {"kind": "bulb", "id": "desk"}, "cmd": {"state": "ON", "effect": "Party"}})
    check({b["id"]: b["state"] for b in r["bulbs"]}["desk"]["effect"] == "Party", "control: scene set")
    call("POST", "/api/control", {"target": {"kind": "bulb", "id": "desk"}, "cmd": {"effect": "NotAScene"}}, expect=200)

    g = call("POST", "/api/groups", {"name": "Pair", "bulbs": ["desk", "kitchen", "ghost"]})
    check(g.get("bulbs") == ["desk", "kitchen"], "groups: unknown bulbs dropped")
    g2 = call("PATCH", f"/api/groups/{g['id']}", {"name": "Desk + kitchen", "bulbs": ["desk"]})
    check(g2.get("name") == "Desk + kitchen" and g2["bulbs"] == ["desk"], "groups: edit")
    call("POST", "/api/groups", {"name": "Empty", "bulbs": []}, expect=400)
    call("DELETE", f"/api/groups/{g['id']}")
    call("DELETE", "/api/groups/nope", expect=404)

    sched = call("GET", "/api/schedules")
    check(isinstance(sched.get("schedules"), list) and "away" in sched, "schedules: list shape")
    s1 = call("POST", "/api/schedules", {"name": "Night off", "target": {"kind": "all"},
                                         "time": "23:30", "days": [0, 1, 2, 3, 4],
                                         "action": {"state": "OFF"}})
    check(s1.get("id") and s1["time"] == "23:30" and s1["days"] == [0, 1, 2, 3, 4], "schedules: created")
    s2 = call("PATCH", f"/api/schedules/{s1['id']}", {"enabled": False, "time": "22:00"})
    check(s2["enabled"] is False and s2["time"] == "22:00", "schedules: edited")
    call("POST", "/api/schedules", {"name": "bad", "target": {"kind": "all"}, "time": "25:99",
                                    "action": {"state": "OFF"}}, expect=400)
    call("POST", "/api/schedules", {"name": "empty action", "target": {"kind": "all"},
                                    "time": "08:00", "action": {}}, expect=400)
    check(any(x["id"] == s1["id"] for x in call("GET", "/api/status")["schedules"]), "status: lists schedules")
    aw = call("PUT", "/api/away", {"enabled": True, "start": "18:30", "end": "23:00",
                                   "target": {"kind": "all"}})
    check(aw["enabled"] is True and aw["start"] == "18:30", "away: set")
    call("DELETE", f"/api/schedules/{s1['id']}")
    call("DELETE", "/api/schedules/nope", expect=404)

    wl = call("GET", "/api/wiz-local")
    check("key" in wl and isinstance(wl.get("bulbs"), list), "wiz-local: shape")

    sc = call("POST", "/api/scan", {})
    check(len(sc.get("devices", [])) == 3, "scan: demo devices")
    call("POST", "/api/identify", {"address": "DE:AD:BE:EF:00:01"})
    nb = call("POST", "/api/bulbs", {"address": "DE:AD:BE:EF:00:01", "name": "Porch", "space": "hall"})
    check(nb.get("room") == "Hall", "add bulb: placed in a room")
    call("POST", "/api/bulbs", {"address": "DE:AD:BE:EF:00:01", "name": "Again"}, expect=400)
    call("PATCH", f"/api/bulbs/{nb['id']}", {"name": "Porch light"})
    call("POST", f"/api/bulbs/{nb['id']}/identify")
    call("DELETE", f"/api/bulbs/{nb['id']}")
    house = call("GET", "/api/house")
    check(all(x["bulb"] != nb["id"] for x in house["fixtures"]), "delete bulb: fixture released")

    # Google bulbs (demo: the link pretends, and the bridge log shows the sentences)
    g = call("GET", "/api/google")
    check(g.get("linked") is True and g.get("demo") is True, "google: demo link")
    check(call("GET", "/api/status")["google"]["linked"] is True, "status: google link")
    gb = call("POST", "/api/bulbs", {"google_name": "Crompton bulb", "name": "Crompton", "space": "hall"})
    check(gb.get("driver") == "google" and gb.get("effects") is False, "google bulb: added")
    call("POST", "/api/bulbs", {"google_name": "Crompton bulb"}, expect=400)
    r = call("POST", "/api/control", {"target": {"kind": "bulb", "id": gb["id"]},
                                      "cmd": {"state": "ON", "effect": "Ocean"}})
    st = next(x for x in r["bulbs"] if x["id"] == gb["id"])["state"]
    check(st["state"] == "ON" and st["effect"] == "none", "google bulb: scenes ignored, on works")
    call("DELETE", f"/api/bulbs/{gb['id']}")
finally:
    proc.terminate()
    out = proc.communicate(timeout=10)[0]

if fails:
    print("FAILED:\n  " + "\n  ".join(fails))
    print("\n--- bridge log ---\n" + out[-3000:])
    sys.exit(1)
print("server smoke test: all good")
