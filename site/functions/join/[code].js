function escapeHtml(raw) {
  return String(raw)
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

export async function onRequestGet(context) {
  const rawCode = String(context.params.code || "");
  const cleanCode = rawCode.toUpperCase().replace(/[^A-Z0-9]/g, "").slice(0, 8);

  if (cleanCode.length < 3) {
    return new Response(
      "<!doctype html><html><body style='background:#FAF8F5;color:#18181B;font-family:sans-serif;padding:32px;'>Invalid JamWave room link.</body></html>",
      { status: 400, headers: { "Content-Type": "text/html; charset=utf-8" } }
    );
  }

  let version = "";
  let apkUrl = "/downloads/jamwave-latest.apk";
  try {
    const manifestUrl = new URL("/version.json", context.request.url);
    const res = await context.env.ASSETS.fetch(manifestUrl);
    if (res.ok) {
      const data = await res.json();
      if (data && data.latestVersionName) version = String(data.latestVersionName);
      if (data && data.apkUrl) apkUrl = String(data.apkUrl);
    }
  } catch (_) {}

  const reqUrl = new URL(context.request.url);
  const customServer = reqUrl.searchParams.get("server");
  let apiBase = "https://140-238-245-51.sslip.io";
  if (customServer) {
    try {
      const parsed = new URL(customServer);
      if (parsed.protocol === "https:") apiBase = parsed.origin;
    } catch (_) {}
  }

  let ogTitle = `Join JamWave Room ${cleanCode}`;
  let ogDesc = "Tap to listen together in sync on JamWave.";
  let ogImage = "https://jamwave.pages.dev/og.png";
  let ogAlt = "JamWave: listen together, in sync";
  try {
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), 800);
    const roomRes = await fetch(`${apiBase}/rooms/${cleanCode}`, { signal: ctrl.signal });
    clearTimeout(timer);
    if (roomRes.ok) {
      const info = await roomRes.json();
      const count = Number(info?.memberCount || 0);
      const countLabel = count > 0 ? `${count} listening • ` : "";
      if (info?.isPublic && info?.trackTitle) {
        const track = info.trackArtist ? `${info.trackTitle} · ${info.trackArtist}` : String(info.trackTitle);
        ogTitle = `${track} — JamWave`;
        ogDesc = `${countLabel}Live public room ${cleanCode} • Tap to join in sync.`;
        const vid = String(info.videoId || "");
        if (/^[A-Za-z0-9_-]{6,20}$/.test(vid)) {
          ogImage = `https://i.ytimg.com/vi/${vid}/hqdefault.jpg`;
          ogAlt = `${track} on JamWave`;
        }
      } else if (count > 0) {
        ogDesc = `${countLabel}Tap to join in sync on JamWave.`;
      }
    }
  } catch (_) {}

  const safeOgTitle = escapeHtml(ogTitle);
  const safeOgDesc = escapeHtml(ogDesc);
  const safeOgImage = escapeHtml(ogImage);
  const safeOgAlt = escapeHtml(ogAlt);

  const deepLink = customServer
    ? `jamwave://join/${cleanCode}?server=${encodeURIComponent(customServer)}`
    : `jamwave://join/${cleanCode}`;

  const webLink = customServer
    ? `/app/?join=${cleanCode}&server=${encodeURIComponent(customServer)}`
    : `/app/?join=${cleanCode}`;
  const safeWebLink = escapeHtml(webLink);
  const jsonWebLink = JSON.stringify(webLink);

  const safeVersion = escapeHtml(version);
  const safeApkUrl = escapeHtml(apkUrl);
  const safeDeepLink = escapeHtml(deepLink);
  const jsonDeepLink = JSON.stringify(deepLink);
  const downloadFilename = safeVersion ? `jamwave-v${safeVersion}.apk` : "jamwave-latest.apk";
  const downloadLabel = safeVersion ? `Don't have the app? Download v${safeVersion}` : "Don't have the app? Download APK";

  const html = `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>${safeOgTitle}</title>
  <link rel="icon" type="image/svg+xml" href="/favicon.svg" />
  <link rel="apple-touch-icon" href="/favicon.svg" />
  <meta property="og:title" content="${safeOgTitle}" />
  <meta property="og:description" content="${safeOgDesc}" />
  <meta property="og:image" content="${safeOgImage}" />
  <meta property="og:image:width" content="1200" />
  <meta property="og:image:height" content="630" />
  <meta property="og:image:alt" content="${safeOgAlt}" />
  <meta name="twitter:card" content="summary_large_image" />
  <meta name="twitter:title" content="${safeOgTitle}" />
  <meta name="twitter:description" content="${safeOgDesc}" />
  <meta name="twitter:image" content="${safeOgImage}" />
  <script>
    (function() {
      try {
        var saved = localStorage.getItem("jamwave_theme");
        var dark = saved ? saved === "dark" : window.matchMedia("(prefers-color-scheme: dark)").matches;
        document.documentElement.dataset.theme = dark ? "dark" : "light";
      } catch (e) {}
    })();
  </script>
  <style>
    :root {
      --bg: #FAF8F5; --card: #FFFFFF; --card-2: #F2EFE9; --border: #E6E2DA;
      --text: #18181B; --muted: #63636E; --accent: #E11D48;
      --mint: #059669; --mint-tint: rgba(5,150,105,0.10); --mint-border: rgba(5,150,105,0.25);
      --glow: rgba(225,29,72,0.09); --shadow: 0 22px 60px rgba(24,24,27,0.08);
      color-scheme: light;
    }
    [data-theme="dark"] {
      --bg: #111113; --card: #1A1A1F; --card-2: #222228; --border: #2C2C35;
      --text: #F4F4F5; --muted: #A1A1AA; --accent: #F43F5E;
      --mint: #10B981; --mint-tint: rgba(16,185,129,0.12); --mint-border: rgba(16,185,129,0.28);
      --glow: rgba(244,63,94,0.16); --shadow: 0 28px 72px rgba(0,0,0,0.55);
      color-scheme: dark;
    }
    * { box-sizing: border-box; }
    body {
      margin: 0; min-height: 100dvh; display: flex; align-items: center; justify-content: center;
      background: radial-gradient(ellipse 80% 50% at 50% 0%, var(--glow), transparent 65%), var(--bg);
      color: var(--text);
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
      padding: 24px;
    }
    :focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }
    .card {
      max-width: 396px; width: 100%; background: var(--card); border: 1px solid var(--border);
      border-radius: 24px; padding: 30px 24px; text-align: center; box-shadow: var(--shadow);
    }
    .logo {
      width: 56px; height: 56px; margin: 0 auto 14px; border-radius: 16px;
      border: 1px solid var(--border); overflow: hidden; display: block;
    }
    .tag {
      display: inline-flex; align-items: center; gap: 6px;
      font-size: 12px; color: var(--mint); font-weight: 600;
      background: var(--mint-tint); border: 1px solid var(--mint-border);
      border-radius: 999px; padding: 4px 12px;
    }
    .code {
      font-size: 30px; font-weight: 700; letter-spacing: 5px; margin: 16px 0 8px;
      color: var(--text); font-variant-numeric: tabular-nums;
    }
    .sub { font-size: 14px; color: var(--muted); margin: 0 0 24px; line-height: 1.5; }
    .btn {
      display: flex; align-items: center; justify-content: center; width: 100%; min-height: 48px;
      padding: 13px 18px; border-radius: 14px; background: var(--accent);
      color: #FFFFFF; text-decoration: none; font-weight: 600; font-size: 15px;
      box-shadow: 0 8px 24px rgba(225, 29, 72, 0.25);
    }
    .btn-secondary {
      display: flex; align-items: center; justify-content: center; width: 100%; min-height: 46px;
      padding: 12px 16px; border-radius: 14px; background: var(--card-2);
      border: 1px solid var(--border); color: var(--text); text-decoration: none; font-weight: 600;
      font-size: 14px; margin-top: 10px;
    }
  </style>
</head>
<body>
  <div class="card">
    <img class="logo" src="/favicon.svg" alt="JamWave" width="56" height="56" />
    <div class="tag">JamWave Invite</div>
    <div class="code">${cleanCode}</div>
    <p class="sub" id="sub">Listen together in sync, right in your browser.</p>
    <a class="btn" id="primary-btn" href="${safeWebLink}">Listen in browser</a>
    <a class="btn-secondary" id="app-btn" href="${safeDeepLink}">Open in JamWave app</a>
    <a class="btn-secondary" href="${safeApkUrl}" download="${downloadFilename}">${downloadLabel}</a>
  </div>
  <script>
    if (/Android/i.test(navigator.userAgent)) {
      var primary = document.getElementById("primary-btn");
      var app = document.getElementById("app-btn");
      primary.textContent = "Open in JamWave";
      primary.href = ${jsonDeepLink};
      app.textContent = "Listen in browser";
      app.href = ${jsonWebLink};
      document.getElementById("sub").textContent = "Opening JamWave to join this room...";
      setTimeout(function() { window.location.href = ${jsonDeepLink}; }, 120);
    }
  </script>
</body>
</html>`;

  return new Response(html, {
    headers: {
      "Content-Type": "text/html; charset=utf-8",
      "Cache-Control": "no-store",
    },
  });
}
