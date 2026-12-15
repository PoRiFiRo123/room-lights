#!/usr/bin/env bash
# One command for the Room Lights jobs on Frame, made to be typed on a phone over SSH.
#
# Install it once:
#   curl -fsSL https://raw.githubusercontent.com/PoRiFiRo123/room-lights/main/pi/lights.sh | bash
# Then:
#   lights app      put the Lights iPhone app on the phone (replaces Paisa Pulse in pi-sideload)
#   lights bulb     find the bulb, look inside it, try the known protocols; ends with a summary to screenshot
#   lights scan     list every Bluetooth device this Pi hears for 30 s (strongest first)
#   lights sniff    watch broadcasts live for 90 s while you use MyCrompton (for bulbs that never show in a scan)
#   lights send "<bytes>"   broadcast captured bytes (from lights sniff) to test them on the bulb
#   lights wizkey "<link>"   save the WiZ signing key from the WiZ app's local-integration export
#   lights start    run the Lights server on Frame now and on every boot (what the apps connect to, port 8090)
#   lights homeassistant  set up Home Assistant + Mosquitto so Siri (Apple Home) and Gemini (Google Home) can control the bulbs
#   lights update   get the newest version of this command
set -uo pipefail

URL="https://raw.githubusercontent.com/PoRiFiRo123/room-lights/main/pi/lights.sh"
REPO="https://github.com/PoRiFiRo123/room-lights"
HOME_DIR="$HOME/room-lights"
PS="$HOME/.pi-sideload"
B=$'\e[1m'; G=$'\e[32m'; R=$'\e[31m'; Y=$'\e[33m'; N=$'\e[0m'
say()  { echo; echo "${B}==> $*${N}"; }
ok()   { echo "${G}✓ $*${N}"; }
bad()  { echo "${R}✗ $*${N}"; }

install_self() {
  local tmp; tmp=$(mktemp)
  curl -fsSL "$URL" -o "$tmp" || { bad "Couldn't download. Is Frame online?"; exit 1; }
  # no password prompt: works when the command is piped in (curl | bash, clip | bash)
  if sudo -n true 2>/dev/null; then
    sudo install -m 755 "$tmp" /usr/local/bin/lights
  else
    mkdir -p "$HOME/.local/bin" && install -m 755 "$tmp" "$HOME/.local/bin/lights"
    grep -q 'local/bin' "$HOME/.bashrc" 2>/dev/null || echo 'export PATH="$HOME/.local/bin:$PATH"' >> "$HOME/.bashrc"
  fi
  rm -f "$tmp"
  ok "Installed. From now on just type:  ${B}lights app${N}  or  ${B}lights bulb${N}  (in a new login if it says not found)"
}

cmd_app() {
  [ -f "$PS/auto.py" ] || { bad "pi-sideload isn't set up on this Pi ($PS/auto.py missing)."; exit 1; }
  say "Switching the auto-installer to Lights"
  python3 - "$PS/config.json" <<'PY'
import json, os, sys
p = sys.argv[1]
c = json.load(open(p)) if os.path.exists(p) else {}
c.update(repo="PoRiFiRo123/room-lights", asset="Lights.ipa", app_name="Lights")
json.dump(c, open(p, "w"), indent=2)
PY
  rm -f "$PS/state.json"
  ok "Done. Frame will keep Lights signed and up to date from now on."
  echo
  echo "${Y}Before going on:${N}"
  echo "  1. Delete Paisa Pulse from the iPhone (hold the icon > Remove App > Delete App)."
  echo "  2. Keep the iPhone unlocked, on the home Wi-Fi."
  if [ -r /dev/tty ]; then read -rp "Press Enter when both are done... " _ </dev/tty 2>/dev/null || true; fi
  say "Installing Lights on the iPhone (takes a minute or two)"
  local before; before=$(wc -l < "$PS/auto.log" 2>/dev/null || echo 0)
  python3 "$PS/auto.py" --now
  local out; out=$(tail -n +"$((before + 1))" "$PS/auto.log" 2>/dev/null)
  if echo "$out" | grep -q "installed"; then
    ok "Lights is on the iPhone. Open it and enter:  http://$(hostname -I | awk '{print $1}'):8090"
  else
    bad "It didn't install. Screenshot this and send it to Claude:"
    echo "$out" | grep -v "^\s*$" | tail -8
  fi
}

ensure_repo() {
  if [ -d "$HOME_DIR/.git" ]; then
    git -C "$HOME_DIR" pull -q || true
  else
    say "Downloading Room Lights"
    git clone -q "$REPO" "$HOME_DIR" || { bad "Couldn't download the code."; exit 1; }
  fi
  cd "$HOME_DIR"
  if [ ! -x .venv/bin/python ]; then
    say "First-time setup (a few minutes)"
    sudo apt-get update -qq && sudo apt-get install -y -qq bluez python3-venv python3-dev libportaudio2 >/dev/null
    sudo rfkill unblock bluetooth || true
    sudo systemctl enable --now bluetooth >/dev/null 2>&1
    python3 -m venv .venv && .venv/bin/pip install -q --upgrade pip && .venv/bin/pip install -q -r requirements.txt \
      || { bad "Setup failed. Screenshot this and send it to Claude."; exit 1; }
    [ -f config.yaml ] || cp config.example.yaml config.yaml
    ok "Ready"
  fi
}

