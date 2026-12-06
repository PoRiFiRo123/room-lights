"""bulbs.yaml: the list of bulbs, written by the web app (hand edits are fine too)."""
import os
import re
import tempfile
from pathlib import Path

import yaml

HEADER = "# Managed by the Room Lights web app. Safe to edit while the bridge is stopped.\n"


def load(path, legacy=None):
    path = Path(path)
    if path.exists():
        data = yaml.safe_load(path.read_text()) or {}
        return list(data.get("bulbs") or [])
    bulbs = list(legacy or [])
    if bulbs:  # first run after upgrading: move bulbs out of config.yaml
        save(path, bulbs)
    return bulbs


def save(path, bulbs):
    path = Path(path)
    text = HEADER + yaml.safe_dump({"bulbs": bulbs}, sort_keys=False, allow_unicode=True)
    fd, tmp = tempfile.mkstemp(dir=path.parent, prefix=".bulbs-")
    with os.fdopen(fd, "w") as f:
        f.write(text)
    os.replace(tmp, path)


def make_id(name, address, existing):
    base = re.sub(r"[^a-z0-9]+", "_", (name or "bulb").lower()).strip("_") or "bulb"
    tail = re.sub(r"[^0-9a-f]", "", (address or "").lower())[-4:]
    candidate = f"{base}_{tail}" if tail else base
    n = 2
    out = candidate
    while out in existing:
        out = f"{candidate}_{n}"
        n += 1
    return out
