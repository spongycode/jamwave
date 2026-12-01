import { defineConfig, type Plugin } from 'vite';
import preact from '@preact/preset-vite';
import { readFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';

// In dev, serve /favicon.svg from this folder, as Pages serves it from the site root in prod.
const siteRootFiles: Plugin = {
  name: 'jamwave-site-root',
  configureServer(server) {
    server.middlewares.use(async (req, res, next) => {
      if (req.url !== '/favicon.svg') return next();
      try {
        const body = await readFile(fileURLToPath(new URL('./favicon.svg', import.meta.url)));
        res.setHeader('Content-Type', 'image/svg+xml');
        res.end(body);
      } catch {
        next();
      }
    });
  },
};

// Built into ../web/app (the Cloudflare Pages deploy folder, not part of this repo) and served
// at /app/. The Pages project has no build step, so the built files are committed there.
export default defineConfig({
  base: '/app/',
  plugins: [preact(), siteRootFiles],
  build: {
    // JAMWAVE_DEPLOY_DIR: where the site is assembled (the release workflow uses a temp folder).
    outDir: `${process.env.JAMWAVE_DEPLOY_DIR ?? '../web'}/app`,
    emptyOutDir: true,
  },
  server: {
    host: '127.0.0.1',
    port: 5174,
    // In dev, /api/* goes to the local Pages Function (`wrangler pages dev ../web --port 8788`).
    proxy: { '/api': 'http://127.0.0.1:8788' },
  },
});
