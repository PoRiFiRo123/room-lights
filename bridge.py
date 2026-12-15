#!/usr/bin/env python3
"""Room Lights bridge: Bluetooth bulbs  <->  MQTT  <->  Home Assistant.

Each bulb in config.yaml appears in Home Assistant as a light with on/off,
brightness, colour, white temperature and a "music" effect. Runs on Frame.

    .venv/bin/python bridge.py                 # uses config.yaml
    .venv/bin/python bridge.py -c other.yaml -v
"""
import argparse
import asyncio
import json
import logging
import os
import random
import signal
import socket
import time
from pathlib import Path

import paho.mqtt.client as mqtt
import yaml

from roomlights import house as house_mod
from roomlights import scenes as scene_mod
from roomlights import schedules as sched_mod
from roomlights import store
from roomlights.audio import Analyzer
from roomlights.colors import MAX_K, MIN_K, clamp, scale_rgb
from roomlights.drivers import make_driver

log = logging.getLogger("roomlights")
HERE = Path(__file__).resolve().parent
# "none", audio-reactive "music", then the WiZ dynamic scenes (roomlights/scenes.py).
EFFECTS = ["none", "music"] + scene_mod.names()


class Bulb:
    def __init__(self, bridge, cfg):
        self.bridge = bridge
        self.cfg = cfg
        self.id = cfg["id"]
        self.driver = make_driver(cfg, HERE)
        self.topic = f"{bridge.base}/{self.id}"
        # Desired state, in Home Assistant's terms.
        self.state = {"state": "OFF", "brightness": 255, "color_mode": "color_temp",
                      "color": {"r": 255, "g": 255, "b": 255}, "color_temp": 4000,
                      "effect": "none"}
        self.sent = {}  # what the bulb was last told, so only changes are sent
        self.have_desired = False  # nothing is sent to the bulb until someone asks for something
        self.restored = False
        self.wake = asyncio.Event()
        self.music_task = None

    @property
    def name(self):
        return self.cfg.get("name", self.id)

    @property
    def room(self):
        _floor, space = self.bridge.house.space_of_bulb(self.id)
        return space["name"] if space else (self.cfg.get("room") or "Not placed")

    @property
    def hue_offset(self):
        order = list(self.bridge.bulbs)
        idx = order.index(self.id) if self.id in order else 0
        return idx * float(self.bridge.music_cfg.get("hue_spread", 0.0))

    def to_api(self):
        return {"id": self.id, "name": self.name, "room": self.room,
                "address": self.cfg.get("address"), "driver": self.cfg.get("driver", "mock"),
                "effects": self.driver.supports_effects,   # false: no scenes or music (Google bulbs)
                "connected": self.driver.connected, "state": self.state_payload()}

    async def identify(self):
        """Blink so you can see which bulb this is, then go back to the normal state."""
        d = self.driver
        for _ in range(25):  # a bulb added a moment ago may still be connecting
            if d.connected:
                break
            await asyncio.sleep(0.2)
        if not d.connected:
            raise RuntimeError("That bulb isn't connected. Is it powered and in range of Frame?")
        await self.stop_music()
        for _ in range(3):
            await d.power(False)
            await asyncio.sleep(0.4)
            await d.power(True)
            await asyncio.sleep(0.4)
        self.sent = {"on": True}
        self.wake.set()

    # --- Home Assistant ---------------------------------------------------
    def discovery(self):
        return {
            "name": None,
            "unique_id": f"roomlights_{self.id}",
            "schema": "json",
            "command_topic": f"{self.topic}/set",
            "state_topic": f"{self.topic}/state",
            "availability": [{"topic": self.bridge.status_topic},
                             {"topic": f"{self.topic}/availability"}],
            "availability_mode": "all",
            "brightness": True,
            "supported_color_modes": ["rgb", "color_temp"],
            "color_temp_kelvin": True,
            "min_kelvin": MIN_K,
            "max_kelvin": MAX_K,
            **({"effect": True, "effect_list": EFFECTS} if self.driver.supports_effects else {}),
            "device": {"identifiers": [f"roomlights_{self.id}"], "name": self.name,
                       "manufacturer": self.cfg.get("manufacturer", "Crompton"),
                       "model": self.cfg.get("model", "Immensa 9W Bluetooth (via Frame)")},
        }

    def state_payload(self):
        s = self.state
        out = {"state": s["state"], "brightness": s["brightness"],
               "color_mode": s["color_mode"], "effect": s["effect"]}
        if s["color_mode"] == "rgb":
            out["color"] = s["color"]
        else:
            out["color_temp"] = s["color_temp"]
        return out

    def publish_state(self):
        self.bridge.publish(f"{self.topic}/state", json.dumps(self.state_payload()), retain=True)

    def restore(self, saved):
        """Take the last state Home Assistant saw (retained in MQTT) after a restart."""
        if self.restored or self.have_desired:
            return
        self.restored = True
        for k in ("state", "brightness", "color_mode", "color", "color_temp", "effect"):
            if k in saved:
                self.state[k] = saved[k]
        log.info("[%s] restored last state: %s", self.id, self.state["state"])

    # --- commands ---------------------------------------------------------
    def command(self, cmd):
        self.have_desired = True
        s = self.state
        if "state" in cmd:
            s["state"] = "ON" if str(cmd["state"]).upper() == "ON" else "OFF"
        if "brightness" in cmd:
            s["brightness"] = int(clamp(int(cmd["brightness"]), 1, 255))
        if isinstance(cmd.get("color"), dict) and all(k in cmd["color"] for k in "rgb"):
            s["color"] = {k: int(clamp(int(cmd["color"][k]), 0, 255)) for k in "rgb"}
            s["color_mode"] = "rgb"
        if "color_temp" in cmd:
            s["color_temp"] = int(clamp(int(cmd["color_temp"]), MIN_K, MAX_K))
            s["color_mode"] = "color_temp"
        if cmd.get("effect") in EFFECTS and (cmd["effect"] == "none" or self.driver.supports_effects):
            s["effect"] = cmd["effect"]
        elif "color" in cmd or "color_temp" in cmd:
            s["effect"] = "none"  # picking a colour ends music mode
        self.publish_state()
        self.wake.set()

    # --- worker -----------------------------------------------------------
    async def run(self):
        d = self.driver
        while True:
            if not d.connected:
                self.bridge.publish(f"{self.topic}/availability", "offline", retain=True)
                try:
                    ok = await d.connect()
                except Exception as e:  # noqa: BLE001
                    log.warning("[%s] connect failed: %s", self.id, e)
                    ok = False
                if not ok:
                    await asyncio.sleep(10)
                    continue
                self.sent = {}
                self.bridge.publish(f"{self.topic}/availability", "online", retain=True)
                if self.have_desired:
                    self.wake.set()  # re-apply after a reconnect
            try:
                await asyncio.wait_for(self.wake.wait(), timeout=5)
            except asyncio.TimeoutError:
                continue
            self.wake.clear()
            try:
                await self.sync()
            except Exception as e:  # noqa: BLE001
                log.warning("[%s] write failed: %s", self.id, e)
                self.sent = {}

    async def sync(self):
        d, s = self.driver, self.state
        on = s["state"] == "ON"
        if self.sent.get("on") != on:
            await d.power(on)
            self.sent["on"] = on
        if not on or s["effect"] != "music":
            await self.stop_music()
        if not on:
            return
        pct = max(1, round(s["brightness"] * 100 / 255))
        if s["effect"] == "music":
            if self.music_task is None:
                if d.has_brightness:
                    await d.brightness(100)
                self.music_task = asyncio.create_task(self.music_loop())
            return
        sc = scene_mod.by_name(s["effect"])
        if sc:
            if self.sent.get("scene") != sc.name:
                await d.scene(sc.scene_id, sc.rgb, pct)
                self.sent = {"on": True, "scene": sc.name, "scene_bri": pct}
            elif d.has_brightness and self.sent.get("scene_bri") != pct:
                await d.brightness(pct)  # dim the running scene without restarting it
                self.sent["scene_bri"] = pct
            return
        self.sent.pop("scene", None)  # left scene mode: a later scene must be re-sent
        self.sent.pop("scene_bri", None)
        if s["color_mode"] == "rgb":
            rgb = (s["color"]["r"], s["color"]["g"], s["color"]["b"])
            if d.has_brightness:
                if self.sent.get("color") != ("rgb", rgb):
                    await d.rgb(*rgb)
                    self.sent["color"] = ("rgb", rgb)
                if self.sent.get("bri") != pct:
                    await d.brightness(pct)
                    self.sent["bri"] = pct
            else:
                target = ("rgb", scale_rgb(rgb, pct))
                if self.sent.get("color") != target:
                    await d.rgb(*target[1])
                    self.sent["color"] = target
        else:
            target = ("white", s["color_temp"], pct)
            if self.sent.get("color") != target:
                await d.white(s["color_temp"], pct)
                self.sent["color"] = target
                self.sent["bri"] = pct

    async def music_loop(self):
        d = self.driver
        analyzer = self.bridge.analyzer()
        period = 1.0 / float(self.bridge.music_cfg.get("fps", 15))
        d.quiet = True
        log.info("[%s] music mode on", self.id)
        try:
            while True:
                if d.connected:
                    pct = max(1, round(self.state["brightness"] * 100 / 255))
                    try:
                        await d.rgb(*analyzer.color(self.hue_offset, pct))
                    except Exception as e:  # noqa: BLE001
                        log.debug("[%s] music write failed: %s", self.id, e)
                await asyncio.sleep(period)
        finally:
            d.quiet = False

    async def stop_music(self):
        if self.music_task:
            self.music_task.cancel()
            try:
                await self.music_task
            except asyncio.CancelledError:
                pass
            self.music_task = None
            self.sent.pop("color", None)
            self.sent.pop("bri", None)
            log.info("[%s] music mode off", self.id)


