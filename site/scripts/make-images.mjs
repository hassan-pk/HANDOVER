// Draws the pictures that are not part of a page: the one shown when somebody shares a link, and
// the icons. Run `npm run assets` after a change of the design and commit the result.
import { readFileSync, writeFileSync } from 'node:fs';
import { chromium } from 'playwright-core';
import sharp from 'sharp';

const at = (path) => new URL(`../${path}`, import.meta.url);
const inline = (path, type) => `data:${type};base64,${readFileSync(at(path)).toString('base64')}`;

const html = `<!doctype html><style>
@font-face{font-family:Onest;font-weight:400 800;src:url(${inline('src/assets/fonts/onest-latin.woff2', 'font/woff2')})}
*{box-sizing:border-box;margin:0}
body{width:1200px;height:630px;overflow:hidden;background:#1F4BFF;color:#fff;font-family:Onest;position:relative}
.brand{position:absolute;left:72px;top:56px;display:flex;align-items:center;gap:16px;font-size:34px;font-weight:700}
h1{position:absolute;left:68px;top:166px;width:640px;font-size:112px;line-height:.96;letter-spacing:-.035em;font-weight:800}
p{position:absolute;left:72px;top:424px;width:590px;font-size:32px;line-height:1.35;font-weight:500}
.ph{position:absolute;right:86px;top:84px;width:376px;padding:9px;border-radius:48px;background:#0A1024;box-shadow:inset 0 0 0 2px #5b6788,0 40px 70px -24px rgba(6,12,40,.6)}
.ph img{display:block;width:100%;border-radius:39px}
</style><div class="brand"><svg width="56" height="48" viewBox="24 24 60 52"><path fill="#fff" d="M34,38h32v-6l12,10l-12,10v-6h-32z"/><path fill="#FF6B3D" d="M74,62h-32v-6l-12,10l12,10v-6h32z"/></svg>Handover</div>
<h1>Who has the laptop?</h1>
<p>Who gave what to whom, when, and in what condition. Both people confirm it.</p>
<div class="ph"><img src="${inline('src/assets/shots/home.jpg', 'image/jpeg')}"></div>`;

const browser = await chromium.launch({ executablePath: process.env.CHROMIUM_PATH || undefined });
const page = await browser.newPage({ viewport: { width: 1200, height: 630 } });
await page.setContent(html);
await page.evaluate(() => document.fonts.ready);
const og = await page.screenshot();
await browser.close();
writeFileSync(at('public/og.png'), await sharp(og).png({ palette: true, quality: 90 }).toBuffer());

const icon = readFileSync(at('public/favicon.svg'), 'utf8');
// Home screens cut the corners themselves.
const square = icon.replace(' rx="26"', '');
writeFileSync(
  at('public/apple-touch-icon.png'),
  await sharp(Buffer.from(square), { density: 300 }).resize(180).png().toBuffer(),
);
// An .ico file may hold a PNG: 6 bytes of header, one entry of 16 bytes, then the picture.
const png = await sharp(Buffer.from(icon), { density: 300 }).resize(32).png().toBuffer();
const head = Buffer.alloc(22);
head.writeUInt16LE(1, 2);
head.writeUInt16LE(1, 4);
head.writeUInt8(32, 6);
head.writeUInt8(32, 7);
head.writeUInt16LE(1, 10);
head.writeUInt16LE(32, 12);
head.writeUInt32LE(png.length, 14);
head.writeUInt32LE(22, 18);
writeFileSync(at('public/favicon.ico'), Buffer.concat([head, png]));
