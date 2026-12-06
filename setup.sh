#!/usr/bin/env bash
# Room Lights setup for Frame (Raspberry Pi OS Lite, Pi 4).
#   bash setup.sh            install everything
#   bash setup.sh --service  also install + start the bridge as a systemd service
set -euo pipefail
cd "$(dirname "$0")"
DIR="$(pwd)"

echo "==> System packages"
sudo apt-get update -qq
sudo apt-get install -y -qq bluez python3-venv python3-dev libportaudio2 mosquitto-clients

echo "==> Bluetooth on"
sudo rfkill unblock bluetooth || true
sudo systemctl enable --now bluetooth
# Let the bridge use Bluetooth without root.
sudo usermod -aG bluetooth "$USER" || true

echo "==> Python environment"
python3 -m venv .venv
.venv/bin/pip install -q --upgrade pip
.venv/bin/pip install -q -r requirements.txt

[ -f config.yaml ] || cp config.example.yaml config.yaml
mkdir -p mosquitto/data mosquitto/log ha-config reports

echo "==> Docker"
if ! command -v docker >/dev/null; then
  curl -fsSL https://get.docker.com | sh
  sudo usermod -aG docker "$USER"
  echo "   Docker installed. Log out and back in (or reboot), then run: docker compose up -d"
else
  docker compose up -d
fi

if [ "${1:-}" = "--service" ]; then
  echo "==> systemd service"
  sed -e "s#__DIR__#$DIR#g" -e "s#__USER__#$USER#g" roomlights.service.in \
    | sudo tee /etc/systemd/system/roomlights.service >/dev/null
  sudo systemctl daemon-reload
  sudo systemctl enable --now roomlights
  echo "   Logs: journalctl -u roomlights -f"
fi

IP=$(hostname -I | awk '{print $1}')
cat <<EOF

Done.
  1. Home Assistant:  http://$IP:8123  (first start takes a few minutes; create your account)
  2. In HA: Settings > Devices & services > Add integration > MQTT > broker: localhost, port 1883
  3. Start the bridge:  .venv/bin/python bridge.py
  4. Phone app:  http://$IP:8090  -> Add to Home screen -> Add bulb (demo bulbs work today)
EOF
