// Embeds Onest in the receipt: reads the bundled TrueType file, maps text to glyphs and writes only
// the glyphs a receipt uses. pdf-lib needs a large extra library (fontkit) for custom fonts; this
// does the small part a receipt needs, without a start-up cost and with fully predictable output.

import { decodeBase64 } from "@std/encoding/base64";
import { type PDFContext, PDFHexString, PDFName, type PDFRef } from "pdf-lib";

/** What is drawn for a character no embedded font has: the font's own empty box. */
const BOX = "\uFFFD";

/** Look-alikes for characters Onest lacks and Unicode does not decompose to something it has. */
const ALIKE: Record<string, string> = {
  "\u2010": "-",
  "\u2011": "-",
  "\u2012": "\u2013",
  "\u2015": "\u2014",
  "\u2032": "'",
  "\u2033": '"',
  "\u00B5": "u",
  "\u03BC": "u",
};

interface Glyph {
  data: Uint8Array;
  advance: number;
  lsb: number;
}

/** The parts of a TrueType file needed to measure text and to cut a subset. */
export class TrueTypeFont {
  readonly unitsPerEm: number;
  readonly ascent: number;
  readonly descent: number;
  readonly bbox: number[];
  private readonly view: DataView;
  private readonly tables = new Map<string, { offset: number; length: number }>();
  private readonly cmap = new Map<number, number>();
  private readonly longLoca: boolean;
  private readonly metricCount: number;

  constructor(private readonly bytes: Uint8Array) {
    this.view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    const v = this.view;
    for (let i = 0; i < v.getUint16(4); i++) {
      const at = 12 + i * 16;
      const tag = String.fromCharCode(...bytes.subarray(at, at + 4));
      this.tables.set(tag, { offset: v.getUint32(at + 8), length: v.getUint32(at + 12) });
    }
    const head = this.at("head");
    this.unitsPerEm = v.getUint16(head + 18);
    this.bbox = [36, 38, 40, 42].map((o) => v.getInt16(head + o));
    this.longLoca = v.getInt16(head + 50) === 1;
    const hhea = this.at("hhea");
    this.ascent = v.getInt16(hhea + 4);
    this.descent = v.getInt16(hhea + 6);
    this.metricCount = v.getUint16(hhea + 34);
    this.readCmap();
  }

  private at(tag: string): number {
    const t = this.tables.get(tag);
    if (!t) throw new Error(`font table missing: ${tag}`);
    return t.offset;
  }

  /** Format 4 (16-bit) subtable: everything the bundled subset contains. */
  private readCmap(): void {
    const v = this.view;
    const cmap = this.at("cmap");
    for (let i = 0; i < v.getUint16(cmap + 2); i++) {
      const sub = cmap + v.getUint32(cmap + 4 + i * 8 + 4);
      if (v.getUint16(sub) !== 4) continue;
      const segX2 = v.getUint16(sub + 6);
      const ends = sub + 14;
      const starts = ends + segX2 + 2;
      const deltas = starts + segX2;
      const ranges = deltas + segX2;
      for (let s = 0; s < segX2; s += 2) {
        const end = v.getUint16(ends + s);
        const range = v.getUint16(ranges + s);
        for (let c = v.getUint16(starts + s); c <= end && c !== 0xffff; c++) {
          const raw = range === 0
            ? c
            : v.getUint16(ranges + s + range + 2 * (c - v.getUint16(starts + s)));
          const gid = range !== 0 && raw === 0 ? 0 : (raw + v.getUint16(deltas + s)) & 0xffff;
          if (gid) this.cmap.set(c, gid);
        }
      }
      return;
    }
    throw new Error("font has no usable cmap");
  }

  /** Glyph id, or 0 (the empty box) when the font lacks the character. */
  glyphId(ch: string): number {
    return this.cmap.get(ch.codePointAt(0)!) ?? 0;
  }

  advance(gid: number): number {
    return this.view.getUint16(this.at("hmtx") + 4 * Math.min(gid, this.metricCount - 1));
  }

  glyph(gid: number): Glyph {
    const v = this.view;
    const loca = this.at("loca");
    const offset = (i: number) =>
      this.longLoca ? v.getUint32(loca + 4 * i) : 2 * v.getUint16(loca + 2 * i);
    const glyf = this.at("glyf");
    const hmtx = this.at("hmtx");
    const n = this.metricCount;
    return {
      // A copy: the ids inside composite glyphs are rewritten for the subset.
      data: this.bytes.slice(glyf + offset(gid), glyf + offset(gid + 1)),
      advance: this.advance(gid),
      lsb: v.getInt16(gid < n ? hmtx + 4 * gid + 2 : hmtx + 4 * n + 2 * (gid - n)),
    };
  }

