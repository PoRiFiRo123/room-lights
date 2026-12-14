"""Philips WiZ Wi-Fi bulbs, controlled locally over UDP (port 38899). No cloud, no keys.

Every WiZ bulb answers small JSON messages on the home network:
  {"method":"getPilot","params":{}}                          -> state, colour, rssi
  {"method":"getSystemConfig","params":{}}                   -> mac, moduleName
  {"method":"setPilot","params":{"state":true,"r":255,...}}  -> {"result":{"success":true}}

Bulbs are found by broadcasting getSystemConfig and keyed by their MAC address, so a bulb that
gets a new IP address from the router is found again.

Firmware 1.34+/1.38+ only accepts *signed* setPilot commands (an unsigned one gets -32602 "Invalid params"):
params carry "sigTs" (unix seconds), and the message carries "env":"pro" and "hmac" = base64 HMAC-SHA256 of the
compact params JSON, keyed with the hex-decoded udp_signing_key from the WiZ app's local-integration export
(one key per home). Reads (getPilot, getSystemConfig) stay unsigned. See wiz_key.py.
"""
import asyncio
import base64
import hashlib
import hmac as hmac_mod
import json
from pathlib import Path
import logging
import socket
import time

from .drivers import BaseDriver

log = logging.getLogger("roomlights.wiz")
PORT = 38899
MIN_K, MAX_K = 2200, 6500  # what WiZ colour bulbs accept
_signing_key = None  # bytes, set by load_key()
KEY_FILE = "wiz.json"


def set_signing_key(hex_key):
    global _signing_key
    _signing_key = bytes.fromhex(hex_key.strip()) if hex_key else None


def signing_key_hex():
    """The home signing key as hex, for handing to the native apps (direct LAN control). None if unset."""
    return _signing_key.hex() if _signing_key else None


def load_key(data_dir):
    """Read data/wiz.json (written by wiz_key.py). Returns True if a key was loaded."""
    p = Path(data_dir) / KEY_FILE
    try:
        key = json.loads(p.read_text()).get("udp_signing_key")
    except (OSError, ValueError):
        return False
    if key:
        set_signing_key(key)
        log.info("WiZ signing key loaded (signed commands for new firmware)")
        return True
    return False


def encode(method, params, key=None, ts=None):
    """The bytes to send. setPilot is signed when we have a key."""
    params = dict(params or {})
    key = _signing_key if key is None else key
    if method == "setPilot" and key:
        params["sigTs"] = int(ts if ts is not None else time.time())
        p = json.dumps(params, separators=(",", ":"))
        mac = base64.b64encode(hmac_mod.new(key, p.encode(), hashlib.sha256).digest()).decode()
        return ('{"method":"setPilot","env":"pro","params":' + p + ',"hmac":"' + mac + '"}').encode()
    return json.dumps({"method": method, "params": params}, separators=(",", ":")).encode()


def norm_mac(mac):
    m = (mac or "").replace(":", "").replace("-", "").upper()
    return ":".join(m[i:i + 2] for i in range(0, 12, 2)) if len(m) == 12 else (mac or "").upper()


class _Proto(asyncio.DatagramProtocol):
    def __init__(self):
        self.replies = asyncio.Queue()

    def datagram_received(self, data, addr):
        try:
            self.replies.put_nowait((json.loads(data.decode("utf-8", "replace")), addr[0]))
        except ValueError:
            pass


async def _open(broadcast=False):
    loop = asyncio.get_running_loop()
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    if broadcast:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    sock.bind(("0.0.0.0", 0))
    transport, proto = await loop.create_datagram_endpoint(_Proto, sock=sock)
    return transport, proto


def local_ipv4():
    """This machine's address on the home network (no packet is sent)."""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))
        return s.getsockname()[0]
    except OSError:
        return None
    finally:
        s.close()


def sweep_targets():
    """Every address on our /24: some routers drop broadcasts, but never plain one-to-one packets."""
    ip = local_ipv4()
    if not ip or ip.startswith("127."):
        return []
    base = ip.rsplit(".", 1)[0]
    return [f"{base}.{i}" for i in range(1, 255) if f"{base}.{i}" != ip]


async def discover(seconds=2.5, target="255.255.255.255", port=PORT, sweep=True):
    """Find bulbs: {MAC: {"ip", "module", "rssi"}}. Broadcasts first; if nothing answers, asks every
    address on the local network one by one (routers with client isolation or broadcast filtering)."""
    found = await _ask(seconds, [target], port, broadcast=True)
    if not found and sweep and target == "255.255.255.255":
        targets = sweep_targets()
        if targets:
            log.info("no WiZ bulb answered the broadcast; asking %d addresses one by one", len(targets))
            found = await _ask(seconds, targets, port)
    for mac, info in found.items():
        pilot = await request(info["ip"], "getPilot", port=port, timeout=0.6)
        if pilot:
            info["rssi"] = pilot.get("rssi", info["rssi"])
    return found


