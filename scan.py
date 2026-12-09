#!/usr/bin/env python3
"""Find the bulb and see what it is made of.

  python scan.py                 list nearby Bluetooth LE devices, closest first
  python scan.py --diff          scan, ask you to switch the bulb ON, scan again,
                                 and show only the new device (the bulb)
  python scan.py --dump ADDR     connect and list every service and characteristic,
                                 saved to reports/<ADDR>.json

Close the MyCrompton app (or turn the phone's Bluetooth off) first: the bulb
accepts only one connection at a time.
"""
import argparse
import asyncio
import json
from pathlib import Path

from bleak import BleakClient, BleakScanner

HERE = Path(__file__).resolve().parent

# Company IDs and service UUIDs that hint at what chip or protocol a bulb uses.
MANUFACTURER_HINTS = {
    0x07D0: "Tuya Bluetooth: try pairing in the Smart Life app",
    0x0211: "Telink chip: probably Telink mesh (community protocols exist)",
    0x5701: "possibly ELK-BLEDOM family",
}
SERVICE_HINTS = {
    "1827": "Bluetooth SIG Mesh, provisioning (encrypted mesh: harder)",
    "1828": "Bluetooth SIG Mesh, proxy (encrypted mesh: harder)",
    "fd50": "Tuya Bluetooth service",
    "1910": "Telink service",
    "ffe0": "simple serial-style service: good sign",
    "ffe5": "simple serial-style service: good sign",
    "ffd5": "Triones / HappyLighting-style: good sign",
    "fff0": "ELK-BLEDOM-style: good sign",
}
NAME_HINTS = {
    "ELK-BLE": "ELK-BLEDOM protocol (known)",
    "Triones": "Triones protocol (known)",
    "LEDBlue": "Triones protocol (known)",
    "QHM": "Triones-like (known)",
    "BRMesh": "BRMesh broadcast protocol",
}


def short(uuid):
    u = uuid.lower()
    if u.endswith("-0000-1000-8000-00805f9b34fb") and u.startswith("0000"):
        return u[4:8]
    return u


def hints_for(dev, adv):
    out = []
    for cid in adv.manufacturer_data:
        if cid in MANUFACTURER_HINTS:
            out.append(MANUFACTURER_HINTS[cid])
    for u in list(adv.service_uuids) + list(adv.service_data):
        if short(u) in SERVICE_HINTS:
            out.append(SERVICE_HINTS[short(u)])
    name = adv.local_name or dev.name or ""
    for k, v in NAME_HINTS.items():
        if k.lower() in name.lower():
            out.append(v)
    return out


async def discover(seconds):
    return await BleakScanner.discover(timeout=seconds, return_adv=True)


def print_table(found, only=None):
    rows = sorted(found.values(), key=lambda x: -(x[1].rssi or -999))
    for dev, adv in rows:
        if only is not None and dev.address not in only:
            continue
        name = adv.local_name or dev.name or "(no name)"
        mfr = ", ".join(f"0x{c:04X}:{d.hex()}" for c, d in adv.manufacturer_data.items()) or "-"
        svcs = ", ".join(short(u) for u in adv.service_uuids) or "-"
        print(f"{dev.address}  {adv.rssi:>4} dBm  {name}")
        print(f"    manufacturer: {mfr}")
        print(f"    services:     {svcs}")
        for h in hints_for(dev, adv):
            print(f"    hint:         {h}")
        print()


async def dump(address):
    print(f"Connecting to {address} ...")
    dev = await BleakScanner.find_device_by_address(address, timeout=15)
    if not dev:
        raise SystemExit("Not found. Is the bulb on and the phone app closed?")
    report = {"address": address, "name": dev.name, "services": []}
    async with BleakClient(dev) as client:
        for svc in client.services:
            s = {"uuid": svc.uuid, "short": short(svc.uuid), "description": svc.description,
                 "characteristics": []}
            print(f"\nService {short(svc.uuid)}  {svc.description}")
            for ch in svc.characteristics:
                c = {"uuid": ch.uuid, "short": short(ch.uuid), "handle": ch.handle,
                     "properties": ch.properties, "value": None}
                if "read" in ch.properties:
                    try:
                        raw = await client.read_gatt_char(ch)
                        c["value"] = raw.hex()
                        c["text"] = raw.decode("utf-8", "replace") if raw and all(
                            32 <= b < 127 for b in raw) else None
                    except Exception as e:  # noqa: BLE001
                        c["value"] = f"<read failed: {e}>"
                writable = {"write", "write-without-response"} & set(ch.properties)
                mark = "  <-- writable, candidate for commands" if writable else ""
                print(f"  char {ch.uuid}  handle 0x{ch.handle:04x}  [{', '.join(ch.properties)}]{mark}")
                if c.get("text"):
                    print(f"       value: {c['text']}")
                elif c["value"]:
                    print(f"       value: {c['value']}")
                s["characteristics"].append(c)
            report["services"].append(s)
    out = HERE / "reports" / f"{address.replace(':', '')}.json"
    out.parent.mkdir(exist_ok=True)
    out.write_text(json.dumps(report, indent=2))
    print(f"\nSaved {out}  (send this file to Claude)")


async def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--diff", action="store_true")
    ap.add_argument("--dump", metavar="ADDR")
    ap.add_argument("-t", "--time", type=float, default=8.0, help="scan seconds (default 8)")
    args = ap.parse_args()

    if args.dump:
        return await dump(args.dump)
    if args.diff:
        input("Switch the bulb OFF at the wall, then press Enter...")
        before = await discover(args.time)
        input(f"Saw {len(before)} devices. Now switch the bulb ON, wait 3 s, press Enter...")
        after = await discover(args.time)
        new = set(after) - set(before)
        # phones, watches and laptops (Apple 0x004C, Microsoft 0x0006) rotate their addresses and pop in and out:
        # never the bulb
        noise = {a for a in new if set(after[a][1].manufacturer_data) & {0x004C, 0x0006}}
        if noise:
            print(f"(ignoring {len(noise)} phone/laptop signal(s) that came and went)")
        new -= noise
        if not new:
            print("No new device appeared. Try again closer to the bulb, with the phone app closed.")
            return
        print("New device(s), most likely the bulb:\n")
        print_table(after, only=new)
        print("Next:  python scan.py --dump <ADDRESS>")
        return
    print_table(await discover(args.time))


if __name__ == "__main__":
    asyncio.run(main())
