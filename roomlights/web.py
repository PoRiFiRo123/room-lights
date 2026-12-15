"""The Room Lights API and web app, served by bridge.py on port 8090.

The web app (web/), the Android app and the iPhone app all use this API. Sign-in:
  - nothing on your home Wi-Fi (web.token empty),
  - web.token set: the web app opens once as /?token=..., the phone apps send "Authorization: Bearer <token>",
  - behind Cloudflare Access (lights.nishitrk.tech): Access signs people in before anything reaches the Pi;
    the phone apps keep the CF_Authorization cookie, like the Frame app.
"""
import asyncio
import json
import logging
import secrets
from pathlib import Path

from aiohttp import web

from . import google as google_mod
from . import scenes as scene_mod
from . import wiz as wiz_mod
from .drivers import MockDriver, make_driver
from .house import Conflict, Invalid
from .profile import Profile
from .schedules import Invalid as SchedInvalid

log = logging.getLogger("roomlights.web")
DEMO_PREFIX = "DE:AD:BE:EF:00:"
# Bump when an app needs something new from the Pi; apps hide features a Pi too old to have.
# 3: /api/status lists the WiZ scenes.  4: schedules and away mode.  5: /api/wiz-local (direct LAN control).
# 6: Google bulbs (/api/google, "google" in /api/status, POST /api/bulbs with a "google_name").
SERVER_VERSION = 6
ROOT = Path(__file__).resolve().parents[1]


def _json(data, status=200):
    return web.json_response(data, status=status, dumps=lambda d: json.dumps(d))


def _err(msg, status=400):
    return _json({"error": msg}, status)


async def _body(request):
    try:
        data = await request.json()
    except (ValueError, UnicodeDecodeError):
        raise web.HTTPBadRequest(text=json.dumps({"error": "send JSON"}), content_type="application/json")
    if not isinstance(data, dict):
        raise web.HTTPBadRequest(text=json.dumps({"error": "send a JSON object"}), content_type="application/json")
    return data


