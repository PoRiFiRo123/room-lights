"""Schedule validation, the away-window helper, and the store."""
import pytest

from roomlights import schedules


def test_bad_time_rejected():
    with pytest.raises(schedules.Invalid):
        schedules.clean_schedule({"target": {"kind": "all"}, "time": "7:5", "action": {"state": "on"}})
    with pytest.raises(schedules.Invalid):
        schedules.clean_schedule({"target": {"kind": "all"}, "time": "24:00", "action": {"state": "on"}})


def test_clean_schedule_ok():
    s = schedules.clean_schedule({"name": "  Night  off ", "target": {"kind": "group", "id": "g1"},
                                  "time": "23:30", "days": [5, 0, 0, 7, 2],
                                  "action": {"state": "on", "brightness": 300, "effect": "Cozy"}})
    assert s["name"] == "Night off"
    assert s["time"] == "23:30"
    assert s["days"] == [0, 2, 5]           # deduped, sorted, out-of-range 7 dropped
    assert s["target"] == {"kind": "group", "id": "g1"}
    assert s["action"]["state"] == "ON" and s["action"]["effect"] == "Cozy"
    assert s["enabled"] is True and s["id"]


def test_action_must_do_something():
    with pytest.raises(schedules.Invalid):
        schedules.clean_action({})
    with pytest.raises(schedules.Invalid):
        schedules.clean_schedule({"target": {"kind": "all"}, "time": "08:00", "action": {"foo": 1}})


def test_target_needs_id():
    with pytest.raises(schedules.Invalid):
        schedules.clean_schedule({"target": {"kind": "bulb"}, "time": "08:00", "action": {"state": "OFF"}})
    with pytest.raises(schedules.Invalid):
        schedules.clean_schedule({"target": {"kind": "nope"}, "time": "08:00", "action": {"state": "OFF"}})


def test_in_window():
    assert schedules.in_window("19:00", "18:30", "23:00")
    assert not schedules.in_window("23:30", "18:30", "23:00")
    assert not schedules.in_window("18:00", "18:30", "23:00")
    # crosses midnight
    assert schedules.in_window("23:30", "22:00", "06:00")
    assert schedules.in_window("05:59", "22:00", "06:00")
    assert not schedules.in_window("12:00", "22:00", "06:00")


def test_store_roundtrip(tmp_path):
    st = schedules.Store(tmp_path)
    assert st.schedules == [] and st.away["enabled"] is False
    s = st.add({"name": "Morning", "target": {"kind": "all"}, "time": "07:00",
                "action": {"state": "ON", "brightness": 200}})
    st.update(s["id"], {"time": "07:30"})
    st.set_away({"enabled": True, "start": "18:00", "end": "23:00", "target": {"kind": "all"}})
    # reload from disk
    st2 = schedules.Store(tmp_path)
    assert len(st2.schedules) == 1 and st2.schedules[0]["time"] == "07:30"
    assert st2.away["enabled"] is True and st2.away["start"] == "18:00"
    st2.delete(s["id"])
    assert schedules.Store(tmp_path).schedules == []