async def _ask(seconds, targets, port, broadcast=False):
    transport, proto = await _open(broadcast=broadcast)
    found = {}
    msg = json.dumps({"method": "getSystemConfig", "params": {}}).encode()
    end = time.monotonic() + seconds
    try:
        for _ in range(3):  # UDP can drop a packet, so ask three times
            for t in targets:
                try:
                    transport.sendto(msg, (t, port))
                except OSError:
                    pass
            step_end = min(end, time.monotonic() + seconds / 3)
            while (left := step_end - time.monotonic()) > 0:
                try:
                    reply, ip = await asyncio.wait_for(proto.replies.get(), left)
                except asyncio.TimeoutError:
                    break
                res = reply.get("result") or {}
                if res.get("mac"):
                    found[norm_mac(res["mac"])] = {"ip": ip, "module": res.get("moduleName", ""),
                                                   "rssi": res.get("rssi")}
    finally:
        transport.close()
    return found


async def request(ip, method, params=None, port=PORT, timeout=1.0, tries=3):
    """One request/reply. Returns the result dict, or None."""
    transport, proto = await _open()
    try:
        for _ in range(tries):
            transport.sendto(encode(method, params), (ip, port))  # re-signed each try (fresh sigTs)
            try:
                reply, _ip = await asyncio.wait_for(proto.replies.get(), timeout)
            except asyncio.TimeoutError:
                continue
            if "error" in reply:
                code = (reply["error"] or {}).get("code")
                hint = ""
                if method == "setPilot" and code == -32602 and not _signing_key:
                    hint = " (new WiZ firmware needs the signing key: run wiz_key.py, see README)"
                elif code == -32605:
                    hint = " (wrong signing key: export it again from the WiZ app)"
                log.warning("WiZ %s refused %s %s: %s%s", ip, method, json.dumps(params or {}), reply["error"], hint)
                return None
            return reply.get("result") or {}
    finally:
        transport.close()
    return None


def module_name(module):
    """'ESP25_SHRGB_01' -> a readable product name."""
    m = (module or "").upper()
    if "RGB" in m:
        return "WiZ colour bulb"
    if "TW" in m:
        return "WiZ white bulb"
    return "WiZ bulb"


class WizDriver(BaseDriver):
    """A Philips WiZ bulb on the home Wi-Fi."""

    has_brightness = True
    has_white = True

    def __init__(self, cfg):
        super().__init__(cfg)
        self.mac = norm_mac(self.address)
        self.host = cfg.get("host")
        self.port = int(cfg.get("port", PORT))
        self.broadcast = cfg.get("broadcast", "255.255.255.255")
        self._ok = False
        self.on = True
        self.pct = 100

    @property
    def connected(self):
        return self._ok

    async def connect(self):
        if self.host and await request(self.host, "getPilot", port=self.port, timeout=0.8) is not None:
            self._ok = True
        else:
            found = await discover(target=self.broadcast, port=self.port)
            info = found.get(self.mac)
            if not info:
                log.warning("[%s] WiZ bulb %s not found on the Wi-Fi (is it powered?)", self.id, self.mac)
                self._ok = False
                return False
            self.host = info["ip"]
            self._ok = True
        log.info("[%s] WiZ bulb at %s", self.id, self.host)
        return True

    async def disconnect(self):
        self._ok = False

    async def _set(self, **params):
        if not self.host:
            raise RuntimeError("bulb not found yet")
        # music mode sends many colours a second: one try, short wait, never block on a lost packet
        res = await request(self.host, "setPilot", params, port=self.port,
                            timeout=0.15 if self.quiet else 0.8, tries=1 if self.quiet else 3)
        if res is None and not self.quiet:
            self._ok = False  # the worker reconnects (and finds a new IP if the router changed it)
            raise RuntimeError(f"no answer from {self.host} to {params}")

    async def power(self, on):
        self.on = on
        await self._set(state=bool(on))

    async def rgb(self, r, g, b):
        if (r, g, b) == (0, 0, 0):
            return await self._set(state=False)
        await self._set(state=True, r=int(r), g=int(g), b=int(b), dimming=self._dim(self.pct))

    async def brightness(self, pct):
        self.pct = pct
        await self._set(dimming=self._dim(pct))

    async def white(self, kelvin, pct):
        self.pct = pct
        await self._set(state=True, temp=int(max(MIN_K, min(MAX_K, kelvin))), dimming=self._dim(pct))

    async def scene(self, scene_id, _rgb, pct):
        self.pct = pct
        # The bulb runs the dynamic scene itself; dimming still applies.
        await self._set(state=True, sceneId=int(scene_id), dimming=self._dim(pct))

    @staticmethod
    def _dim(pct):
        return int(max(10, min(100, round(pct))))  # WiZ dimming runs 10-100
