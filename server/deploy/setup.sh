#!/usr/bin/env bash
# One-time setup of a JamWave sync server on a fresh Ubuntu VM (22.04 or 24.04). Safe to re-run.
#
# On the VM:
#   git clone https://github.com/spongycode/jamwave.git
#   bash jamwave/server/deploy/setup.sh <hostname> [bot-room-code]
#
#   <hostname>       the public name for this server, e.g. 1-2-3-4.sslip.io for IP 1.2.3.4
#   [bot-room-code]  optional: also run the room bots in this private room (3-8 letters/digits)
#
# It installs Python and Caddy, copies the server into ~/jamwave-server, installs the systemd
# services, opens ports 80 and 443 in the VM firewall, and starts everything. Your cloud
# provider's own firewall (e.g. an OCI security list) must allow TCP 80 and 443 too; port 8000
# stays private (the server listens on localhost only).
set -euo pipefail

HOSTNAME_ARG="${1:-}"
BOT_ROOM="${2:-}"
if [[ -z "$HOSTNAME_ARG" || ! "$HOSTNAME_ARG" =~ ^[A-Za-z0-9.-]+$ ]]; then
  echo "Usage: $0 <hostname> [bot-room-code]   e.g. $0 1-2-3-4.sslip.io" >&2
  exit 1
fi
if [[ -n "$BOT_ROOM" && ! "$BOT_ROOM" =~ ^[A-Za-z0-9]{3,8}$ ]]; then
  echo "Bot room code must be 3-8 letters or digits" >&2
  exit 1
fi

REPO_SERVER="$(cd "$(dirname "$0")/.." && pwd)"
APP_DIR="$HOME/jamwave-server"
VENV="$HOME/venv"
RUN_USER="$(id -un)"

step() { printf '\n==> %s\n' "$*"; }

step "Installing packages (Python, firewall persistence, Caddy)"
sudo apt-get update -y
sudo DEBIAN_FRONTEND=noninteractive apt-get install -y python3-venv python3-pip curl gnupg \
  debian-keyring debian-archive-keyring apt-transport-https iptables-persistent
if ! command -v caddy > /dev/null; then
  # Caddy's official Debian/Ubuntu repository (https://caddyserver.com/docs/install).
  curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/gpg.key' \
    | sudo gpg --dearmor --yes -o /usr/share/keyrings/caddy-stable-archive-keyring.gpg
  curl -1sLf 'https://dl.cloudsmith.io/public/caddy/stable/debian.deb.txt' \
    | sudo tee /etc/apt/sources.list.d/caddy-stable.list > /dev/null
  sudo apt-get update -y
  sudo apt-get install -y caddy
fi

step "Copying the server to $APP_DIR"
mkdir -p "$APP_DIR/tests"
cp "$REPO_SERVER"/main.py "$REPO_SERVER"/sync_core.py "$REPO_SERVER"/analytics.py "$REPO_SERVER"/stats.py "$REPO_SERVER"/bots.py "$REPO_SERVER"/requirements.txt "$APP_DIR/"
cp "$REPO_SERVER"/tests/*.py "$APP_DIR/tests/"

step "Python environment in $VENV"
[[ -x "$VENV/bin/python" ]] || python3 -m venv "$VENV"
"$VENV/bin/pip" install --quiet --upgrade pip
"$VENV/bin/pip" install --quiet -r "$APP_DIR/requirements.txt"
(cd "$APP_DIR" && "$VENV/bin/pytest" -q)

step "systemd services"
# The unit files assume user "ubuntu" and /home/ubuntu; adapt them to this user and home.
for unit in jamwave.service jamwave-bots.service; do
  sed -e "s#/home/ubuntu#$HOME#g" -e "s#^User=ubuntu#User=$RUN_USER#" "$REPO_SERVER/deploy/$unit" \
    | sudo tee "/etc/systemd/system/$unit" > /dev/null
done
sudo systemctl daemon-reload
sudo systemctl enable --now jamwave.service
sudo systemctl restart jamwave.service

if [[ -n "$BOT_ROOM" ]]; then
  echo "JAMWAVE_BOT_ROOM=${BOT_ROOM^^}" > "$HOME/jamwave-bots.env"
  chmod 600 "$HOME/jamwave-bots.env"
  sudo systemctl enable --now jamwave-bots.service
  sudo systemctl restart jamwave-bots.service
else
  echo "(No bot room given: room bots not started.)"
fi

step "Caddy for https://$HOSTNAME_ARG"
sed -e "s#SYNC_HOSTNAME#$HOSTNAME_ARG#" "$REPO_SERVER/deploy/Caddyfile.example" | sudo tee /etc/caddy/Caddyfile > /dev/null
sudo systemctl enable --now caddy
sudo systemctl reload caddy

step "Opening ports 80 and 443 in the VM firewall"
# Many cloud Ubuntu images (OCI's included) ship iptables rules that reject everything but SSH.
for port in 80 443; do
  if ! sudo iptables -C INPUT -p tcp -m state --state NEW --dport "$port" -j ACCEPT 2> /dev/null; then
    sudo iptables -I INPUT -p tcp -m state --state NEW --dport "$port" -j ACCEPT
  fi
done
sudo netfilter-persistent save

step "Checking"
sleep 2
curl -fsS http://127.0.0.1:8000/health && echo
systemctl is-active jamwave.service caddy
echo
echo "Done. From your own machine, check: curl https://$HOSTNAME_ARG/health"
echo "(The first https request can take a few seconds while Caddy gets the certificate.)"
echo "Then point the apps at it: set syncServerUrl in site/config.json to https://$HOSTNAME_ARG"
echo "and cut a release (see docs/OPERATIONS.md)."
