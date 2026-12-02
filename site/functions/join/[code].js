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
      "<!doctype html><html><body style='background:#0D0F1A;color:#F8FAFC;font-family:sans-serif;padding:32px;'>Invalid JamWave room link.</body></html>",
      { status: 400, headers: { "Content-Type": "text/html; charset=utf-8" } }
    );
  }

  let version = "0.2.0";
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

  const html = `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width,initial-scale=1" />
  <title>Join JamWave Room ${cleanCode}</title>
  <link rel="icon" type="image/svg+xml" href="/favicon.svg" />
  <link rel="apple-touch-icon" href="/favicon.svg" />
  <meta property="og:title" content="Join JamWave Room ${cleanCode}" />
  <meta property="og:description" content="Tap to listen together in sync on JamWave." />
  <meta property="og:image" content="https://jamwave.pages.dev/og.png" />
  <meta property="og:image:width" content="1200" />
  <meta property="og:image:height" content="630" />
  <meta property="og:image:alt" content="JamWave: listen together, in sync" />
  <meta name="twitter:card" content="summary_large_image" />
  <meta name="twitter:image" content="https://jamwave.pages.dev/og.png" />
  <style>
    body { margin:0; min-height:100vh; display:flex; align-items:center; justify-content:center;
           background:radial-gradient(circle at top,#171A33 0%,#0D0F1A 60%); color:#F8FAFC;
           font-family:-apple-system,BlinkMacSystemFont,Segoe UI,Roboto,sans-serif; padding:24px; box-sizing:border-box; }
    .card { max-width:380px; width:100%; background:#16192B; border:1px solid #2A2F4A; border-radius:24px;
            padding:28px 24px; text-align:center; box-sizing:border-box; }
    .logo { width:54px; height:54px; margin:0 auto 14px; border-radius:15px; border:1px solid #2A2F4A;
            overflow:hidden; display:block; }
    .tag { font-size:13px; color:#34D399; font-weight:600; }
    .code { font-size:28px; font-weight:700; letter-spacing:4px; margin:12px 0 8px; color:#A78BFA; }
    .sub { font-size:14px; color:#94A3B8; margin:0 0 22px; line-height:1.45; }
    .btn { display:block; width:100%; padding:14px 18px; border-radius:14px; background:#8B5CF6;
           color:#FFFFFF; text-decoration:none; font-weight:600; font-size:15px; box-sizing:border-box; }
    .btn-secondary { display:block; width:100%; padding:12px 16px; border-radius:14px; background:#1E2238;
                     border:1px solid #2A2F4A; color:#E2E8F0; text-decoration:none; font-weight:600;
                     font-size:14px; box-sizing:border-box; margin-top:10px; }
  </style>
</head>
<body>
  <div class="card">
    <img class="logo" src="/favicon.svg" alt="JamWave" width="54" height="54" />
    <div class="tag">JamWave Invite</div>
    <div class="code">${cleanCode}</div>
    <p class="sub" id="sub">Listen together in sync, right in your browser.</p>
    <a class="btn" id="primary-btn" href="${safeWebLink}">Listen in browser</a>
    <a class="btn-secondary" id="app-btn" href="${safeDeepLink}">Open in JamWave app</a>
    <a class="btn-secondary" href="${safeApkUrl}" download="jamwave-v${safeVersion}.apk">Don't have the app? Download v${safeVersion}</a>
  </div>
  <script>
    // Android: try the installed app first (App Links), keep "Listen in browser" as the fallback.
    // Everywhere else the browser player is the primary action and nothing redirects.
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
