#!/usr/bin/env python3
"""Watch Bluetooth broadcasts live, e.g. while you use the MyCrompton app.

The Crompton Immensa is a broadcast-only bulb: it never accepts a connection, it sends short messages packed into its
"16-bit service UUID" list, and the app talks to it the same way. This prints those messages as they arrive.

  .venv/bin/python sniff.py            # 90 s
  .venv/bin/python sniff.py -t 120

With sudo it also reads every advertising report straight from the Bluetooth chip (btmon), which catches the
short bursts that the normal scan sometimes drops. Phones' own Apple/Microsoft beacons are hidden.
Everything is saved to reports/sniff-<time>.txt for Claude.
"""
import argparse
import asyncio
import re
import shutil
import subprocess
import time
from pathlib import Path

from bleak import BleakScanner

HERE = Path(__file__).resolve().parent
NOISE = {0x004C, 0x0006}  # Apple, Microsoft
STD = "-0000-1000-8000-00805f9b34fb"


def le_bytes(uuids16):
    """'0588','3cf3' -> '88 05 f3 3c': the bytes as they sit in the packet."""
    out = []
    for u in uuids16:
        out += [u[2:4], u[0:2]]
    return " ".join(out)


class Log:
    def __init__(self):
        self.t0 = time.monotonic()
        self.last = {}
        self.lines = []

    def emit(self, src, addr, rssi, uuids16, extra=""):
        key = (addr, tuple(uuids16), extra)
        if self.last.get(addr) == key:
            return
        first = addr not in self.last
        self.last[addr] = key
        body = (f"bytes: {le_bytes(uuids16)}" if uuids16 else "") + (f"  {extra}" if extra else "")
        line = f"{time.monotonic() - self.t0:6.1f}s {src} {addr} {rssi:>4} dBm {'NEW ' if first else ''}{body}"
        print(line, flush=True)
        self.lines.append(line)


async def btmon_reader(log, stop):
    """Parse `btmon` text: Address / 16-bit Service UUIDs / Company / RSSI per advertising report."""
    p = await asyncio.create_subprocess_exec("sudo", "-n", "btmon", stdout=subprocess.PIPE,
                                             stderr=subprocess.DEVNULL)
    addr, uuids, noise, in_uuids, indent = None, [], False, False, 0
    try:
        while not stop.is_set():
            try:
                raw = await asyncio.wait_for(p.stdout.readline(), 0.5)
            except asyncio.TimeoutError:
                continue
            if not raw:
                break
            line = raw.decode("utf-8", "replace").rstrip()
            ind = len(line) - len(line.lstrip())
            s = line.strip()
            if in_uuids and ind <= indent:
                in_uuids = False
            if s.startswith("Address:"):
                addr, uuids, noise = s.split()[1], [], False
            elif "16-bit Service UUIDs" in s:
                in_uuids, indent = True, ind
            elif in_uuids:
                m = re.search(r"\(0x([0-9a-fA-F]{4})\)", s)
                if m:
                    uuids.append(m.group(1).lower())
            elif s.startswith("Company:") and ("Apple" in s or "Microsoft" in s):
                noise = True
            elif s.startswith("RSSI:") and addr:
                m = re.search(r"(-?\d+) dBm", s)
                if uuids and not noise:
                    log.emit("chip", addr, int(m.group(1)) if m else 0, uuids)
                addr, uuids = None, []
    finally:
        p.terminate()


async def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("-t", "--time", type=float, default=90)
    args = ap.parse_args()
    out = HERE / "reports" / f"sniff-{time.strftime('%Y%m%d-%H%M%S')}.txt"
    out.parent.mkdir(exist_ok=True)
    log = Log()

    def seen(dev, adv):
        if set(adv.manufacturer_data) & NOISE:
            return
        u16 = [u[4:8] for u in adv.service_uuids if u.endswith(STD)]
        extra = []
        if adv.local_name:
            extra.append(f"name={adv.local_name}")
        extra += [f"mfr 0x{c:04X}={d.hex()}" for c, d in adv.manufacturer_data.items()]
        extra += [f"svcdata {u}={d.hex()}" for u, d in adv.service_data.items()]
        log.emit("scan", dev.address, adv.rssi, u16, "  ".join(extra))

    stop = asyncio.Event()
    tasks = []
    use_btmon = shutil.which("btmon") and subprocess.run(["sudo", "-n", "true"], capture_output=True).returncode == 0
    if use_btmon:
        tasks.append(asyncio.create_task(btmon_reader(log, stop)))
    print(f"Listening for {int(args.time)} s{' (also reading the Bluetooth chip directly)' if use_btmon else ''}.\n"
          "Now use MyCrompton, a few seconds apart, and note the order.\n")
    async with BleakScanner(detection_callback=seen):
        await asyncio.sleep(args.time)
    stop.set()
    for t in tasks:
        await asyncio.wait_for(t, 3)
    out.write_text("\n".join(log.lines) + "\n")
    print(f"\n{len(log.lines)} lines. Saved {out}")


if __name__ == "__main__":
    asyncio.run(main())
