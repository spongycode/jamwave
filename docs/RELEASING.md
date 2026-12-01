# Releasing

A release is one tag:

```bash
git tag v0.3.4 && git push origin v0.3.4
```

Or from the GitHub UI: **Releases → Draft a new release → Choose a tag →** type `v0.3.4` → **Create new tag on publish** (target `main`), tick **Set as a pre-release**, and **Publish release**. Any notes written there are kept below the generated changelog. The workflow attaches the APKs and then marks it as the latest release; publishing it as a pre-release first means the download link never points at a release that doesn't have its APK yet.

The tag must be on `main` and look like `vX.Y.Z` (each part 0–99). The [Release workflow](../.github/workflows/release.yml) then:

1. runs the server, web and Android tests (any failure stops the release);
2. builds the Android APK as version X.Y.Z (version code `X*10000 + Y*100 + Z`), signs it, and checks that it is signed with the release certificate;
3. writes the changelog from the commit subjects since the previous tag;
4. creates the GitHub release with `jamwave.apk` (stable name, used by the website) and `jamwave-vX.Y.Z.apk`;
5. builds the website (landing page, invite pages, web player, API) with a `version.json` for in-app updates, and pushes it to the Cloudflare Pages deploy repo, which publishes it.

## Where the APK comes from

- `jamwave.pages.dev/downloads/jamwave-latest.apk` redirects to the latest GitHub release asset `jamwave.apk` (`site/_redirects`).
- The in-app updater reads `jamwave.pages.dev/version.json` (version, SHA-256, size), downloads through that same path and verifies the SHA-256, the size and the signing certificate before installing.

## One-time setup (repository owner)

All secrets live in a GitHub **Environment** called `release`, limited to release tags:

1. **Settings → Environments → New environment:** `release`. Under *Deployment branches and tags*, choose *Selected branches and tags* and add the tag rule `v*.*.*`.
2. **Environment secrets** in `release`:
   - `ANDROID_KEYSTORE_BASE64`: the release keystore, base64-encoded (`base64 -i release.jks`).
   - `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`: from the keystore.
   - `WEB_DEPLOY_KEY`: the private half of an SSH key whose public half is a **write** deploy key on the Pages deploy repo.
3. **Settings → Rules → Rulesets → New tag ruleset:** target `v*`, restrict creations, updates and deletions, with only repository admins allowed to bypass. So only the owner can cut a release.

The release certificate's SHA-256 is pinned in the workflow (`RELEASE_CERT_SHA256`); a build signed with any other key fails before anything is published.
