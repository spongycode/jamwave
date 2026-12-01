#!/usr/bin/env bash
# Deploys the sync server code from this checkout to the VM: copies it, runs the tests there, and
# restarts the services. Restarting ends live rooms for a few seconds (clients reconnect).
#
#   JAMWAVE_SSH_KEY=~/.ssh/my-vm-key JAMWAVE_VM_HOST=ubuntu@<vm-ip> server/deploy/deploy.sh
#
# The VM must have been set up once with setup.sh.
set -euo pipefail

KEY="${JAMWAVE_SSH_KEY:?Set JAMWAVE_SSH_KEY to the SSH private key for the VM}"
VM="${JAMWAVE_VM_HOST:?Set JAMWAVE_VM_HOST, e.g. ubuntu@<vm-ip>}"
SERVER="$(cd "$(dirname "$0")/.." && pwd)"
SSH=(ssh -i "$KEY" -o ConnectTimeout=15)
SCP=(scp -i "$KEY" -o ConnectTimeout=15)

echo "==> Local tests"
if command -v uv > /dev/null; then
  RUN_TESTS=(uv run --quiet --with-requirements requirements.txt pytest -q)
else
  RUN_TESTS=(python3 -m pytest -q)  # needs: pip install -r server/requirements.txt
fi
(cd "$SERVER" && "${RUN_TESTS[@]}") || { echo "Local tests failed. Aborting." >&2; exit 1; }

echo "==> Copying to $VM"
"${SCP[@]}" "$SERVER"/main.py "$SERVER"/sync_core.py "$SERVER"/analytics.py "$SERVER"/stats.py "$SERVER"/bots.py "$SERVER"/requirements.txt "$VM:jamwave-server/"
"${SCP[@]}" "$SERVER"/tests/*.py "$VM:jamwave-server/tests/"
"${SCP[@]}" "$SERVER"/deploy/jamwave.service "$SERVER"/deploy/jamwave-bots.service "$VM:/tmp/"

echo "==> Installing, testing and restarting on the VM"
"${SSH[@]}" "$VM" bash -s << 'REMOTE'
set -euo pipefail
for unit in jamwave.service jamwave-bots.service; do
  sed -e "s#/home/ubuntu#$HOME#g" -e "s#^User=ubuntu#User=$(id -un)#" "/tmp/$unit" | sudo tee "/etc/systemd/system/$unit" > /dev/null
  rm -f "/tmp/$unit"
done
sudo systemctl daemon-reload
cd ~/jamwave-server
~/venv/bin/pip install --quiet -r requirements.txt
~/venv/bin/pytest -q
sudo systemctl restart jamwave.service
if systemctl is-enabled --quiet jamwave-bots.service 2> /dev/null; then sudo systemctl restart jamwave-bots.service; fi
sleep 2
systemctl is-active jamwave.service
curl -fsS http://127.0.0.1:8000/health && echo
REMOTE
echo "==> Deployed."
