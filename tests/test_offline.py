"""Offline tests: profile templates and the snoop-log parser. Run: python -m pytest tests"""
import struct
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from roomlights.profile import Profile  # noqa: E402


def test_profile_build_and_checksum():
    p = Profile({"write_char": "0000ffd9-0000-1000-8000-00805f9b34fb",
                 "commands": {"power_on": "cc 23 33", "power_off": "cc2433",
                              "rgb": "56{r:02x}{g:02x}{b:02x}00f0aa",
                              "white": "TODO"},
                 "checksum": "sum8"})
    assert p.missing() == []
    assert p.build("rgb", r=255, g=0, b=16) == bytes.fromhex("56ff001000f0aa") + bytes([(0x56 + 0xff + 0x10 + 0xf0 + 0xaa) & 0xff])
    assert p.build("white") is None
    assert p.temp_for(2700) == 0 and p.temp_for(6500) == 100


def test_shipped_profile_is_incomplete_until_filled():
    p = Profile.load(ROOT / "profiles" / "crompton-immensa.yaml")
    assert "write_char" in p.missing()


def _btsnoop(path, packets):
    with open(path, "wb") as f:
        f.write(b"btsnoop\0" + struct.pack(">II", 1, 1002))
        ts = 0x00DCDDB30F2F8000 + 1_700_000_000_000_000
        for att in packets:
            l2 = struct.pack("<HH", len(att), 4) + att
            acl = struct.pack("<HH", 0x0040 | (2 << 12), len(l2)) + l2
            data = b"\x02" + acl
            f.write(struct.pack(">IIIIq", len(data), len(data), 0, 0, ts) + data)
            ts += 100_000


def test_snoop_parser(tmp_path):
    log = tmp_path / "btsnoop_hci.log"
    _btsnoop(log, [bytes([0x52, 0x12, 0x00]) + bytes.fromhex(h)
                   for h in ("56ff000000f0aa", "5600ff0000f0aa", "560000ff00f0aa")])
    out = subprocess.run([sys.executable, str(ROOT / "snoop_parse.py"), str(log), "--summary"],
                         capture_output=True, text=True, check=True).stdout
    assert "handle 0x0012" in out and "3 packets" in out
    assert "[1, 2, 3]" in out


def test_store_roundtrip_and_ids(tmp_path):
    from roomlights import store
    path = tmp_path / "bulbs.yaml"
    assert store.load(path, legacy=[{"id": "bulb1", "driver": "mock"}])[0]["id"] == "bulb1"
    assert path.exists()  # legacy bulbs moved out of config.yaml
    assert store.make_id("Desk Lamp!", "AA:BB:CC:DD:12:34", {}) == "desk_lamp_1234"
    assert store.make_id("Desk Lamp", "AA:BB:CC:DD:12:34", {"desk_lamp_1234": 1}) == "desk_lamp_1234_2"