  /** A font file with these glyphs, numbered in this order, plus the parts they are built from. */
  subset(gids: number[]): Uint8Array {
    const order = [...gids];
    const numberOf = new Map<number, number>();
    gids.forEach((g, i) => numberOf.has(g) || numberOf.set(g, i));
    const glyphs: Glyph[] = [];
    for (let i = 0; i < order.length; i++) { // grows while composites add their parts
      const g = this.glyph(order[i]);
      for (const at of componentOffsets(g.data)) {
        const v = new DataView(g.data.buffer, g.data.byteOffset);
        const part = v.getUint16(at);
        if (!numberOf.has(part)) {
          numberOf.set(part, order.length);
          order.push(part);
        }
        v.setUint16(at, numberOf.get(part)!);
      }
      glyphs.push(g);
    }

    const padded = (n: number) => (n + 3) & ~3;
    const glyf = new Uint8Array(glyphs.reduce((s, g) => s + padded(g.data.length), 0));
    const loca = new DataView(new ArrayBuffer(4 * (glyphs.length + 1)));
    const hmtx = new DataView(new ArrayBuffer(4 * glyphs.length));
    let end = 0;
    glyphs.forEach((g, i) => {
      glyf.set(g.data, end);
      end += padded(g.data.length);
      loca.setUint32(4 * (i + 1), end);
      hmtx.setUint16(4 * i, g.advance);
      hmtx.setInt16(4 * i + 2, g.lsb);
    });
    const copy = (tag: string) => {
      const t = this.tables.get(tag)!;
      return new DataView(this.bytes.slice(t.offset, t.offset + t.length).buffer);
    };
    const head = copy("head");
    head.setUint32(8, 0); // whole-file checksum: readers of embedded fonts do not use it
    head.setInt16(50, 1); // long offsets
    const hhea = copy("hhea");
    hhea.setUint16(34, glyphs.length);
    const maxp = copy("maxp");
    maxp.setUint16(4, glyphs.length);
    return fontFile([
      ["glyf", glyf],
      ["head", bytesOf(head)],
      ["hhea", bytesOf(hhea)],
      ["hmtx", bytesOf(hmtx)],
      ["loca", bytesOf(loca)],
      ["maxp", bytesOf(maxp)],
    ]);
  }
}

const bytesOf = (v: DataView) => new Uint8Array(v.buffer as ArrayBuffer);

/** Where a composite glyph names its parts; empty for a simple glyph. */
function componentOffsets(data: Uint8Array): number[] {
  if (data.length < 12) return [];
  const v = new DataView(data.buffer, data.byteOffset, data.byteLength);
  if (v.getInt16(0) >= 0) return [];
  const out: number[] = [];
  let at = 10;
  for (let more = true; more;) {
    const flags = v.getUint16(at);
    out.push(at + 2);
    at += 4 + (flags & 0x0001 ? 4 : 2); // offsets as words or bytes
    at += flags & 0x0008 ? 2 : flags & 0x0040 ? 4 : flags & 0x0080 ? 8 : 0; // scale or matrix
    more = (flags & 0x0020) !== 0;
  }
  return out;
}

function fontFile(tables: [string, Uint8Array][]): Uint8Array {
  const pad = (n: number) => (n + 3) & ~3;
  const start = 12 + 16 * tables.length;
  const out = new Uint8Array(tables.reduce((s, [, b]) => s + pad(b.length), start));
  const v = new DataView(out.buffer);
  const log = Math.floor(Math.log2(tables.length));
  v.setUint32(0, 0x00010000);
  v.setUint16(4, tables.length);
  v.setUint16(6, 16 * 2 ** log);
  v.setUint16(8, log);
  v.setUint16(10, 16 * (tables.length - 2 ** log));
  let at = start;
  tables.forEach(([tag, bytes], i) => {
    out.set(bytes, at);
    let sum = 0;
    for (let o = at; o < at + pad(bytes.length); o += 4) sum = (sum + v.getUint32(o)) >>> 0;
    const entry = 12 + 16 * i;
    for (let c = 0; c < 4; c++) out[entry + c] = tag.charCodeAt(c);
    v.setUint32(entry + 4, sum);
    v.setUint32(entry + 8, at);
    v.setUint32(entry + 12, bytes.length);
    at += pad(bytes.length);
  });
  return out;
}

const parsed = new Map<string, TrueTypeFont>();

/** One weight of the typeface in one document. */
export class ReceiptFont {
  readonly ref: PDFRef;
  private readonly font: TrueTypeFont;
  /** Characters in the order they were first used; the position is the code written in the PDF. */
  private readonly codes = new Map<string, number>([[BOX, 0]]);
  private readonly shown = new Map<string, string>();