# Bulbs speak Bluetooth Low Energy; with classic Bluetooth on, BlueZ sometimes tries the classic way and fails
# (br-connection-profile-unavailable). Resets on reboot.
le_only() { sudo btmgmt power off >/dev/null && sudo btmgmt bredr off >/dev/null; sudo btmgmt power on >/dev/null; sleep 2; }

cmd_scan() {
  ensure_repo
  le_only
  say "Listening for 30 seconds (keep the bulb on, phone Bluetooth off)"
  .venv/bin/python scan.py -t 30
  echo "Screenshot this list and send it to Claude."
}

cmd_sniff() {
  ensure_repo
  le_only
  say "Have MyCrompton open on your phone (Bluetooth ON), near the bulb"
  .venv/bin/python sniff.py -t 90
  echo "Send Claude the lines that appeared while you tapped (or the saved file)."
}

cmd_send() {
  ensure_repo
  sudo btmgmt power on >/dev/null 2>&1
  sudo .venv/bin/python replay.py "$@" || exit 1
  sleep 1
  sudo .venv/bin/python replay.py --partial "$@"
}

cmd_wizkey() {
  ensure_repo
  .venv/bin/python wiz_key.py "$@" || exit 1
  sudo systemctl restart roomlights 2>/dev/null && ok "Lights server restarted with the key"
}

cmd_homeassistant() {
  ensure_repo
  # 1) Mosquitto: the little message bus Home Assistant and our bridge talk over, on localhost only.
  if ! systemctl is-active --quiet mosquitto 2>/dev/null; then
    say "Installing Mosquitto (the local message broker)"
    sudo apt-get update -qq && sudo apt-get install -y -qq mosquitto || { bad "Couldn't install Mosquitto."; exit 1; }
    printf 'listener 1883 127.0.0.1\nallow_anonymous true\n' | sudo tee /etc/mosquitto/conf.d/roomlights.conf >/dev/null
    sudo systemctl enable --now mosquitto >/dev/null 2>&1
    sudo systemctl restart mosquitto
  fi
  ok "Mosquitto is running on localhost:1883"

  # 2) Turn MQTT on in our config so the bridge publishes the bulbs for Home Assistant to find.
  cd "$HOME_DIR"
  .venv/bin/python - <<'PY'
import yaml
c = yaml.safe_load(open("config.yaml")) or {}
m = c.setdefault("mqtt", {}); m["enabled"] = True; m.setdefault("host", "localhost"); m.setdefault("port", 1883)
yaml.safe_dump(c, open("config.yaml", "w"), sort_keys=False)
PY
  sudo systemctl restart roomlights 2>/dev/null || true
  ok "Lights now publishes your bulbs to Home Assistant (scenes included)"

  # 3) Home Assistant itself (Docker). It's heavy on a Pi but a Pi 4 handles it.
  if ! command -v docker >/dev/null; then
    say "Installing Docker (needed to run Home Assistant)"
    curl -fsSL https://get.docker.com | sudo sh >/dev/null || bad "Couldn't install Docker."
    sudo usermod -aG docker "$USER" 2>/dev/null || true
  fi
  if command -v docker >/dev/null; then
    local docker="docker"; docker ps >/dev/null 2>&1 || docker="sudo docker"   # new group needs a fresh login
    if $docker ps -a --format '{{.Names}}' | grep -q '^homeassistant$'; then
      ok "Home Assistant container already exists (docker start homeassistant if it's stopped)"
    else
      say "Starting Home Assistant (first run downloads ~1 GB, give it a few minutes)"
      $docker run -d --name homeassistant --restart unless-stopped --network host \
        -v "$HOME/homeassistant:/config" -v /etc/localtime:/etc/localtime:ro \
        ghcr.io/home-assistant/home-assistant:stable >/dev/null \
        && ok "Home Assistant is starting" || bad "Couldn't start the Home Assistant container."
    fi
  else
    bad "Docker isn't installed, so I can't auto-start Home Assistant."
    echo "Install it with:  curl -fsSL https://get.docker.com | sudo sh   then run  lights homeassistant  again."
  fi

  local ip; ip=$(hostname -I | awk '{print $1}')
  echo
  echo "${B}Next, to finish Siri + Gemini:${N}"
  echo "  1. Open Home Assistant:  ${B}http://$ip:8123${N}  (give it 2-3 min the first time) and make an account."
  echo "  2. Settings > Devices & Services > Add Integration > ${B}MQTT${N}, broker ${B}localhost${N} port ${B}1883${N}."
  echo "     Your bulbs appear on their own."
  echo "  3. ${B}Siri:${N} Add Integration > ${B}HomeKit Bridge${N}, pick your lights. Then on the iPhone open the"
  echo "     Home app, add accessory, and scan the code HA shows. Now: \"Hey Siri, turn on Nishit Room.\""
  echo "  4. ${B}Gemini:${N} Settings > Home Assistant Cloud (free trial) > turn on Google Assistant, then link"
  echo "     Home Assistant in the Google Home app. Now: \"Hey Google, turn on Nishit Room.\""
}

