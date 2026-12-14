"""WiZ driver against a fake bulb on localhost."""
import asyncio
import base64
import hashlib
import hmac
import json

from roomlights import wiz


KEY = "00112233445566778899aabbccddeeff"


class FakeBulb(asyncio.DatagramProtocol):
    """Behaves like firmware 1.38: unsigned setPilot -> -32602, bad signature -> -32605."""

    def __init__(self, key=None):
        self.key = bytes.fromhex(key) if key else None
        self.got = []
        self.state = {"state": False, "dimming": 100, "rssi": -55}

    def connection_made(self, transport):
        self.t = transport

    def datagram_received(self, data, addr):
        msg = json.loads(data)
        self.got.append(msg)
        m = msg["method"]
        if m == "getSystemConfig":
            res = {"mac": "a8bb5000aabb", "moduleName": "ESP25_SHRGB_01"}
        elif m == "getPilot":
            res = dict(self.state)
        elif m == "setPilot":
            if self.key:
                raw = data.decode()
                if "hmac" not in msg or "sigTs" not in msg["params"]:
                    self.t.sendto(json.dumps({"error": {"code": -32602, "message": "Invalid params"}}).encode(), addr)
                    return
                p = raw[raw.index('"params":') + 9: raw.index(',"hmac"')]
                want = base64.b64encode(hmac.new(self.key, p.encode(), hashlib.sha256).digest()).decode()
                if msg["hmac"] != want or msg.get("env") != "pro":
                    self.t.sendto(json.dumps({"error": {"code": -32605, "message": "Security error"}}).encode(), addr)
                    return
            params = {k: v for k, v in msg["params"].items() if k != "sigTs"}
            self.state.update(params)
            res = {"success": True}
        else:
            self.t.sendto(json.dumps({"error": {"code": -32601}}).encode(), addr)
            return
        self.t.sendto(json.dumps({"method": m, "result": res}).encode(), addr)


async def _run():
    loop = asyncio.get_running_loop()
    transport, bulb = await loop.create_datagram_endpoint(FakeBulb, local_addr=("127.0.0.1", 0))
    port = transport.get_extra_info("sockname")[1]
    try:
        found = await wiz.discover(seconds=0.6, target="127.0.0.1", port=port)
        assert found == {"A8:BB:50:00:AA:BB": {"ip": "127.0.0.1", "module": "ESP25_SHRGB_01", "rssi": -55}}
        assert wiz.module_name("ESP25_SHRGB_01") == "WiZ colour bulb"

        d = wiz.WizDriver({"id": "w", "address": "a8:bb:50:00:aa:bb", "broadcast": "127.0.0.1", "port": port})
        assert await d.connect() and d.connected and d.host == "127.0.0.1"
        await d.power(True)
        assert bulb.state["state"] is True
        await d.brightness(5)  # below WiZ's minimum
        assert bulb.state["dimming"] == 10
        await d.rgb(255, 0, 40)
        assert (bulb.state["r"], bulb.state["g"], bulb.state["b"]) == (255, 0, 40)
        await d.white(9000, 60)
        assert bulb.state["temp"] == 6500 and bulb.state["dimming"] == 60
        await d.scene(4, (204, 0, 160), 70)  # Party: the bulb runs sceneId, dimming still applies
        assert bulb.state["sceneId"] == 4 and bulb.state["dimming"] == 70
        await d.power(False)
        assert bulb.state["state"] is False

        # a bulb that vanished: the driver notices and reports not connected
        transport.close()
        lost = False
        try:
            await d.power(True)
        except RuntimeError:
            lost = True
        assert lost and not d.connected
    finally:
        transport.close()


def test_wiz_driver():
    asyncio.run(_run())


def test_encode_signed():
    raw = wiz.encode("setPilot", {"state": True}, key=bytes.fromhex(KEY), ts=1797014486)
    msg = json.loads(raw)
    assert msg["env"] == "pro" and msg["params"] == {"state": True, "sigTs": 1797014486}
    p = '{"state":true,"sigTs":1797014486}'
    assert msg["hmac"] == base64.b64encode(hmac.new(bytes.fromhex(KEY), p.encode(), hashlib.sha256).digest()).decode()
    assert json.loads(wiz.encode("getPilot", {}, key=bytes.fromhex(KEY))) == {"method": "getPilot", "params": {}}


# Canonical cross-language vector: the Swift (WizLocalTests) and Kotlin (WizLocalTest) apps assert their
# signer produces exactly this, so direct-LAN control signs identically to the bridge. Keep all three in step.
VECTOR_KEY = "00112233445566778899aabbccddeeff"
VECTOR_TS = 1700000000
VECTOR_PARAMS = {"state": True, "r": 255, "g": 40, "b": 10, "dimming": 80}
VECTOR_SIGNED = ('{"method":"setPilot","env":"pro","params":'
                 '{"state":true,"r":255,"g":40,"b":10,"dimming":80,"sigTs":1700000000},'
                 '"hmac":"k5iLPyUweQsXtP2Qf228SSMtlVb5ROdJGBdZIl5I+nE="}')


def test_signing_vector():
    assert wiz.encode("setPilot", VECTOR_PARAMS, key=bytes.fromhex(VECTOR_KEY), ts=VECTOR_TS).decode() == VECTOR_SIGNED


async def _signed():
    loop = asyncio.get_running_loop()
    transport, bulb = await loop.create_datagram_endpoint(lambda: FakeBulb(KEY), local_addr=("127.0.0.1", 0))
    port = transport.get_extra_info("sockname")[1]
    try:
        wiz.set_signing_key(None)
        assert await wiz.request("127.0.0.1", "setPilot", {"state": True}, port=port, tries=1) is None
        wiz.set_signing_key("ffeeddccbbaa99887766554433221100")
        assert await wiz.request("127.0.0.1", "setPilot", {"state": True}, port=port, tries=1) is None
        wiz.set_signing_key(KEY)
        assert await wiz.request("127.0.0.1", "setPilot", {"state": True, "dimming": 40}, port=port, tries=1)
        assert bulb.state["state"] is True and bulb.state["dimming"] == 40
    finally:
        wiz.set_signing_key(None)
        transport.close()


def test_signed_firmware():
    asyncio.run(_signed())