class WebApp:
    def __init__(self, bridge, cfg, static_dir):
        self.bridge = bridge
        self.cfg = cfg
        self.static = Path(static_dir)
        self.token = str(cfg.get("token") or "")
        self.scan_lock = asyncio.Lock()
        self.wiz_seen = {}  # MAC -> {"ip", "module", "rssi"} from the last scan
        self.app = web.Application(middlewares=[self.errors, self.auth], client_max_size=2 * 1024 * 1024)
        r = self.app.router
        r.add_get("/", self.index)
        r.add_get("/api/status", self.status)
        r.add_get("/api/house", self.get_house)
        r.add_put("/api/house", self.put_house)
        r.add_post("/api/control", self.control)
        r.add_post("/api/bulbs/{id}/set", self.set_bulb)
        r.add_post("/api/rooms/set", self.set_room)
        r.add_post("/api/scan", self.scan)
        r.add_post("/api/identify", self.identify_candidate)
        r.add_post("/api/bulbs", self.add_bulb)
        r.add_patch("/api/bulbs/{id}", self.edit_bulb)
        r.add_delete("/api/bulbs/{id}", self.delete_bulb)
        r.add_post("/api/bulbs/{id}/identify", self.identify_bulb)
        r.add_get("/api/groups", self.list_groups)
        r.add_post("/api/groups", self.add_group)
        r.add_patch("/api/groups/{id}", self.edit_group)
        r.add_delete("/api/groups/{id}", self.delete_group)
        r.add_get("/api/schedules", self.list_schedules)
        r.add_post("/api/schedules", self.add_schedule)
        r.add_patch("/api/schedules/{id}", self.edit_schedule)
        r.add_delete("/api/schedules/{id}", self.delete_schedule)
        r.add_put("/api/away", self.set_away)
        r.add_get("/api/wiz-local", self.wiz_local)
        r.add_get("/api/google", self.get_google)
        r.add_put("/api/google", self.put_google)
        r.add_delete("/api/google", self.delete_google)
        r.add_get("/sw.js", self.service_worker)
        r.add_static("/static", self.static)

    # --- plumbing ---------------------------------------------------------
    @web.middleware
    async def errors(self, request, handler):
        try:
            return await handler(request)
        except web.HTTPException:
            raise
        except (Invalid, SchedInvalid) as e:
            return _err(str(e))
        except Exception as e:  # noqa: BLE001
            log.exception("API error")
            return _err(f"Frame hit an error: {e}", 500)  # never 502/504: Cloudflare would hide the reason

    @web.middleware
    async def auth(self, request, handler):
        if not self.token:
            return await handler(request)
        bearer = request.headers.get("Authorization", "")
        if bearer.startswith("Bearer ") and secrets.compare_digest(bearer[7:].strip(), self.token):
            return await handler(request)
        if secrets.compare_digest(request.cookies.get("rl_token", ""), self.token):
            return await handler(request)
        if secrets.compare_digest(request.query.get("token", ""), self.token):
            resp = web.HTTPFound("/")
            resp.set_cookie("rl_token", self.token, max_age=60 * 60 * 24 * 365, httponly=True, samesite="Lax")
            raise resp
        if request.path.startswith("/api/"):
            return _err("Wrong or missing token. Add it in Settings.", 401)
        return web.Response(status=401, text="Open this page once as /?token=YOUR_TOKEN")

    async def index(self, _request):
        return web.FileResponse(self.static / "index.html", headers={"Cache-Control": "no-cache"})

    async def service_worker(self, _request):
        return web.FileResponse(self.static / "sw.js", headers={"Cache-Control": "no-cache",
                                                                "Content-Type": "text/javascript"})

    def default_profile(self):
        p = ROOT / self.bridge.defaults.get("profile", "profiles/crompton-immensa.yaml")
        return Profile.load(p) if p.exists() else None

    def _bulbs(self):
        return [b.to_api() for b in self.bridge.bulbs.values()]

    # --- state ------------------------------------------------------------
    async def status(self, request):
        b = self.bridge
        profile = self.default_profile()
        return _json({"server": SERVER_VERSION,
                      "bulbs": self._bulbs(),
                      "scenes": scene_mod.api(),
                      "groups": b.house.groups,
                      "schedules": b.sched.schedules,
                      "away": b.sched.away,
                      "google": google_mod.LINK.api(),
                      "house_rev": b.house.house["rev"],
                      "default_driver": b.defaults.get("driver", "mock"),
                      "profile_ready": bool(profile and not profile.missing()),
                      "demo_scan": bool(self.cfg.get("demo_scan")),
                      "demo": bool(self.cfg.get("demo")),
                      "who": request.headers.get("Cf-Access-Authenticated-User-Email")})

    async def get_house(self, _request):
        return _json(self.bridge.house.house)

    async def put_house(self, request):
        body = await _body(request)
        raw = body.get("house") if isinstance(body.get("house"), dict) else body
        try:
            house = self.bridge.house.save_house(raw, body.get("base_rev"))
        except Conflict as c:
            return _json({"error": str(c), "house": c.house}, 409)
        return _json(house)

    # --- control ----------------------------------------------------------
    async def control(self, request):
        body = await _body(request)
        target = body.get("target") or {}
        cmd = body.get("cmd")
        if not isinstance(cmd, dict):
            return _err("cmd missing")
        try:
            ids = self.bridge.control(target.get("kind", "all"), target.get("id"), cmd)
        except ValueError as e:
            return _err(str(e))
        return _json({"updated": ids, "bulbs": self._bulbs()})

    async def set_bulb(self, request):
        bulb = self.bridge.bulbs.get(request.match_info["id"])
        if not bulb:
            return _err("no such bulb", 404)
        bulb.command(await _body(request))
        return _json(bulb.to_api())

    async def set_room(self, request):  # 1.x web app
        body = await _body(request)
        n = self.bridge.command_many(body.get("cmd") or {}, room=body.get("room"))
        return _json({"updated": n})

    # --- groups -----------------------------------------------------------
    async def list_groups(self, _request):
        return _json(self.bridge.house.groups)

    async def add_group(self, request):
        return _json(self.bridge.house.add_group(await _body(request), set(self.bridge.bulbs)))

    async def edit_group(self, request):
        try:
            g = self.bridge.house.update_group(request.match_info["id"], await _body(request),
                                               set(self.bridge.bulbs))
        except KeyError:
            return _err("no such group", 404)
        return _json(g)

    async def delete_group(self, request):
        try:
            self.bridge.house.delete_group(request.match_info["id"])
        except KeyError:
            return _err("no such group", 404)
        return _json({"ok": True})

    # --- schedules & away mode --------------------------------------------
    async def list_schedules(self, _request):
        return _json({"schedules": self.bridge.sched.schedules, "away": self.bridge.sched.away})

    async def add_schedule(self, request):
        return _json(self.bridge.sched.add(await _body(request)))

    async def edit_schedule(self, request):
        try:
            return _json(self.bridge.sched.update(request.match_info["id"], await _body(request)))
        except KeyError:
            return _err("no such schedule", 404)

    async def delete_schedule(self, request):
        try:
            self.bridge.sched.delete(request.match_info["id"])
        except KeyError:
            return _err("no such schedule", 404)
        return _json({"ok": True})

    async def set_away(self, request):
        return _json(self.bridge.sched.set_away(await _body(request)))

    # --- Google bulbs (through Home Assistant's Google Assistant SDK) ----------
    async def get_google(self, _request):
        link = google_mod.LINK
        if link.linked and link.ok is None:
            await link.check()
        return _json(link.api())

    async def put_google(self, request):
        body = await _body(request)
        link = google_mod.LINK
        token = (body.get("token") or "").strip()
        if not token and not link.token and not link.demo:
            return _err("Paste a long-lived access token from Home Assistant (your profile > Security).")
        link.save(body.get("url") or google_mod.DEFAULT_URL, token)
        await link.check()
        for b in self.bridge.bulbs.values():   # Google bulbs waiting for the link connect now
            b.wake.set()
        return _json(link.api())

    async def delete_google(self, _request):
        google_mod.LINK.forget()
        return _json(google_mod.LINK.api())

    async def wiz_local(self, _request):
        """Lets the native apps control WiZ bulbs directly on the home Wi-Fi: the home signing key and
        each WiZ bulb's current LAN address. Behind the same auth as everything else. The apps try this
        path first at home and fall back to Frame when the bulb can't be reached directly."""
        bulbs = []
        for b in self.bridge.bulbs.values():
            d = b.driver
            if isinstance(d, wiz_mod.WizDriver) and d.host:
                bulbs.append({"id": b.id, "mac": d.mac, "ip": d.host, "port": d.port})
        return _json({"key": wiz_mod.signing_key_hex(), "bulbs": bulbs})

    # --- adding bulbs -----------------------------------------------------
    async def scan(self, request):
        body = await request.json() if request.can_read_body else {}
        show_all = bool(body.get("show_all"))
        known = {(x.cfg.get("address") or "").upper() for x in self.bridge.bulbs.values()}
        profile = self.default_profile()
        devices, error = [], None
        async with self.scan_lock:
            if self.cfg.get("demo"):
                await asyncio.sleep(1.2)
            else:
                wiz_task = asyncio.create_task(self._scan_wiz())
                try:
                    from bleak import BleakScanner
                    found = await BleakScanner.discover(timeout=float(self.cfg.get("scan_seconds", 6)),
                                                        return_adv=True)
                    for dev, adv in found.values():
                        name = adv.local_name or dev.name or ""
                        likely = bool(profile and profile.can_match and profile.matches(
                            name, list(adv.manufacturer_data), list(adv.service_uuids)))
                        devices.append({"address": dev.address, "name": name, "rssi": adv.rssi,
                                        "likely": likely})
                except Exception as e:  # noqa: BLE001
                    log.warning("Bluetooth scan failed: %s", e)
                    error = (f"Bluetooth isn't working on Frame right now ({e}). "
                             "Check: sudo systemctl status bluetooth")
                wiz = await wiz_task
                if wiz:
                    error = None  # Wi-Fi bulbs don't need Bluetooth
                devices = wiz + devices  # Wi-Fi bulbs first: they're the ones that work today
        if self.cfg.get("demo_scan"):
            for i in range(1, 4):
                devices.append({"address": f"{DEMO_PREFIX}{i:02X}", "name": f"Immensa demo {i}",
                                "rssi": -40 - i * 7, "likely": True, "demo": True})
        devices = [d for d in devices if d["address"].upper() not in known]
        matching = bool(profile and profile.can_match)
        if not show_all:
            # Bluetooth bulbs need a filled-in profile; until then only Wi-Fi (and demo) bulbs can be added
            ble_usable = self.bridge.defaults.get("driver", "mock") != "mock"
            devices = [d for d in devices if d.get("kind") == "wifi" or d.get("demo")
                       or (ble_usable and (d["likely"] or (not matching and d["name"])))]
        devices.sort(key=lambda d: (not d["likely"], -(d["rssi"] or -999)))
        return _json({"devices": devices[:40], "error": error, "matching": matching})

    async def _scan_wiz(self):
        try:
            found = await wiz_mod.discover(target=self.cfg.get("wiz_broadcast", "255.255.255.255"),
                                           port=int(self.cfg.get("wiz_port", wiz_mod.PORT)))
        except Exception as e:  # noqa: BLE001
            log.warning("WiZ scan failed: %s", e)
            return []
        self.wiz_seen.update(found)
        return [{"address": mac, "name": f"{wiz_mod.module_name(i['module'])} · {i['ip']}",
                 "rssi": i.get("rssi"), "likely": True, "kind": "wifi"} for mac, i in found.items()]

    def _driver_for(self, address):
        if address.startswith(google_mod.PREFIX):
            return "google"
        if address.upper().startswith(DEMO_PREFIX) or self.cfg.get("demo"):
            return "mock"
        if wiz_mod.norm_mac(address) in self.wiz_seen:
            return "wiz"
        return self.bridge.defaults.get("driver", "mock")

    def _wiz_extra(self, address):
        info = self.wiz_seen.get(wiz_mod.norm_mac(address))
        if not info:
            return {}
        out = {"host": info["ip"], "manufacturer": "Philips", "model": wiz_mod.module_name(info["module"])}
        if self.cfg.get("wiz_port"):
            out["port"] = int(self.cfg["wiz_port"])
        if self.cfg.get("wiz_broadcast"):
            out["broadcast"] = self.cfg["wiz_broadcast"]
        return out

    async def identify_candidate(self, request):
        address = (await _body(request)).get("address", "")
        if not address:
            return _err("address missing")
        kind = self._driver_for(address)
        cfg = {"id": "probe", "address": address, "driver": kind,
               "profile": self.bridge.defaults.get("profile", "profiles/crompton-immensa.yaml"),
               **self._wiz_extra(address)}
        try:
            drv = MockDriver(cfg) if kind == "mock" else make_driver(cfg, ROOT)
            if not await drv.connect():
                return _err("Couldn't reach that bulb. Is it powered and on the home Wi-Fi?" if kind == "wiz"
                            else "Couldn't reach that bulb. Move closer and close the MyCrompton app.")
            for _ in range(3):
                await drv.power(False)
                await asyncio.sleep(0.4)
                await drv.power(True)
                await asyncio.sleep(0.4)
            await drv.disconnect()
        except ValueError as e:  # profile not filled in yet
            return _err(f"Can't blink a real bulb yet: {e}")
        return _json({"ok": True, "mock": kind == "mock"})

    async def add_bulb(self, request):
        body = await _body(request)
        address = (body.get("address") or "").strip()
        gname = (body.get("google_name") or "").strip()
        if gname:   # a Google bulb: no address, just its name in Google Home
            address = google_mod.PREFIX + gname
        if not address:
            return _err("address missing")
        try:
            kind = self._driver_for(address)
            extra = self._wiz_extra(address)
            if kind == "google":
                extra = {"google_name": address[len(google_mod.PREFIX):], "manufacturer": "Google Home",
                         "model": "via Google Assistant"}
            bulb = self.bridge.add_bulb(wiz_mod.norm_mac(address) if kind == "wiz" else address,
                                        body.get("name") or gname or "Bulb", body.get("room") or "",
                                        driver=kind, extra=extra)
        except ValueError as e:
            return _err(str(e))
        space_id = body.get("space")
        if space_id:  # hang it from that room's ceiling; move it in Build
            house = json.loads(json.dumps(self.bridge.house.house))
            if any(s["id"] == space_id for f in house["floors"] for s in f["spaces"]):
                house["fixtures"].append({"bulb": bulb.id, "space": space_id, "wall": "c"})
                self.bridge.house.save_house(house)
        return _json(bulb.to_api())

    async def edit_bulb(self, request):
        bid = request.match_info["id"]
        if bid not in self.bridge.bulbs:
            return _err("no such bulb", 404)
        body = await _body(request)
        return _json(self.bridge.update_bulb(bid, name=body.get("name"), room=body.get("room")).to_api())

    async def delete_bulb(self, request):
        bid = request.match_info["id"]
        if bid not in self.bridge.bulbs:
            return _err("no such bulb", 404)
        await self.bridge.remove_bulb(bid)
        return _json({"ok": True})

    async def identify_bulb(self, request):
        bulb = self.bridge.bulbs.get(request.match_info["id"])
        if not bulb:
            return _err("no such bulb", 404)
        try:
            await bulb.identify()
        except Exception as e:  # noqa: BLE001
            return _err(str(e))
        return _json({"ok": True})


async def start_web(bridge, cfg, static_dir):
    app = WebApp(bridge, cfg, static_dir)
    runner = web.AppRunner(app.app, access_log=None)
    await runner.setup()
    host = cfg.get("host", "0.0.0.0")
    port = int(cfg.get("port", 8090))
    log.info("opening port %d", port)
    await web.TCPSite(runner, host, port).start()
    log.info("web app on http://%s:%d", host if host != "0.0.0.0" else "<frame-ip>", port)
    return runner
