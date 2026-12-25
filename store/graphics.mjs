// The icon and the feature graphic for Google Play: node store/graphics.mjs [the hero screen as PNG]
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { sharp } from '../../captions-ios/Tools/frame.mjs';
import { config, home } from '../../captions-ios/Tools/generate.mjs';

const here = path.dirname(fileURLToPath(import.meta.url)), mark = fs.readFileSync(path.join(home, 'icon.svg')), ink = config.colors.surface;
await sharp(mark, { density: 144 }).resize(512, 512).flatten({ background: config.colors.accent }).png().toFile(path.join(here, 'icon-512.png'));
if (process.argv[2]) {
  const say = (words, size, weight, width) => sharp({ text: { text: `<span foreground="${ink}" weight="${weight}">${words}</span>`, font: `Avenir Next ${size}`, width, rgba: true, wrap: 'word', dpi: 72, spacing: -2 } }).png().toBuffer();
  const h = 430, { width: w0, height: h0 } = await sharp(process.argv[2]).metadata(), w = Math.round(h * w0 / h0);
  const cut = await sharp(await sharp(process.argv[2]).resize(w, h).ensureAlpha().toBuffer()).composite([{ input: Buffer.from(`<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}"><rect width="${w}" height="${h}" rx="30"/></svg>`), blend: 'dest-in' }]).png().toBuffer();
  const ground = Buffer.from(`<svg xmlns="http://www.w3.org/2000/svg" width="1024" height="500"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#FFE14D"/><stop offset="1" stop-color="${config.colors.accent}"/></linearGradient></defs><rect width="1024" height="500" fill="url(#g)"/></svg>`);
  await sharp(ground).composite([{ input: await sharp(Buffer.from(mark.toString().replace(/<rect width="1024" height="1024"[^>]*>/, '')), { density: 144 }).resize(170, 170).toBuffer(), left: 42, top: 38 }, { input: await say('Yaptitle', 84, 'heavy', 560), left: 64, top: 198 }, { input: await say('Captions on any video,\nmade on your phone', 38, 'medium', 560), left: 66, top: 312 }, { input: cut, left: 1024 - w - 96, top: 35 }]).flatten({ background: config.colors.accent }).removeAlpha().png().toFile(path.join(here, 'feature-1024x500.png'));
}
