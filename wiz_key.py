#!/usr/bin/env python3
"""Save your WiZ home's signing key, so Frame can control bulbs with new WiZ firmware.

New WiZ firmware (1.34+/1.38+) only obeys *signed* commands. The key is in the WiZ app:
  WiZ app > Settings > Integrations (or Security) > Local integration > Export / Share
That gives a link to a JSON file (valid for 15 minutes). Then on Frame:

  .venv/bin/python wiz_key.py "<the link>"          # downloads it and saves the key
  .venv/bin/python wiz_key.py wiz-export.json        # or a downloaded file
  .venv/bin/python wiz_key.py --key 0123abcd...      # or the 32-character key itself

The key is saved to data/wiz.json (never committed to git) and the bridge picks it up on restart.
"""
import argparse
import json
import re
import sys
import urllib.request
from pathlib import Path

import yaml

HERE = Path(__file__).resolve().parent


def data_dir():
    try:
        cfg = yaml.safe_load((HERE / "config.yaml").read_text()) or {}
    except OSError:
        cfg = {}
    d = Path(cfg.get("data_dir") or HERE / "data")
    return d if d.is_absolute() else HERE / d


def find_keys(obj, path=""):
    """Every udp_signing_key in the export, with where it sits (e.g. which home)."""
    out = []
    if isinstance(obj, dict):
        for k, v in obj.items():
            if k.lower() in ("udp_signing_key", "udpsigningkey", "signing_key") and isinstance(v, str):
                name = obj.get("name") or obj.get("homeName") or obj.get("home_name") or path or "home"
                out.append((str(name), v.strip()))
            else:
                out += find_keys(v, f"{path}/{k}")
    elif isinstance(obj, list):
        for i, v in enumerate(obj):
            out += find_keys(v, f"{path}[{i}]")
    return out


def macs(obj):
    """Bulb MAC addresses mentioned in the export (to show which bulbs the key covers)."""
    found = set(re.findall(r"\b([0-9a-fA-F]{12})\b", json.dumps(obj)))
    return sorted(m.lower() for m in found if not re.fullmatch(r"\d{12}", m))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("source", nargs="?", help="the export link, or a downloaded JSON file")
    ap.add_argument("--key", help="the 32-character key itself")
    a = ap.parse_args()

    if a.key:
        key, home, export = a.key.strip(), "home", None
    elif a.source:
        if a.source.startswith("http"):
            try:
                with urllib.request.urlopen(a.source, timeout=30) as r:
                    export = json.load(r)
            except Exception as e:  # noqa: BLE001
                sys.exit(f"Couldn't download the export ({e}). The link only works for 15 minutes: "
                         "export again in the WiZ app and run this straight away.")
        else:
            export = json.loads(Path(a.source).read_text())
        keys = find_keys(export)
        if not keys:
            sys.exit("No udp_signing_key in that file. Top-level fields: " + ", ".join(list(export)[:20]))
        home, key = keys[0]
        if len(keys) > 1:
            print("Several homes in the export: " + ", ".join(h for h, _ in keys) + f". Using '{home}'.")
    else:
        ap.print_help()
        sys.exit(1)

    if not re.fullmatch(r"[0-9a-fA-F]{32}", key):
        sys.exit(f"That doesn't look like a WiZ key (expected 32 hex characters, got {len(key)}).")
    out = data_dir() / "wiz.json"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps({"udp_signing_key": key.lower(), "home": home}, indent=2) + "\n")
    out.chmod(0o600)
    print(f"Saved the signing key for '{home}' ({key[:4]}…{key[-4:]}) to {out}")
    if export is not None:
        m = macs(export)
        if m:
            print("Bulbs in that home: " + ", ".join(":".join(x[i:i + 2] for i in range(0, 12, 2)).upper() for x in m))
    print("Restart the bridge to use it:  sudo systemctl restart roomlights")


if __name__ == "__main__":
    main()
