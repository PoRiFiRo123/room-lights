#!/usr/bin/env python3
"""Read an Android Bluetooth HCI snoop log and show what the app wrote to the bulb.

  python snoop_parse.py btsnoop_hci.log            every write, in order
  python snoop_parse.py btsnoop_hci.log --summary  per handle: how many writes,
                                                   which byte positions change
  python snoop_parse.py btsnoop_hci.log --handle 0x0012

Tip: in the app, do one thing at a time with pauses (on, off, red, green, blue,
brightness 10%, 100%, warm white, cool white) and write down the order. The
writes appear in the same order here.
"""
import argparse
import datetime as dt
import struct
import sys
from collections import defaultdict

BTSNOOP_EPOCH_DELTA = 0x00DCDDB30F2F8000  # microseconds from year 0 to 1970
ATT_WRITE_REQ, ATT_WRITE_CMD, ATT_NOTIFY = 0x12, 0x52, 0x1B
OPS = {ATT_WRITE_REQ: "write", ATT_WRITE_CMD: "write-cmd", ATT_NOTIFY: "notify"}


def records(path):
    with open(path, "rb") as f:
        head = f.read(16)
        if head[:8] != b"btsnoop\0":
            raise SystemExit("Not a btsnoop file. On Android it is usually btsnoop_hci.log.")
        _version, datalink = struct.unpack(">II", head[8:16])
        while True:
            rec = f.read(24)
            if len(rec) < 24:
                return
            _orig, incl, flags, _drops, ts = struct.unpack(">IIIIq", rec)
            data = f.read(incl)
            if datalink == 1002:  # H4: first byte is the packet type, 0x02 = ACL data
                if not data or data[0] != 0x02:
                    continue
                acl = data[1:]
            elif datalink == 1001:  # un-encapsulated: flag bit 1 set = command/event
                if flags & 0x02:
                    continue
                acl = data
            else:
                raise SystemExit(f"Unsupported btsnoop datalink {datalink}")
            yield flags & 0x01, ts, acl


def att_packets(path):
    for received, ts, acl in records(path):
        if len(acl) < 8:
            continue
        hdl, _length = struct.unpack("<HH", acl[:4])
        if (hdl >> 12) & 0x3 == 0x1:  # continuation fragment
            continue
        _l2len, cid = struct.unpack("<HH", acl[4:8])
        if cid != 0x0004:  # ATT channel
            continue
        att = acl[8:]
        if len(att) < 3 or att[0] not in OPS:
            continue
        handle = att[1] | (att[2] << 8)
        when = dt.datetime.fromtimestamp((ts - BTSNOOP_EPOCH_DELTA) / 1e6)
        yield {"time": when, "dir": "bulb->phone" if received else "phone->bulb",
               "op": OPS[att[0]], "handle": handle, "value": att[3:]}


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("log")
    ap.add_argument("--summary", action="store_true")
    ap.add_argument("--handle", type=lambda s: int(s, 0))
    ap.add_argument("--notify", action="store_true", help="also show notifications from the bulb")
    args = ap.parse_args()

    pkts = [p for p in att_packets(args.log)
            if (args.notify or p["op"] != "notify")
            and (args.handle is None or p["handle"] == args.handle)]
    if not pkts:
        print("No ATT writes found. Was the snoop log switched on before using the app?")
        sys.exit(1)

    if args.summary:
        by = defaultdict(list)
        for p in pkts:
            by[(p["handle"], p["op"])].append(p["value"])
        for (handle, op), vals in sorted(by.items()):
            lengths = sorted({len(v) for v in vals})
            n = min(len(v) for v in vals)
            varying = [i for i in range(n) if len({v[i] for v in vals}) > 1]
            print(f"handle 0x{handle:04x} {op:9s} {len(vals):4d} packets, lengths {lengths}")
            print(f"    byte positions that change: {varying or 'none'}")
            for v in sorted({v.hex() for v in vals})[:8]:
                print(f"    e.g. {v}")
        print("\nThe handle with many writes and 3 changing bytes is usually colour (R, G, B).")
        return

    prev = {}
    for p in pkts:
        v = p["value"]
        old = prev.get(p["handle"])
        marks = ""
        if old is not None and len(old) == len(v):
            marks = "".join("^^" if a != b else "  " for a, b in zip(old, v))
        prev[p["handle"]] = v
        print(f"{p['time']:%H:%M:%S.%f}"[:-3] +
              f"  {p['dir']}  {p['op']:9s} 0x{p['handle']:04x}  {v.hex()}")
        if marks.strip():
            print(" " * 45 + marks)


if __name__ == "__main__":
    main()
