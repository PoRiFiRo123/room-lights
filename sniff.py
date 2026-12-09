#!/usr/bin/env python3
"""Watch Bluetooth broadcasts live while you use the MyCrompton app.

Some bulbs never show up in a scan: they don't advertise at all, they just listen, and the phone app talks to them by
*broadcasting* commands (BRMesh/FastCon-style). If that's the case, the commands themselves are visible here.

  .venv/bin/python sniff.py            # 90 s; tap on/off/red/green/blue in MyCrompton while it runs
  .venv/bin/python sniff.py -t 120

Prints every broadcast whose contents change (phones' own Apple/Microsoft beacons are hidden), with the time,
and saves everything to reports/sniff-<time>.txt for Claude.
"""
import argparse
import asyncio
import time
from pathlib import Path

from bleak import BleakScanner

HERE = Path(__file__).resolve().parent
NOISE = {0x004C, 0x0006}  # Apple, Microsoft


def describe(adv):
    parts = []
    if adv.local_name:
        parts.append(f"name={adv.local_name}")
    for c, d in adv.manufacturer_data.items():
        parts.append(f"mfr 0x{c:04X}={d.hex()}")
    for u, d in adv.service_data.items():
        parts.append(f"svcdata {u[4:8] if u.endswith('-0000-1000-8000-00805f9b34fb') else u}={d.hex()}")
    if adv.service_uuids:
        parts.append("uuids=" + ",".join(u[4:8] if u.endswith("-0000-1000-8000-00805f9b34fb") else u
                                         for u in adv.service_uuids))
    return "  ".join(parts) or "(empty)"


async def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("-t", "--time", type=float, default=90)
    args = ap.parse_args()
    out = HERE / "reports" / f"sniff-{time.strftime('%Y%m%d-%H%M%S')}.txt"
    out.parent.mkdir(exist_ok=True)
    last = {}
    t0 = time.monotonic()
    lines = []

    def seen(dev, adv):
        if set(adv.manufacturer_data) & NOISE:
            return
        d = describe(adv)
        if last.get(dev.address) == d:
            return
        first = dev.address not in last
        last[dev.address] = d
        line = f"{time.monotonic() - t0:6.1f}s  {dev.address}  {adv.rssi:>4} dBm  {'NEW ' if first else ''}{d}"
        print(line, flush=True)
        lines.append(line)

    print(f"Listening for {int(args.time)} s. Now use MyCrompton: on, off, on, red, green, blue (a few seconds apart).\n")
    async with BleakScanner(detection_callback=seen):
        await asyncio.sleep(args.time)
    out.write_text("\n".join(lines) + "\n")
    print(f"\n{len(last)} devices. Saved {out}")


if __name__ == "__main__":
    asyncio.run(main())
