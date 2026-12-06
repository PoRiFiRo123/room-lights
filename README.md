# Room Lights

Controls Crompton Immensa Bluetooth bulbs from **Frame** (Pi 4), and replaces the MyCrompton app.
It has its own phone web app (rooms, colour, white, brightness, music sync, **Add bulb**), and every
bulb also shows up in **Home Assistant** for scenes, schedules and voice.

**Phone app:** open `http://<frame-ip>:8090` on your phone, then use Share/menu > **Add to Home screen**.
New bulbs are added from the app: tap **Add bulb**, pick it from the scan, it blinks, then name it and choose a room. No code or config.

```
Bulbs  <-- Bluetooth -->  bridge.py on Frame  <-- MQTT -->  Home Assistant  -->  phone / voice / automations
                                ^
                       mic or loopback audio (music mode)
```

| File | What it does |
|---|---|
| `bridge.py` | The always-on bridge. Serves the web app and shows each bulb in Home Assistant as a light with a `music` effect. |
| `web/` + `roomlights/web.py` | The phone web app and its API. |
| `bulbs.yaml` | Your bulbs, written by the web app's Add / Rename / Remove. |
| `scan.py` | Finds the bulb and lists what's inside it (`--diff`, `--dump`). |
| `probe.py` | Tests bytes by hand: `--try-known` for clone protocols, `--char` for an interactive shell. |
| `snoop_parse.py` | Reads an Android Bluetooth snoop log and shows exactly what the MyCrompton app sent. |
| `profiles/crompton-immensa.yaml` | The one file you fill in once the protocol is known. |
| `config.yaml` | MQTT, web, defaults and music settings (created from `config.example.yaml`). |

---

## Part A: before the bulb arrives (do it now)

```bash
cd ~ && git clone <your repo> room-lights && cd room-lights    # or unzip
bash setup.sh                 # Bluetooth, Python env, Docker, Home Assistant + Mosquitto
```
If Docker was just installed, log out and in, then run `docker compose up -d`.

1. Open `http://<frame-ip>:8123` and create your Home Assistant account. The first start takes a few minutes on a Pi.
2. **Settings > Devices & services > Add integration > MQTT**, broker `localhost`, port `1883`.
3. Run `.venv/bin/python bridge.py` and open `http://<frame-ip>:8090` on your phone.
   Tap **Add bulb**. The scan includes 3 **demo** bulbs (`web.demo_scan: true`), so you can try the
   full flow now. Added bulbs appear in Home Assistant automatically, and when you control one, a
   coloured block in the terminal follows.
4. Set the effect to **music**. With `music.device: demo` it pulses to a test beat.
   To test with a real microphone, plug in a USB mic, run `.venv/bin/python -m sounddevice`, and
   put its name in `config.yaml`.
5. When you're happy: `bash setup.sh --service` makes it start on boot (`journalctl -u roomlights -f`).
6. Push the folder to a private GitHub repo (`.gitignore` already skips secrets and HA data).

You can also test without Home Assistant:
```bash
mosquitto_pub -t roomlights/bulb1/set -m '{"state":"ON","color":{"r":255,"g":0,"b":80}}'
```

## Part B: the day the bulb arrives

Screw it in, pair it once in **MyCrompton** to check it works, then **close the app**. A bulb
accepts only one Bluetooth connection at a time, so stop the bridge too (`sudo systemctl stop roomlights`).

**Step 1. Quick check: is it Tuya inside?** Try adding it in the **Smart Life** app. If it pairs,
tell Claude, because then there's a shortcut.

**Step 2. Find it and look inside**
```bash
.venv/bin/python scan.py --diff          # switch off, Enter, switch on, Enter -> shows the bulb
.venv/bin/python scan.py --dump AA:BB:CC:DD:EE:FF
```
Read the `hint:` lines. "Good sign" means simple and doable. "Mesh" means harder.
The dump is saved in `reports/`; send it to Claude.

**Step 3. Try the known clone protocols (2 minutes)**
```bash
.venv/bin/python probe.py AA:BB:CC:DD:EE:FF --try-known
```
If the bulb turns red, you have `write_char` and the colour format. Skip to step 5.

**Step 4. Record what the app sends (if step 3 didn't work)**
1. Android: **Settings > Developer options > Enable Bluetooth HCI snoop log**, then toggle Bluetooth off and on.
2. Open MyCrompton and do these **slowly, in order**: on, off, on, red, green, blue,
   brightness 10%, brightness 100%, warm white, cool white. Write the order down.
3. Get the log: `adb bugreport bug.zip`, then unzip and find `btsnoop_hci.log` (under `FS/data/misc/bluetooth/logs/`).
   No adb? On many phones it's in the bug report shared from Developer options.
   (iPhone needs a Mac and Apple's PacketLogger instead.)
4. Copy it to Frame and run:
   ```bash
   .venv/bin/python snoop_parse.py btsnoop_hci.log --summary
   .venv/bin/python snoop_parse.py btsnoop_hci.log
   ```
   `^^` marks the bytes that changed since the previous write. Colour bytes are usually 3 in a row.

**Step 5. Prove it from the Pi**
```bash
.venv/bin/python probe.py AA:BB:CC:DD:EE:FF --char <write_char uuid>
bulb> 56ff000000f0aa        # paste a packet from the log, and the bulb should obey
```
Fill in `profiles/crompton-immensa.yaml`, then test the templates in the same shell: `rgb 0 255 0`, `on`, `off`, `bri 20`, `white 3000 80`.

**Step 6. Switch to real bulbs.** In `config.yaml`, set `defaults.driver: template` and `web.demo_scan: false`.
Fill the `match:` section of the profile (name, manufacturer ID or service from the dump) so the scan
labels Crompton bulbs as **bulb** and hides everything else. Restart (`sudo systemctl restart roomlights`),
remove the demo bulbs in the app, and **Add bulb** again. From now on every new bulb is added from the app.

New bulb won't show up? It may still be paired to MyCrompton. Remove it there or factory-reset it
(usually by switching it on and off 5 times), and keep the app closed.

If you see encrypted mesh traffic that won't replay, stop there. Use Wi-Fi bulbs for the
rest of the room. Home Assistant controls them alongside this one.

## Part C: after it works

- **Whole room:** the web app already groups by room. In Home Assistant, **Settings > Helpers > Group > Light group**
  does the same there, and scenes and schedules (sunset, bedtime) live in HA too.
- **Away from home:** add `lights.nishitrk.tech -> http://localhost:8090` to Frame's Cloudflare tunnel behind
  Cloudflare Access, the same way as your other subdomains.
- **Music with your speakers:** turn on the `music` effect on the group, and every bulb follows the same analyser.
  `hue_spread: 0.15` gives each bulb its own colour. If Frame itself plays the music (for
  example Spotify Connect on the Pi), capture it with an ALSA loopback instead of a mic, which gives a cleaner beat.
- **Voice:** Alexa or Google through Home Assistant Cloud (paid), or a free manual setup. Ask Claude when you get there.
- **Frame dashboard:** HA's REST API or MQTT can add a lights tile to the frame.
- **Another room:** a ₹400 ESP32 running ESPHome can relay Bluetooth to Frame from out of range.

## Limits to know

- Bluetooth range is about 10 m through walls, and less through concrete. Keep Frame in or next to the room.
- One connection per bulb: while the bridge holds it, MyCrompton can't connect. The web app replaces it.
- Music mode sends 10–20 colour updates a second. That's fine for pulses but not frame-perfect.
- The wall switch must stay on.