class Bridge:
    def __init__(self, cfg):
        m = cfg.get("mqtt", {}) or {}
        self.cfg = cfg
        self.base = m.get("base_topic", "roomlights")
        self.discovery_prefix = m.get("discovery_prefix", "homeassistant")
        self.status_topic = f"{self.base}/bridge/status"
        self.music_cfg = cfg.get("music", {}) or {}
        self.mqtt_cfg = m
        self.mqtt_enabled = m.get("enabled", True)
        self.defaults = cfg.get("defaults", {}) or {}
        self.data_dir = Path(cfg.get("data_dir") or HERE / "data")
        if not self.data_dir.is_absolute():
            self.data_dir = HERE / self.data_dir
        self.data_dir.mkdir(parents=True, exist_ok=True)
        self.store_path = self.data_dir / "bulbs.yaml"
        legacy_path = HERE / "bulbs.yaml"  # before 2.0 the list sat next to bridge.py
        if not self.store_path.exists() and legacy_path.exists():
            legacy_path.replace(self.store_path)
        self.house = house_mod.Store(self.data_dir)
        self.sched = sched_mod.Store(self.data_dir)
        self._away_on = False     # whether away mode is currently driving the lights
        self._away_next = 0.0     # next time away mode reshuffles which bulbs are on
        from roomlights import wiz as wiz_mod
        wiz_mod.load_key(self.data_dir)  # WiZ firmware that wants signed commands (wiz_key.py)
        from roomlights import google as google_mod
        google_mod.LINK.load(self.data_dir)   # Google bulbs: Home Assistant address + token
        google_mod.LINK.demo = bool((cfg.get("web") or {}).get("demo"))
        self._analyzer = None
        self.loop = None
        self.client = None
        self.bulbs = {}
        self.tasks = {}
        for bcfg in store.load(self.store_path, legacy=cfg.get("bulbs")):
            try:
                self.bulbs[bcfg["id"]] = Bulb(self, bcfg)
            except Exception as e:  # noqa: BLE001
                log.error("skipping bulb %s: %s", bcfg.get("id"), e)

    def analyzer(self):
        if self._analyzer is None:
            mc = self.music_cfg
            self._analyzer = Analyzer(device=mc.get("device"),
                                      sensitivity=float(mc.get("sensitivity", 1.0)))
            self._analyzer.start()
        return self._analyzer

    # --- adding and removing bulbs (used by the web app) ------------------
    def new_bulb_cfg(self, address, name, room, driver=None, extra=None):
        cfg = {"id": store.make_id(name, address, self.bulbs), "name": name.strip() or "Bulb",
               "room": room.strip(), "address": address,
               "driver": driver or self.defaults.get("driver", "mock"), **(extra or {})}
        if cfg["driver"] == "template":
            cfg["profile"] = self.defaults.get("profile", "profiles/crompton-immensa.yaml")
        return cfg

    def add_bulb(self, address, name, room, driver=None, extra=None):
        if any(b.cfg.get("address", "").upper() == address.upper() for b in self.bulbs.values()):
            raise ValueError("that bulb is already added")
        bulb = Bulb(self, self.new_bulb_cfg(address, name, room, driver, extra))
        self.bulbs[bulb.id] = bulb
        self.save()
        self._start(bulb)
        self.announce_bulb(bulb)
        log.info("[%s] added (%s)", bulb.id, address)
        return bulb

    def update_bulb(self, bulb_id, name=None, room=None):
        b = self.bulbs[bulb_id]
        if name:
            b.cfg["name"] = name.strip()
        if room:
            b.cfg["room"] = room.strip()
        self.save()
        self.announce_bulb(b)
        return b

    async def remove_bulb(self, bulb_id):
        b = self.bulbs.pop(bulb_id)
        t = self.tasks.pop(bulb_id, None)
        if t:
            t.cancel()
        await b.stop_music()
        await b.driver.disconnect()
        self.save()
        self.house.forget_bulb(bulb_id)
        # An empty retained config removes the light from Home Assistant.
        self.publish(f"{self.discovery_prefix}/light/roomlights_{bulb_id}/config", "", retain=True)
        for sub in ("state", "availability"):
            self.publish(f"{b.topic}/{sub}", "", retain=True)
        log.info("[%s] removed", bulb_id)

    def save(self):
        store.save(self.store_path, [b.cfg for b in self.bulbs.values()])

    def _start(self, bulb):
        self.tasks[bulb.id] = asyncio.create_task(bulb.run())

    # --- MQTT -------------------------------------------------------------
    def publish(self, topic, payload, retain=False):
        if self.client is not None:
            self.client.publish(topic, payload, qos=1, retain=retain)

    def announce_bulb(self, b):
        topic = f"{self.discovery_prefix}/light/roomlights_{b.id}/config"
        self.publish(topic, json.dumps(b.discovery()), retain=True)
        self.publish(f"{b.topic}/availability",
                     "online" if b.driver.connected else "offline", retain=True)

    def announce(self):
        self.publish(self.status_topic, "online", retain=True)
        for b in list(self.bulbs.values()):
            self.announce_bulb(b)

    def _on_connect(self, client, _userdata, _flags, reason_code, _props):
        if reason_code.is_failure:
            log.error("MQTT connect failed: %s", reason_code)
            return
        log.info("MQTT connected")
        client.subscribe(f"{self.base}/+/set")
        client.subscribe(f"{self.discovery_prefix}/status")
        client.subscribe(f"{self.base}/+/state")  # to restore the last state after a restart
        self.loop.call_soon_threadsafe(self.announce)
        self.loop.call_soon_threadsafe(self.loop.call_later, 2.0, self.publish_states)

    def publish_states(self):
        for b in list(self.bulbs.values()):
            b.restored = True
            b.publish_state()

    def _on_message(self, _client, _userdata, msg):
        self.loop.call_soon_threadsafe(self.handle, msg.topic, msg.payload)

    def handle(self, topic, payload):
        if topic == f"{self.discovery_prefix}/status":
            if payload == b"online":  # Home Assistant restarted
                self.announce()
                self.publish_states()
            return
        parts = topic[len(self.base) + 1:].split("/")
        bulb = self.bulbs.get(parts[0])
        if not bulb:
            return
        bulb_id = parts[0]
        if parts[-1] == "state":
            try:
                bulb.restore(json.loads(payload))
            except ValueError:
                pass
            return
        try:
            cmd = json.loads(payload)
        except ValueError:
            text = payload.decode(errors="ignore").strip().upper()
            cmd = {"state": text} if text in ("ON", "OFF") else None
        if isinstance(cmd, dict):
            log.debug("[%s] command %s", bulb_id, cmd)
            bulb.command(cmd)

    def command_many(self, cmd, room=None):
        targets = [b for b in self.bulbs.values() if room in (None, "", b.room)]
        for b in targets:
            b.command(dict(cmd))
        return len(targets)

    def target_ids(self, kind, target_id=None):
        """Bulb ids for a control target: all, bulb, group, space (a room on the plan) or floor."""
        if kind == "all":
            return list(self.bulbs)
        if kind == "bulb":
            return [target_id] if target_id in self.bulbs else []
        if kind == "group":
            for g in self.house.groups:
                if g["id"] == target_id:
                    return [b for b in g["bulbs"] if b in self.bulbs]
            return []
        if kind in ("space", "floor"):
            return [b for b in self.house.bulbs_in(kind, target_id) if b in self.bulbs]
        raise ValueError(f"unknown target {kind}")

    def control(self, kind, target_id, cmd):
        ids = self.target_ids(kind, target_id)
        for bid in ids:
            self.bulbs[bid].command(dict(cmd))
        return ids

    # --- schedules and away mode -----------------------------------------
    async def scheduler_loop(self):
        """Once a minute: fire any schedule that's due, and drive away mode."""
        fired = {}  # schedule id -> the "date HH:MM" it last fired, so it fires once per due minute
        while True:
            now = time.localtime()
            stamp = time.strftime("%Y-%m-%d %H:%M", now)
            hm = time.strftime("%H:%M", now)
            for sc in list(self.sched.schedules):
                if not sc.get("enabled") or sc.get("time") != hm:
                    continue
                days = sc.get("days") or []
                if days and now.tm_wday not in days:
                    continue
                if fired.get(sc["id"]) == stamp:
                    continue
                fired[sc["id"]] = stamp
                t = sc.get("target") or {}
                try:
                    ids = self.control(t.get("kind", "all"), t.get("id"), sc["action"])
                    log.info("schedule '%s' fired -> %d bulb(s)", sc.get("name"), len(ids))
                except Exception as e:  # noqa: BLE001
                    log.warning("schedule '%s' failed: %s", sc.get("name"), e)
            try:
                self._away_tick(hm)
            except Exception as e:  # noqa: BLE001
                log.warning("away mode: %s", e)
            await asyncio.sleep(20)

    def _away_tick(self, hm):
        a = self.sched.away
        if not a.get("enabled"):
            self._away_on = False
            return
        t = a.get("target") or {"kind": "all"}
        ids = self.target_ids(t.get("kind", "all"), t.get("id"))
        if not sched_mod.in_window(hm, a["start"], a["end"]):
            if self._away_on:  # window just ended: switch everything off once
                for bid in ids:
                    self.bulbs[bid].command({"state": "OFF"})
                self._away_on = False
            return
        self._away_on = True
        if time.time() < self._away_next or not ids:
            return
        self._away_next = time.time() + random.randint(600, 1500)  # reshuffle every 10-25 min
        lit = set(random.sample(ids, k=random.randint(1, max(1, len(ids) // 2))))
        for bid in ids:
            if bid in lit:
                self.bulbs[bid].command({"state": "ON", "color_temp": 2700,
                                         "brightness": random.randint(120, 220)})
            else:
                self.bulbs[bid].command({"state": "OFF"})

    @staticmethod
    def dump_tasks():
        """kill -USR1 <pid>: log where every task is waiting (for 'it hangs' bugs)."""
        for t in asyncio.all_tasks():
            frames = t.get_stack()
            where = " <- ".join(f"{Path(f.f_code.co_filename).name}:{f.f_lineno} {f.f_code.co_name}"
                                for f in reversed(frames)) or "(not started)"
            log.warning("task %s: %s", t.get_name(), where)

    async def run(self):
        self.loop = asyncio.get_running_loop()
        self.loop.add_signal_handler(signal.SIGUSR1, self.dump_tasks)
        log.info("starting (pid %d)", os.getpid())
        m = self.mqtt_cfg
        if self.mqtt_enabled:
            self.client = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2,
                                      client_id=f"roomlights-{socket.gethostname()}")
            if m.get("username"):
                self.client.username_pw_set(m["username"], m.get("password") or None)
            self.client.will_set(self.status_topic, "offline", qos=1, retain=True)
            self.client.on_connect = self._on_connect
            self.client.on_message = self._on_message
            self.client.reconnect_delay_set(1, 30)
            self.client.connect_async(m.get("host", "localhost"), int(m.get("port", 1883)), 30)
            self.client.loop_start()
        else:
            log.info("MQTT disabled: web app only")

        for b in list(self.bulbs.values()):
            self._start(b)
        for bid, cmd in (self.cfg.get("demo_states") or {}).items():
            if bid in self.bulbs:
                self.bulbs[bid].command(cmd)
        scheduler = asyncio.create_task(self.scheduler_loop())

        web_runner = None
        web_cfg = self.cfg.get("web", {}) or {}
        if web_cfg.get("enabled", True):
            from roomlights.web import start_web
            log.info("starting the web app on port %s", web_cfg.get("port", 8090))
            web_runner = await start_web(self, web_cfg, HERE / "web")
        else:
            log.warning("web app is OFF (web.enabled: false in config.yaml): the apps can't connect")

        stop = asyncio.Event()
        for sig in (signal.SIGINT, signal.SIGTERM):
            self.loop.add_signal_handler(sig, stop.set)
        await stop.wait()
        log.info("shutting down")
        scheduler.cancel()
        if web_runner:
            await web_runner.cleanup()
        for t in self.tasks.values():
            t.cancel()
        for b in self.bulbs.values():
            await b.stop_music()
            await b.driver.disconnect()
        if self.client is not None:
            self.client.publish(self.status_topic, "offline", qos=1, retain=True).wait_for_publish(2)
            self.client.loop_stop()
            self.client.disconnect()


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("-c", "--config", default=str(HERE / "config.yaml"))
    ap.add_argument("-v", "--verbose", action="store_true")
    ap.add_argument("--demo", action="store_true",
                    help="sample house and pretend bulbs in a temp folder, no MQTT (for trying the apps and CI)")
    ap.add_argument("--port", type=int, help="web port (overrides config)")
    args = ap.parse_args()
    logging.basicConfig(level=logging.DEBUG if args.verbose else logging.INFO,
                        format="%(asctime)s %(levelname)-7s %(message)s", datefmt="%H:%M:%S")
    logging.getLogger("bleak").setLevel(logging.WARNING)
    if args.demo:
        cfg = demo_config()
    else:
        with open(args.config) as f:
            cfg = yaml.safe_load(f) or {}
    if args.port:
        cfg.setdefault("web", {})["port"] = args.port
    asyncio.run(Bridge(cfg).run())


def demo_config():
    """A throwaway data folder with the sample house, 6 pretend bulbs and two groups."""
    import tempfile
    d = Path(tempfile.mkdtemp(prefix="roomlights-demo-"))
    bulbs = [("living_ceiling", "Ceiling"), ("living_lamp", "Floor lamp"), ("kitchen", "Kitchen"),
             ("bedroom_ceiling", "Ceiling"), ("bedside", "Bedside"), ("desk", "Desk lamp")]
    store.save(d / "bulbs.yaml", [{"id": i, "name": n, "address": f"DE:AD:BE:EF:10:{k:02X}", "driver": "mock"}
                                  for k, (i, n) in enumerate(bulbs)])
    sample = house_mod.sample()
    sample["rev"] = 1
    (d / "house.json").write_text(json.dumps(sample))
    (d / "groups.json").write_text(json.dumps([
        {"id": "g_movie", "name": "Movie night", "icon": "tv", "bulbs": ["living_lamp", "kitchen"]},
        {"id": "g_bed", "name": "Bedtime", "icon": "moon", "bulbs": ["bedroom_ceiling", "bedside"]},
    ]))
    return {"data_dir": str(d), "mqtt": {"enabled": False},
            "defaults": {"driver": "mock"},
            "web": {"port": 8090, "demo_scan": True, "demo": True, "scan_seconds": 1},
            "music": {"device": "demo", "hue_spread": 0.12},
            "demo_states": {
                "living_ceiling": {"state": "ON", "color_temp": 2900, "brightness": 210},
                "living_lamp": {"state": "ON", "color": {"r": 255, "g": 120, "b": 40}, "brightness": 180},
                "bedside": {"state": "ON", "color": {"r": 150, "g": 90, "b": 255}, "brightness": 140},
                "desk": {"state": "ON", "color_temp": 5200, "brightness": 255}}}


if __name__ == "__main__":
    main()
