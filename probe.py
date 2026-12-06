#!/usr/bin/env python3
"""Talk to the bulb by hand, to test bytes before putting them in a profile.

  python probe.py ADDR --try-known
        Sends "red" in several well-known cheap-bulb protocols to every writable
        characteristic and asks if the bulb changed. A quick win if it's a clone.

  python probe.py ADDR --char UUID
        Interactive shell. Commands:
          7e000503ff000000ef     send raw hex
          rgb 255 0 0            send the rgb template from the profile
          on / off               send power_on / power_off from the profile
          bri 50                 send brightness (percent)
          white 3000 80          send white (kelvin, percent)
          listen                 print notifications from the bulb
          quit

  --profile profiles/crompton-immensa.yaml   (default) used by rgb/on/off/bri/white
"""
import argparse
import asyncio
import re
from pathlib import Path

from bleak import BleakClient, BleakScanner

from roomlights.profile import Profile

HERE = Path(__file__).resolve().parent

KNOWN = [
    # (name, red bytes, preferred characteristic short uuids)
    ("Triones / HappyLighting", "56ff000000f0aa", ["ffd9", "ffe9", "ffe1"]),
    ("ELK-BLEDOM", "7e000503ff000000ef", ["fff3", "ffe1"]),
    ("ELK-BLEDOM (alt)", "7e070503ff000010ef", ["fff3", "ffe1"]),
    ("MagicHome BLE", "31ff0000000f0f3f", ["ffe9", "ffe1"]),
    ("Generic serial A", "aa0103ff0000", ["ffe1", "ffe9"]),
]


def short(u):
    u = u.lower()
    return u[4:8] if u.startswith("0000") and u.endswith("-0000-1000-8000-00805f9b34fb") else u


async def connect(address):
    dev = await BleakScanner.find_device_by_address(address, timeout=15)
    if not dev:
        raise SystemExit("Bulb not found. Is it on, and is the phone app closed?")
    client = BleakClient(dev)
    await client.connect(timeout=15)
    print(f"Connected to {address}")
    return client


def writable_chars(client):
    chars = [c for s in client.services for c in s.characteristics
             if {"write", "write-without-response"} & set(c.properties)]
    return chars


async def ask(prompt):
    return (await asyncio.get_running_loop().run_in_executor(None, input, prompt)).strip()


async def try_known(address):
    client = await connect(address)
    try:
        chars = writable_chars(client)
        if not chars:
            print("No writable characteristics. The bulb may use mesh or need pairing first.")
            return
        print(f"{len(chars)} writable characteristic(s). Set the bulb to WHITE in the app first, "
              "then close the app.\n")
        tried = set()
        for name, hexstr, prefer in KNOWN:
            ordered = sorted(chars, key=lambda c: (short(c.uuid) not in prefer, c.uuid))
            for ch in ordered:
                key = (hexstr, ch.uuid)
                if key in tried:
                    continue
                tried.add(key)
                resp = "write" in ch.properties and "write-without-response" not in ch.properties
                try:
                    await client.write_gatt_char(ch, bytes.fromhex(hexstr), response=resp)
                except Exception as e:  # noqa: BLE001
                    print(f"  {name} on {short(ch.uuid)}: write failed ({e})")
                    continue
                await asyncio.sleep(1.2)
                a = await ask(f"  {name} on {short(ch.uuid)}: did the bulb turn RED? [y/N/q] ")
                if a.lower() == "q":
                    return
                if a.lower() == "y":
                    print(f"\nFound it. Protocol: {name}\n  write_char: {ch.uuid}\n"
                          f"  red was: {hexstr}\nPut these in profiles/crompton-immensa.yaml "
                          "(or send them to Claude).")
                    return
        print("\nNone of the known protocols worked. Next step: sniff the app (see README, step 3).")
    finally:
        await client.disconnect()


async def shell(address, char_uuid, profile_path):
    profile = None
    if Path(profile_path).exists():
        profile = Profile.load(profile_path)
    client = await connect(address)
    ch = client.services.get_characteristic(char_uuid)
    if ch is None:
        raise SystemExit(f"Characteristic {char_uuid} not found. Run scan.py --dump first.")
    resp = "write-without-response" not in ch.properties

    def need(name):
        if not profile or not profile.has(name):
            print(f"  profile has no '{name}' yet")
            return False
        return True

    try:
        while True:
            line = await ask("bulb> ")
            if not line:
                continue
            parts = line.split()
            cmd = parts[0].lower()
            data = None
            try:
                if cmd in ("quit", "exit", "q"):
                    break
                elif cmd == "listen":
                    for c in client.services.characteristics.values():
                        if "notify" in c.properties:
                            await client.start_notify(
                                c, lambda s, d: print(f"\n  notify {s.uuid[4:8]}: {d.hex()}"))
                            print(f"  listening on {c.uuid}")
                    continue
                elif cmd == "rgb" and need("rgb"):
                    r, g, b = (int(x) for x in parts[1:4])
                    data = profile.build("rgb", r=r, g=g, b=b)
                elif cmd in ("on", "off") and need(f"power_{cmd}"):
                    data = profile.build(f"power_{cmd}")
                elif cmd == "bri" and need("brightness"):
                    pct = int(parts[1])
                    data = profile.build("brightness", level=profile.level_for(pct), pct=pct)
                elif cmd == "white" and need("white"):
                    k, pct = int(parts[1]), int(parts[2])
                    data = profile.build("white", temp=profile.temp_for(k),
                                         level=profile.level_for(pct), pct=pct, kelvin=k)
                elif re.fullmatch(r"[0-9a-fA-F\s:]+", line):
                    data = bytes.fromhex(re.sub(r"[\s:]", "", line))
                else:
                    print("  ? (raw hex, rgb R G B, on, off, bri PCT, white K PCT, listen, quit)")
            except (ValueError, IndexError) as e:
                print(f"  bad input: {e}")
            if data:
                await client.write_gatt_char(ch, data, response=resp)
                print(f"  sent {data.hex()}")
    finally:
        await client.disconnect()


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("address")
    ap.add_argument("--try-known", action="store_true")
    ap.add_argument("--char")
    ap.add_argument("--profile", default=str(HERE / "profiles" / "crompton-immensa.yaml"))
    args = ap.parse_args()
    if args.try_known:
        asyncio.run(try_known(args.address))
    elif args.char:
        asyncio.run(shell(args.address, args.char, args.profile))
    else:
        ap.error("use --try-known or --char UUID")


if __name__ == "__main__":
    main()
