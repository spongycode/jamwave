// Renders index.html frame by frame (deterministic: window.render(t)) with local Chrome.
//   node render.mjs stills 1.2 5 11 16 19.8 23.5   -> stills/<t>.png
//   node render.mjs video                           -> frames/*.png (then encode with ffmpeg)
import puppeteer from 'puppeteer-core';
import { mkdirSync } from 'node:fs';
import { pathToFileURL } from 'node:url';
import path from 'node:path';

const here = path.dirname(new URL(import.meta.url).pathname);
const [mode = 'stills', ...rest] = process.argv.slice(2);
const FPS = 30;

const browser = await puppeteer.launch({
  executablePath: '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
  headless: true,
  args: ['--force-device-scale-factor=1', '--hide-scrollbars'],
});
const page = await browser.newPage();
await page.setViewport({ width: 1920, height: 1080, deviceScaleFactor: 1 });
await page.goto(pathToFileURL(path.join(here, 'index.html')).href, { waitUntil: 'load' });
await page.evaluate(() => document.fonts.ready);

async function shot(t, file) {
  await page.evaluate((tt) => window.render(tt), t);
  await page.screenshot({ path: file, type: 'png' });
}

if (mode === 'stills') {
  mkdirSync(path.join(here, 'stills'), { recursive: true });
  for (const t of rest.map(Number)) await shot(t, path.join(here, 'stills', `${t}.png`));
} else {
  const dir = path.join(here, 'frames');
  mkdirSync(dir, { recursive: true });
  const total = await page.evaluate(() => window.TOTAL);
  const n = Math.round(total * FPS);
  for (let i = 0; i < n; i++) {
    await shot(i / FPS, path.join(dir, `${String(i).padStart(5, '0')}.png`));
    if (i % 150 === 0) console.log(`frame ${i}/${n}`);
  }
}
await browser.close();
