// The icon and the feature graphic for Google Play: node store/graphics.mjs [<folder of screens>]
import fs from 'node:fs';
import path from 'node:path';
const here = import.meta.dirname;
process.env.APP_HOME = path.resolve(here, '../../twin-ios');
const { sharp } = await import('../../captions-ios/Tools/frame.mjs');
const { config, home } = await import('../../captions-ios/Tools/generate.mjs');
const mark = fs.readFileSync(path.join(home, 'icon.svg')), ink = config.colors.surface;
await sharp(mark, { density: 144 }).resize(512, 512).flatten({ background: config.colors.accent }).png().toFile(path.join(here, 'icon-512.png'));
if (process.argv[2]) {
  const say = (words, size, weight, width) => sharp({ text: { text: `<span foreground="${ink}" weight="${weight}">${words}</span>`, font: `Avenir Next ${size}`, width, rgba: true, wrap: 'word', dpi: 72, spacing: -2 } }).png().toBuffer();
  const round = (w, h, r) => Buffer.from(`<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}"><rect width="${w}" height="${h}" rx="${r}"/></svg>`);
  // The video itself, as saved: hero.png in that folder (24-before.jpg of the build's test pictures).
  const hero = path.join(process.argv[2], 'hero.png'), h = 430, { width: w0, height: h0 } = await sharp(hero).metadata(), w = Math.round(h * w0 / h0);
  const cut = await sharp(await sharp(hero).resize(w, h).ensureAlpha().toBuffer()).composite([{ input: round(w, h, 30), blend: 'dest-in' }]).png().toBuffer();
  const ground = Buffer.from(`<svg xmlns="http://www.w3.org/2000/svg" width="1024" height="500"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="${config.colors.light}"/><stop offset="1" stop-color="${config.colors.accent}"/></linearGradient></defs><rect width="1024" height="500" fill="url(#g)"/></svg>`);
  await sharp(ground).composite([{ input: await sharp(Buffer.from(mark.toString().replace(/<rect width="1024" height="1024"[^>]*>/, '')), { density: 144 }).resize(170, 170).toBuffer(), left: 32, top: 38 }, { input: await say('Yaptwin', 84, 'heavy', 560), left: 64, top: 198 }, { input: await say('Front and back camera,\nat the same time', 38, 'medium', 560), left: 66, top: 312 }, { input: cut, left: 1024 - w - 96, top: 35 }]).flatten({ background: config.colors.accent }).removeAlpha().png().toFile(path.join(here, 'feature-1024x500.png'));
}
