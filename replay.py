#!/usr/bin/env python3
"""Broadcast bytes the way MyCrompton does: packed into a 16-bit service UUID list. For testing captured commands.

  sudo .venv/bin/python replay.py "0b 7a 3e 00 05 00 ba 05 c0 f8 ..."        # 2 s, as a complete UUID list
  sudo .venv/bin/python replay.py "<bytes>" --partial --seconds 3
  sudo .venv/bin/python replay.py last      # the newest app command in the newest sniff report

Uses btmgmt (BlueZ), so it needs sudo. The bytes are the ones sniff.py prints after "bytes:".
"""
import argparse
import re
import subprocess
import sys
import time


HERE = __import__("pathlib").Path(__file__).resolve().parent


def last_command():
    """Newest MyCrompton message (starts 0b 7a 3e) in the newest reports/sniff-*.txt."""
    reports = sorted((HERE / "reports").glob("sniff-*.txt"))
    if not reports:
        sys.exit("no sniff report yet: run sniff.py first")
    found = None
    for line in reports[-1].read_text().splitlines():
        m = re.search(r"bytes: (0b 7a 3e(?: [0-9a-f]{2})*)", line)
        if m:
            b = m.group(1).split()
            # the normal scan sometimes merges two messages into one list: only trust whole, single messages
            # byte 8 is the message kind: 05 = a command, 01 = the app's regular hello (useless to replay)
            if len(b) == 26 and b[7] == "05":
                found = " ".join(b)
    if not found:
        sys.exit(f"no app command (…05 …) in {reports[-1].name}: tap something in MyCrompton while sniff.py runs")
    print(f"From {reports[-1].name}: {found}")
    return found


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("bytes", help="hex bytes as printed by sniff.py (spaces allowed)")
    ap.add_argument("--partial", action="store_true", help="send as an incomplete UUID list (AD type 0x02)")
    ap.add_argument("--seconds", type=float, default=2.0)
    ap.add_argument("--instance", type=int, default=1)  # the Pi supports only a few advertising slots
    a = ap.parse_args()
    if a.bytes == "last":
        a.bytes = last_command()
    data = bytes.fromhex(a.bytes.replace(" ", "").replace(":", ""))
    if len(data) % 2:
        sys.exit("need an even number of bytes (they're 16-bit UUIDs)")
    if len(data) > 29:
        sys.exit(f"{len(data)} bytes is too long for one broadcast (max 29)")
    ad = bytes([len(data) + 1, 0x02 if a.partial else 0x03]) + data
    def mgmt(*args):
        return subprocess.run(["btmgmt", *args], capture_output=True, text=True)
    mgmt("rm-adv", str(a.instance))
    r = mgmt("add-adv", "-d", ad.hex(), "-D", str(max(1, round(a.seconds))), str(a.instance))
    if r.returncode != 0 or "failed" in (r.stdout + r.stderr).lower():
        sys.exit(f"btmgmt add-adv failed: {(r.stdout + r.stderr).strip()}")
    print(f"Broadcasting {len(data)} bytes for {a.seconds:g} s ... watch the bulb")
    time.sleep(a.seconds)
    mgmt("rm-adv", str(a.instance))
    print("Done.")


if __name__ == "__main__":
    main()