cmd_start() {
  ensure_repo
  # web app on; MQTT on if a Mosquitto broker is running (system service or docker); real WiZ bulbs in Add bulb
  local mqtt=false
  if systemctl is-active --quiet mosquitto 2>/dev/null || (command -v docker >/dev/null && docker ps 2>/dev/null | grep -q mosquitto); then mqtt=true; fi
  .venv/bin/python - "$mqtt" <<'PY'
import sys, yaml
c = yaml.safe_load(open("config.yaml")) or {}
c.setdefault("mqtt", {})["enabled"] = sys.argv[1] == "true"
w = c.setdefault("web", {})
w["enabled"] = True
w["demo_scan"] = False
yaml.safe_dump(c, open("config.yaml", "w"), sort_keys=False)
PY
  say "Starting the Lights server"
  sed -e "s#__DIR__#$HOME_DIR#g" -e "s#__USER__#$USER#g" roomlights.service.in | sudo tee /etc/systemd/system/roomlights.service >/dev/null
  sudo systemctl daemon-reload && sudo systemctl enable -q roomlights && sudo systemctl restart roomlights
  # a Pi can take a while to load everything the first time
  local up=""
  for _ in $(seq 1 30); do
    if curl -fs -o /dev/null http://localhost:8090/; then up=1; break; fi
    sleep 2
  done
  if [ -n "$up" ]; then
    ok "Running. In the app use:  http://frame.local:8090  (or http://$(hostname -I | awk '{print $1}'):8090)"
  else
    bad "It didn't start. Screenshot this and send it to Claude:"
    sudo systemctl status roomlights --no-pager -n 0 | head -6
    sudo journalctl -u roomlights -b -n 15 --no-pager
  fi
}

cmd_bulb() {
  ensure_repo
  # the bulb takes one connection at a time
  sudo systemctl stop roomlights 2>/dev/null || true
  le_only
  echo
  echo "${Y}First: fully close the MyCrompton app on your phone (swipe it away).${N}"
  echo "Have the bulb's wall switch within reach."
  say "Step 1 of 3: finding the bulb"
  local log; log=$(mktemp)
  .venv/bin/python scan.py --diff -t 15 </dev/tty | tee "$log"
  local addr; addr=$(grep -A2 "most likely the bulb" "$log" | grep -oE '([0-9A-F]{2}:){5}[0-9A-F]{2}' | head -1)
  if [ -z "$addr" ]; then
    bad "No bulb found. Turn Bluetooth OFF on your phone (Settings > Bluetooth, not Control Centre),"
    bad "make sure Frame is in the same room as the bulb, and run it again."
    bad "Still nothing? Remove the bulb in MyCrompton (or switch it off and on 5 times to reset it)."
    exit 1
  fi
  ok "Bulb: $addr"
  local scanline; scanline=$(grep -A3 "^$addr" "$log")

  say "Step 2 of 3: looking inside it"
  .venv/bin/python scan.py --dump "$addr" | tee "$log.dump"
  local report="reports/${addr//:/}.json"

  say "Step 3 of 3: trying known bulb protocols"
  echo "Watch the bulb. After each try, answer y if it turned RED, or just press Enter if not."
  .venv/bin/python probe.py "$addr" --try-known </dev/tty | tee "$log.probe"

  say "Summary — screenshot this and send it to Claude"
  echo "$scanline"
  grep -E "^Service|writable|notify" "$log.dump" | sed 's/  <-- writable, candidate for commands/  (W)/' | head -24
  if grep -q "Found it" "$log.probe"; then
    grep -A3 "Found it" "$log.probe"
  else
    echo "Known protocols: none turned it red"
  fi
  echo "Full report saved: $HOME_DIR/$report"
  sudo systemctl start roomlights 2>/dev/null || true
}

case "${1:-}" in
  app) cmd_app ;;
  bulb) cmd_bulb ;;
  start) cmd_start ;;
  homeassistant|ha) cmd_homeassistant ;;
  scan) cmd_scan ;;
  sniff) cmd_sniff ;;
  send) shift; cmd_send "$@" ;;
  wizkey) shift; cmd_wizkey "$@" ;;
  update|"") install_self ;;
  *) echo "Usage: lights app | lights bulb | lights scan | lights sniff | lights send "<bytes>" | lights start | lights homeassistant | lights update" ;;
esac
