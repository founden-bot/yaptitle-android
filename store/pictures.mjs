// The Google Play pictures: the app's own screens (the "pictures" workflow) under the short line of each language's page.
//   node store/pictures.mjs <folder with <language>-<screen>.png> <out dir> [language …]      writes <out>/<Play language>-1..5.png, 1080x1920
import fs from 'node:fs';
import path from 'node:path';
const here = import.meta.dirname, [from, to, ...only] = process.argv.slice(2);
process.env.APP_HOME = path.resolve(here, '../../twin-ios');
const { framer, sharp } = await import('../../captions-ios/Tools/frame.mjs');
const { config } = await import('../../captions-ios/Tools/generate.mjs');
const { picture } = framer(1080, 1920), names = config.pictures.screens;
const listing = JSON.parse(fs.readFileSync(path.join(here, 'listing.json'), 'utf8'));
// Languages whose page shows another one's screens: the app speaks the same there.
const shows = { 'en-GB': 'en-US', 'en-AU': 'en-US', 'en-CA': 'en-US', 'es-US': 'es-419', 'fr-CA': 'fr-FR', 'zh-HK': 'zh-TW', sl: 'en-US' };
// frame.mjs names the faces of other writings by the App Store's language codes.
const writes = { ar: 'ar-SA', 'iw-IL': 'he', 'hi-IN': 'hi', 'el-GR': 'el', 'ja-JP': 'ja', 'ko-KR': 'ko', 'zh-CN': 'zh-Hans', 'zh-TW': 'zh-Hant', 'zh-HK': 'zh-Hant' };
fs.mkdirSync(to, { recursive: true });
for (const place of Object.keys(listing).filter(l => !only.length || only.includes(l))) {
  const file = name => path.join(from, `${shows[place] ?? place}-${name}.png`);
  if (!names.every(n => fs.existsSync(file(n)))) { console.log(`${place}: screens missing`); continue; }
  await Promise.all(names.map(async (name, i) => {
    const { width: w, height: h } = await sharp(file(name)).metadata();
    // The screen runs out below the picture's edge; a tablet's is held to the picture's width.
    const width = Math.min(1130, Math.round((2283 - 440 + 50) * w / h));
    await (await picture(listing[place].shots[i], writes[place] ?? place, file(name), { width, band: 440, radius: 84, edge: 16 })).flatten({ background: config.colors.accent }).removeAlpha().png({ compressionLevel: 8 }).toFile(path.join(to, `${place}-${i + 1}.png`));
  }));
  console.log(place);
}
