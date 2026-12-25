// Generates Google Play icon (512x512) and feature graphic (1024x500):
//   node store/graphics.mjs [<folder with hero.png>]
import fs from 'node:fs';
import path from 'node:path';
const here = import.meta.dirname;
process.env.APP_HOME = path.resolve(here, '../../blur-ios');
const { sharp } = await import('../../captions-ios/Tools/frame.mjs');
const { config, home } = await import('../../captions-ios/Tools/generate.mjs');
const mark = fs.readFileSync(path.join(home, 'icon.svg'));
const ink = config.colors.surface;
await sharp(mark, { density: 144 }).resize(512, 512).flatten({ background: config.colors.accent }).png().toFile(path.join(here, 'icon-512.png'));
if (process.argv[2]) {
  const say = (words, size, weight, width) => sharp({
    text: { text: `<span foreground="${ink}" weight="${weight}">${words}</span>`, font: `Avenir Next ${size}`, width, rgba: true, wrap: 'word', dpi: 72, spacing: -2 },
  }).png().toBuffer();
  const round = (w, h, r) => Buffer.from(`<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}"><rect width="${w}" height="${h}" rx="${r}"/></svg>`);
  const hero = path.join(process.argv[2], 'hero.png');
  const h = 430;
  const { width: w0, height: h0 } = await sharp(hero).metadata();
  // Crop out top status bar area so the feature graphic shows pure app UI with no platform chrome.
  const cropTop = Math.round(h0 * 0.055);
  const croppedH = h0 - cropTop;
  const w = Math.round(h * w0 / croppedH);
  const cut = await sharp(await sharp(hero).extract({ left: 0, top: cropTop, width: w0, height: croppedH }).resize(w, h).ensureAlpha().toBuffer()).composite([{ input: round(w, h, 26), blend: 'dest-in' }]).png().toBuffer();
  const ground = Buffer.from(`<svg xmlns="http://www.w3.org/2000/svg" width="1024" height="500"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="${config.colors.light}"/><stop offset="1" stop-color="${config.colors.accent}"/></linearGradient></defs><rect width="1024" height="500" fill="url(#g)"/></svg>`);
  await sharp(ground).composite([
    { input: await sharp(Buffer.from(mark.toString().replace(/<rect width="1024" height="1024"[^>]*>/, '')), { density: 144 }).resize(170, 170).toBuffer(), left: 32, top: 38 },
    { input: await say('Yapblur', 84, 'heavy', 560), left: 64, top: 198 },
    { input: await say('Auto blur faces and areas\nin any video or photo', 34, 'medium', 560), left: 66, top: 312 },
    { input: cut, left: 1024 - w - 96, top: 35 },
  ]).flatten({ background: config.colors.accent }).removeAlpha().png().toFile(path.join(here, 'feature-1024x500.png'));
}
