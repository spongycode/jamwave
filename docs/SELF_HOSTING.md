# Running your own sync server

The sync server is small: one Python process that keeps rooms in memory, behind Caddy for https. Any Ubuntu 22.04/24.04 VM works (an Oracle Cloud "Always Free" VM is enough).

## 1. The VM

- Open **TCP 22, 80 and 443** in your cloud provider's firewall (on Oracle Cloud: the VCN's security list). Port 8000 stays closed; the server only listens on localhost.
- Give it a public IP. On Oracle Cloud, prefer a **reserved** public IP for a new VM: an ephemeral IP survives stop/start but is lost if the VM is terminated, and an existing ephemeral IP can't be converted later.
- Pick a hostname. Without a domain, use [sslip.io](https://sslip.io): a VM at `1.2.3.4` is `1-2-3-4.sslip.io`. With a domain, point an A record (e.g. `sync.example.com`) at the IP.

## 2. Install (once)

On the VM:

```bash
git clone https://github.com/spongycode/jamwave.git
bash jamwave/server/deploy/setup.sh 1-2-3-4.sslip.io            # add a room code as a 2nd argument to also run the room bots
```

[`server/deploy/setup.sh`](../server/deploy/setup.sh) installs Python and Caddy, copies the server to `~/jamwave-server`, creates `~/venv`, runs the tests, installs the systemd services ([`jamwave.service`](../server/deploy/jamwave.service), [`jamwave-bots.service`](../server/deploy/jamwave-bots.service)), writes the Caddy config from [`Caddyfile.example`](../server/deploy/Caddyfile.example), opens ports 80/443 in the VM's own iptables (many cloud images block them by default), and starts everything. It is safe to re-run.

Check from your machine: `curl https://1-2-3-4.sslip.io/health`.

## 3. Use it

- **Your own build of the apps:** set `syncServerUrl` in `site/config.json` (the website), and `defaultSyncServerUrl` in `android/app/build.gradle.kts` / `DEFAULT_SERVER_URL` in `webapp/src/lib/links.ts` (the built-in fallbacks).
- **The official apps:** share an invite link with `?server=https://your-host` (`https://jamwave.pages.dev/join/CODE?server=https://your-host`). The apps ask before joining a room on another server and never make it their default.

## Updating the code later

From a checkout on your own machine:

```bash
JAMWAVE_SSH_KEY=~/.ssh/your-vm-key JAMWAVE_VM_HOST=ubuntu@<vm-ip> server/deploy/deploy.sh
```

It runs the tests locally and on the VM, then restarts the services (live rooms reconnect within seconds).

## Limits and settings

Abuse limits (rooms, members, connections and new rooms per network, message rate and size) are environment variables; see the top of [`server/main.py`](../server/main.py) and [ARCHITECTURE.md](ARCHITECTURE.md). `JAMWAVE_WEB_URL` sets where `/` and `/join/:code` on the server redirect (default `https://jamwave.pages.dev`).
