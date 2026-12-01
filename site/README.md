# Site (Cloudflare Pages)

The static part of `jamwave.pages.dev`:

| Path | What |
|---|---|
| `index.html` | Landing page with the APK download and a link to the web player |
| `functions/join/[code].js` | Pages Function for `/join/:code` invite links: "Listen in browser" opens `/app/?join=CODE`; on Android it also tries the `jamwave://` app link |
| `join/index.html`, `_redirects` | Client-side fallback for `/join/*` |
| `.well-known/assetlinks.json` | Android App Links verification (release and debug signing certificates) |
| `_headers` | Content types and caching (`version.json` is never cached) |

The deployed site also serves the web player at `/app/` and its API at `/api/*` (built from `webapp/`), plus `version.json` and the APK for in-app updates. Those are build outputs and live only in the deploy folder, not in this repo.
