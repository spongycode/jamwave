# Operations and handover

How the hosted JamWave is run, and how to take it over. Account names, key files and passwords are **not** in this repo; the current owner hands them over privately (see "Handing over").

## What runs where

| Piece | Where | Deployed by |
|---|---|---|
| Sync server (`server/`) + room bots | One Ubuntu VM, behind Caddy at `https://140-238-245-51.sslip.io` | `server/deploy/deploy.sh` (first time: `setup.sh`), see [SELF_HOSTING.md](SELF_HOSTING.md) |
| Website: landing page, invite pages, web player, API, `version.json`, `config.json` | Cloudflare Pages project `jamwave` (`jamwave.pages.dev`), published from a private deploy repo | The [Release workflow](../.github/workflows/release.yml) on a `vX.Y.Z` tag |
| Android APKs | GitHub releases of this repo (`jamwave.apk` + `jamwave-vX.Y.Z.apk`) | Same Release workflow |

Rooms live only in the server's memory; a restart ends them (clients reconnect and rooms are recreated). There is no database and no user data to back up.

## Everyday tasks

**Release (apps + website):** push a tag on `main`, or create a release with a new tag in the GitHub UI. See [RELEASING.md](RELEASING.md). The workflow tests, signs, publishes the APK and deploys the website.

**Deploy a server change:**

```bash
JAMWAVE_SSH_KEY=<path to VM key> JAMWAVE_VM_HOST=ubuntu@<vm-ip> server/deploy/deploy.sh
```

**Move the sync server (new VM or new IP):**
1. Set up the new VM with `setup.sh` (keep the old one running).
2. Change `syncServerUrl` in [`site/config.json`](../site/config.json) to the new `https://` address and cut a release. Apps (Android 0.3.5+, web) read it at their next start and use it for the next room.
3. After a few days, retire the old VM.

**Room bots:** `sudo systemctl stop|start|restart jamwave-bots` on the VM; the room code is in `~/jamwave-bots.env`.

**Logs:** `journalctl -u jamwave -f` and `journalctl -u jamwave-bots -f` on the VM.

**Health:** `curl https://140-238-245-51.sslip.io/health` and `https://jamwave.pages.dev/version.json`.

**Usage stats:** the server writes anonymous events to `~/jamwave-events/` (one JSON line per join, leave, command or rejection; daily files kept 90 days). No IPs, names or song titles; room codes and device ids are salted hashes. Summaries on the VM:

```bash
~/venv/bin/python ~/jamwave-server/stats.py            # last 14 days, room bots left out
~/venv/bin/python ~/jamwave-server/stats.py --today    # hour by hour (UTC), handy on launch day
~/venv/bin/python ~/jamwave-server/stats.py --days 60 --github   # plus APK downloads per release
```

Logging is on because [`jamwave.service`](../server/deploy/jamwave.service) sets `JAMWAVE_EVENTS_DIR`; remove that line to turn it off. Website visits (pages, countries, referrers) come from Cloudflare Web Analytics on the `jamwave` Pages project (Workers & Pages → jamwave → Metrics), which uses no cookies.

## Secrets and access (where they live, never their values)

| What | Where | Used for |
|---|---|---|
| Android release keystore + passwords | Owner's machine, and the GitHub environment `release` (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`) | Signing releases. **Losing it means existing installs can't update**; keep an offline backup. |
| Website deploy key | Write deploy key on the private Pages deploy repo; private half in the `release` environment as `WEB_DEPLOY_KEY` | The Release workflow publishing the site |
| VM SSH key | Owner's machine | `deploy.sh`, maintenance |
| GitHub repo admin | Repository owner | Tags (only admins may create `v*` tags), environments, secrets |
| Cloudflare account | Owner | The Pages project and its Git connection |
| Cloud (VM) account | Owner | The VM, its firewall rules and public IP |

## Handing over

Give the new maintainer, privately:
1. **GitHub:** admin on this repo and on the private Pages deploy repo (or transfer both).
2. **Cloudflare:** access to the account that owns the `jamwave` Pages project (or move the project).
3. **Cloud account / VM:** access to the VM's account, or their SSH public key added to `~/.ssh/authorized_keys` on the VM.
4. **Android signing key:** the keystore file and its passwords, over a secure channel. Without it, they can't ship updates to existing installs.
5. **Bot room code**, if they should see the bot room.

Then have them: run `deploy.sh` once, cut a test release, and rotate anything that was shared insecurely (a new website deploy key is cheap: see RELEASING.md).

## Known limits

- One VM, in-memory rooms: a restart ends rooms; a lost VM needs `setup.sh` on a new one plus a `config.json` update.
- Cloudflare's free plan allows 100,000 Function requests a day across `/api/*`; past that, search and playlists pause until the daily reset (no charges).
- The VM's current public IP is ephemeral: safe across stop/start, lost if the VM is terminated. Never terminate it before a replacement is live.
