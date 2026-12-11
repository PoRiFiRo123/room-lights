"""WiZ driver against a fake bulb on localhost."""
import asyncio
import json

from roomlights import wiz


class FakeBulb(asyncio.DatagramProtocol):
    def __init__(self):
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
            self.state.update(msg["params"])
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