  constructor(
    private readonly context: PDFContext,
    /** Resource name on the page, e.g. "F1". */
    readonly key: string,
    private readonly name: string,
    base64: string,
  ) {
    // Parsed once per running function, on the first receipt rather than at start-up.
    let font = parsed.get(name);
    if (!font) parsed.set(name, font = new TrueTypeFont(decodeBase64(base64)));
    this.font = font;
    this.ref = context.nextRef();
  }

  /**
   * What is printed for a text. Letters the font lacks lose an accent if that helps, and otherwise
   * become an empty box. Marks and invisible characters that cannot be shown are left out.
   */
  printed(text: string): string {
    let out = "";
    for (const ch of text) {
      let shown = this.shown.get(ch);
      if (shown === undefined) this.shown.set(ch, shown = this.substitute(ch));
      out += shown;
    }
    return out;
  }

  private substitute(ch: string): string {
    const has = (s: string) => s !== "" && [...s].every((c) => this.font.glyphId(c) !== 0);
    if (has(ch)) return ch;
    if (ALIKE[ch]) return ALIKE[ch];
    if (/[\p{M}\p{Cf}\p{Cc}]/u.test(ch)) return "";
    if (/\p{Z}/u.test(ch)) return " ";
    const base = ch.normalize("NFKD").replace(/\p{M}/gu, "");
    return has(base) ? base : BOX;
  }

  width(text: string, size: number): number {
    let units = 0;
    for (const ch of this.printed(text)) units += this.font.advance(this.font.glyphId(ch));
    return units * size / this.font.unitsPerEm;
  }

  /** The string operand that shows `text`. */
  encode(text: string): PDFHexString {
    let out = "";
    for (const ch of this.printed(text)) {
      let code = this.codes.get(ch);
      if (code === undefined) this.codes.set(ch, code = this.codes.size);
      out += hex4(code);
    }
    return PDFHexString.of(out);
  }

  /** Writes the font into the document. Call once, after all text has been drawn. */
  finish(): void {
    const { context: ctx, font } = this;
    const chars = [...this.codes.keys()];
    const gids = chars.map((c) => font.glyphId(c));
    const em = (n: number) => Math.round(n * 1000 / font.unitsPerEm);
    const file = font.subset(gids);
    const baseFont = PDFName.of(`${subsetTag(chars.join(""))}+${this.name}`);

    const descriptor = ctx.register(ctx.obj({
      Type: "FontDescriptor",
      FontName: baseFont,
      Flags: 4,
      FontBBox: font.bbox.map(em),
      ItalicAngle: 0,
      Ascent: em(font.ascent),
      Descent: em(font.descent),
      CapHeight: 707,
      StemV: this.name.endsWith("Bold") ? 140 : 80,
      FontFile2: ctx.register(ctx.flateStream(file, { Length1: file.length })),
    }));
    const descendant = ctx.register(ctx.obj({
      Type: "Font",
      Subtype: "CIDFontType2",
      BaseFont: baseFont,
      CIDSystemInfo: {
        Registry: PDFHexString.of("41646F6265"), // Adobe
        Ordering: PDFHexString.of("4964656E74697479"), // Identity
        Supplement: 0,
      },
      FontDescriptor: descriptor,
      CIDToGIDMap: "Identity",
      DW: 1000,
      W: [0, gids.map((g) => em(font.advance(g)))],
    }));
    ctx.assign(
      this.ref,
      ctx.obj({
        Type: "Font",
        Subtype: "Type0",
        BaseFont: baseFont,
        Encoding: "Identity-H",
        DescendantFonts: [descendant],
        ToUnicode: ctx.register(ctx.flateStream(toUnicode(chars))),
      }),
    );
  }
}

const hex4 = (n: number) => n.toString(16).toUpperCase().padStart(4, "0");

/** Six capitals that differ between different subsets, as the PDF format asks for. */
function subsetTag(chars: string): string {
  let h = 0x811c9dc5;
  for (const c of chars) h = Math.imul(h ^ c.codePointAt(0)!, 0x01000193) >>> 0;
  let tag = "";
  for (let i = 0; i < 6; i++, h = Math.floor(h / 26)) tag += String.fromCharCode(65 + h % 26);
  return tag;
}

/** Lets readers search, copy and read the text aloud. */
function toUnicode(chars: string[]): string {
  const rows = chars.map((c, i) => `<${hex4(i)}> <${hex4(c.charCodeAt(0))}>`);
  const blocks: string[] = [];
  for (let i = 0; i < rows.length; i += 100) {
    const part = rows.slice(i, i + 100);
    blocks.push(`${part.length} beginbfchar\n${part.join("\n")}\nendbfchar`);
  }
  return `/CIDInit /ProcSet findresource begin
12 dict begin
begincmap
/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def
/CMapName /Adobe-Identity-UCS def
/CMapType 2 def
1 begincodespacerange
<0000> <FFFF>
endcodespacerange
${blocks.join("\n")}
endcmap
CMapName currentdict /CMap defineresource pop
end
end`;
}
