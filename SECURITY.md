# Security

JamWave runs a public sync server and a public web player, so security reports are very welcome.

**Please don't open a public issue for a vulnerability.** Instead, use GitHub's private
[security advisory](https://github.com/spongycode/jamwave/security/advisories/new) form for this repository.

Useful to include: what you found, how to reproduce it, and what an attacker could do with it.
I'll reply as soon as I can; this is a hobby project, so please allow a few days.

In scope: the sync server (`server/`), the web player and its API (`webapp/`), the site and invite pages (`site/`),
and the Android app (`android/`), including the in-app updater.

Out of scope: rate limits being reachable by many legitimate users, and YouTube's own behaviour.
