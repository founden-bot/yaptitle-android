// Generates 1080x1920 Google Play screenshots for all 40 languages from raw screens.
//   node store/pictures.mjs <screens dir> <out dir> [language ...]
import fs from 'node:fs';
import path from 'node:path';
const here = import.meta.dirname;
const [from, to, ...only] = process.argv.slice(2);
process.env.APP_HOME = path.resolve(here, '../../shrink-ios');
const { framer, sharp } = await import('../../captions-ios/Tools/frame.mjs');
const { config } = await import('../../captions-ios/Tools/generate.mjs');
const { picture } = framer(1080, 1920);
const names = config.pictures.screens;
const listing = JSON.parse(fs.readFileSync(path.join(here, 'listing.json'), 'utf8'));
const iosFolder = {
  ar: 'ar-SA', ca: 'ca', 'cs-CZ': 'cs', 'da-DK': 'da', 'de-DE': 'de-DE', 'el-GR': 'el',
  'en-AU': 'en-US', 'en-CA': 'en-US', 'en-GB': 'en-US', 'en-US': 'en-US', 'es-ES': 'es-ES',
  'es-419': 'es-MX', 'fi-FI': 'fi', 'fr-CA': 'fr-CA', 'fr-FR': 'fr-FR', 'iw-IL': 'he',
  'hi-IN': 'hi', hr: 'hr', 'hu-HU': 'hu', id: 'id', 'it-IT': 'it', 'ja-JP': 'ja',
  'ko-KR': 'ko', ms: 'ms', 'nl-NL': 'nl-NL', 'no-NO': 'no', 'pl-PL': 'pl', 'pt-BR': 'pt-BR',
  'pt-PT': 'pt-PT', ro: 'ro', 'ru-RU': 'ru', sk: 'sk', sl: 'en-US', 'sv-SE': 'sv',
  th: 'th', 'tr-TR': 'tr', uk: 'uk', vi: 'vi', 'zh-CN': 'zh-Hans', 'zh-TW': 'zh-Hant',
};
const writes = {
  ar: 'ar-SA', 'iw-IL': 'he', 'hi-IN': 'hi', 'el-GR': 'el',
  'ja-JP': 'ja', 'ko-KR': 'ko', 'zh-CN': 'zh-Hans', 'zh-TW': 'zh-Hant',
};
fs.mkdirSync(to, { recursive: true });
for (const place of Object.keys(listing).filter(l => !only.length || only.includes(l))) {
  const folder = path.join(from, iosFolder[place] ?? place);
  const file = name => path.join(folder, `${name}.png`);
  if (!names.every(n => fs.existsSync(file(n)))) { console.log(`${place}: screens missing`); continue; }
  await Promise.all(names.map(async (name, i) => {
    const { width: w, height: h } = await sharp(file(name)).metadata();
    const width = Math.min(1130, Math.round((2283 - 440 + 50) * w / h));
    await (await picture(listing[place].shots[i], writes[place] ?? place, file(name), { width, band: 440, radius: 84, edge: 16 }))
      .flatten({ background: config.colors.accent })
      .removeAlpha()
      .png({ compressionLevel: 8 })
      .toFile(path.join(to, `${place}-${i + 1}.png`));
  }));
  console.log(place);
}
