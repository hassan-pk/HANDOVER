// Renders a handover receipt to PDF bytes. Pure: no network, no clock, no randomness. The same
// ReceiptData and images always produce byte-identical output, which is what lets the stored
// SHA-256 act as a tamper check and lets a retried upload be recognised as the same document.
//
// The page is made for paper first: dark text on white, lines instead of filled areas, and nothing
// that only colour tells (every state is also a word and a shape), so it reads the same in grey.

import {
  beginText,
  type Color,
  endText,
  LineCapStyle,
  moveText,
  PDFDocument,
  PDFHexString,
  type PDFImage,
  PDFName,
  PDFOperator,
  PDFOperatorNames,
  type PDFPage,
  rgb,
  setFillingColor,
  setFontAndSize,
  showText,
} from "pdf-lib";
import { ReceiptFont } from "./font.ts";
import { ONEST_BOLD, ONEST_REGULAR } from "./fonts/onest.ts";
import {
  brandModel,
  conditionLabel,
  decisionLabel,
  discrepancyLabel,
  formatTimestamp,
  initials,
  partyLabel,
  partyRoleLine,
  statusLabel,
  timestampParts,
  typeLabel,
} from "./format.ts";
import {
  MAX_PHOTOS,
  type PartyRole,
  type ReceiptAcknowledgement,
  type ReceiptData,
  type ReceiptImages,
  type ReceiptParty,
} from "./model.ts";

// ── Page geometry (A4 portrait, points) ──────────────────────────────────────
const PAGE_W = 595.28;
const PAGE_H = 841.89;
const MARGIN_X = 48;
const MARGIN_TOP = 44;
const FOOTER_TOP = 68; // content never goes below this y
const CONTENT_W = PAGE_W - 2 * MARGIN_X;
const RIGHT = PAGE_W - MARGIN_X;
const COLUMN_GAP = 24;
const HALF = (CONTENT_W - COLUMN_GAP) / 2;
const LEADING = 1.35;
const SECTION_H = 32; // a section heading with the space around it

// ── Colours. All text colours have at least 4.5:1 contrast on white. ─────────
const hex = (h: string): Color =>
  rgb(
    parseInt(h.slice(1, 3), 16) / 255,
    parseInt(h.slice(3, 5), 16) / 255,
    parseInt(h.slice(5, 7), 16) / 255,
  );
const INK = hex("#0C1633");
const MUTED = hex("#56617F");
const LINE = hex("#B9C1D6");
const WHITE = hex("#FFFFFF");
const THREAD = "#1F4BFF";
const GREEN = hex("#12805C");
const GREEN_DARK = hex("#0F704F");
const AMBER = hex("#8A4B00");
const RED = hex("#B3261E");

// ── Shapes (SVG path data, y down) ───────────────────────────────────────────
/** Wavy edge of the "on record" seal; its centre is at 107,101. */
const SEAL =
  "M110 6c14 0 18 12 31 16s26-3 35 8 2 24 10 35 21 14 21 28-14 18-17 31 4 26-7 35-24 3-35 11-13 24-27 26-20-10-34-12-27 8-38-1-8-25-17-35-24-13-24-27 14-19 17-32-5-25 5-35 24-4 35-12S96 6 110 6z";
const TICK = "M-31 2L-9 24L33 -23";
const CROSS = "M-22 -22L22 22M22 -22L-22 22";
const BOX_ICON = "M0 -12L11 -6.500V6.500L0 12L-11 6.500V-6.500ZM-11 -6.500L0 -1L11 -6.500M0 -1V12";
const PERSON_ICON = "M-9 11C-9 -1 9 -1 9 11";

export const PRODUCER = "Handover receipt generator 2";
export const CREATOR = "Handover";

export interface RenderOptions {
  /** Upper bound on embedded photos (default and maximum: 6). */
  maxPhotos?: number;
}

export async function render(
  data: ReceiptData,
  images: ReceiptImages = {},
  options: RenderOptions = {},
): Promise<Uint8Array> {
  const doc = await PDFDocument.create({ updateMetadata: false });
  const fonts = {
    regular: new ReceiptFont(doc.context, "F1", "Onest-Regular", ONEST_REGULAR),
    bold: new ReceiptFont(doc.context, "F2", "Onest-Bold", ONEST_BOLD),
  };
  const r = new Renderer(doc, fonts, data);

  const finalized = new Date(data.handover.finalizedAt);
  const stamp = Number.isNaN(finalized.getTime()) ? new Date(0) : finalized;
  const title = data.handover.status === "rejected"
    ? `Handover Rejected \u2014 ${data.asset.assetTag}`
    : `Handover Receipt ${data.handover.receiptNumber ?? data.handover.id}`;
  doc.setTitle(normalise(title), { showInWindowTitleBar: true });
  doc.setLanguage("en");
  doc.setAuthor(normalise(data.organization.name));
  doc.setSubject(normalise(`Handover ${data.handover.id}`));
  doc.setKeywords(["handover", data.handover.id]);
  doc.setProducer(PRODUCER);
  doc.setCreator(CREATOR);
  doc.setCreationDate(stamp);
  doc.setModificationDate(stamp);

  r.header(await r.embedImage(images.logo));
  r.thread();
  r.statusNote();
  r.facts();
  r.condition();
  r.notes();
  r.problems();
  r.accessories();
  await r.photos(images.photos, Math.min(options.maxPhotos ?? MAX_PHOTOS, MAX_PHOTOS));
  await r.confirmations(images.signatures ?? {});
  r.footers();
  fonts.regular.finish();
  fonts.bold.finish();

  return await doc.save({ useObjectStreams: true });
}

/**
 * One form for text that looks the same, without control characters. Line breaks stay. Scripts the
 * font lacks are kept here, in the document's properties and behind the boxes printed for them.
 */
export function normalise(text: string): string {
  return text.toWellFormed().normalize("NFC")
    .replace(/\r\n?|[\u2028\u2029]/g, "\n")
    .replace(/\t/g, " ")
    // deno-lint-ignore no-control-regex
    .replace(/[\u0000-\u0009\u000B-\u001F\u007F-\u009F]/g, "");
}

/** Darkens a brand colour until it stands out from white paper like text does (4.5:1). */
export function readableOnWhite(color: string): string {
  let c = [1, 3, 5].map((i) => parseInt(color.slice(i, i + 2), 16));
  const luminance = () => {
    const [r, g, b] = c.map((v) => {
      const s = v / 255;
      return s <= 0.04045 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4;
    });
    return 0.2126 * r + 0.7152 * g + 0.0722 * b;
  };
  while (1.05 / (luminance() + 0.05) < 4.5) c = c.map((v) => Math.floor(v * 0.95));
  return `#${c.map((v) => v.toString(16).padStart(2, "0")).join("")}`.toUpperCase();
}

interface Fonts {
  regular: ReceiptFont;
  bold: ReceiptFont;
}

type Icon = "tick" | "cross" | "alert";

/** One printed line of a column. */
interface Line {
  text: string;
  font: ReceiptFont;
  size: number;
  color: Color;
  /** Space below the line. */
  after: number;
  /** Drawn in front of the text, in the text's colour. */
  icon?: Icon;
}

interface TextStyle {
  font?: ReceiptFont;
  size?: number;
  color?: Color;
  after?: number;
  icon?: Icon;
}

interface Column {
  x: number;
  width: number;
  lines: Line[];
  align?: "left" | "center";
}

const lineHeight = (size: number) => size * LEADING;
const heightOf = (lines: Line[]) => lines.reduce((s, l) => s + lineHeight(l.size) + l.after, 0);
const iconWidth = (size: number) => size * 1.35;

class Renderer {
  private page!: PDFPage;
  private y = 0;
  /** Where the content of a continuation page starts. */
  private contentTop = PAGE_H;
  private readonly pages: PDFPage[] = [];
  /** The thread: the organisation's brand colour when branding is enabled, else Handover blue. */
  private readonly accent: Color;
  /** Some text could not be printed in full, so the footer says what the boxes mean. */
  private boxes = false;
  private readonly rejected: boolean;

  constructor(
    private readonly doc: PDFDocument,
    private readonly f: Fonts,
    private readonly d: ReceiptData,
  ) {
    const brand = d.organization.brandColor;
    this.accent = hex(readableOnWhite(brand && /^#[0-9A-Fa-f]{6}$/.test(brand) ? brand : THREAD));
    this.rejected = d.handover.status === "rejected";
    this.addPage(false);
  }

  // ── Text ───────────────────────────────────────────────────────────────────

  /** Wraps normalised text to `width`, honouring newlines and breaking over-long words. */
  private wrap(text: string, font: ReceiptFont, size: number, width: number): string[] {
    const fits = (s: string) => font.width(s, size) <= width;
    const lines: string[] = [];
    for (const para of text.split("\n")) {
      let line = "";
      for (const word of para.split(/ +/).filter((w) => w !== "")) {
        const candidate = line ? `${line} ${word}` : word;
        if (fits(candidate)) {
          line = candidate;
          continue;
        }
        if (line) lines.push(line);
        // A word wider than the column is split, after punctuation if possible (e-mail, serial).
        let rest = [...word];
        while (rest.length > 1 && !fits(rest.join(""))) {
          let n = 1;
          while (fits(rest.slice(0, n + 1).join(""))) n++;
          let at = n;
          while (at > n / 2 && !/[@._\-/]/.test(rest[at - 1])) at--;
          if (at > n / 2) n = at;
          lines.push(rest.slice(0, n).join(""));
          rest = rest.slice(n);
        }
        line = rest.join("");
      }
      lines.push(line);
    }
    // Blank lines at the end add nothing but height.
    while (lines.length > 1 && lines[lines.length - 1] === "") lines.pop();
    return lines;
  }

  /** Text as lines of a column. `after` is the space below the last of them. */
  private lines(raw: string, width: number, style: TextStyle = {}): Line[] {
    const { font = this.f.regular, size = 9.5, color = INK, after = 0, icon } = style;
    const room = icon ? width - iconWidth(size) : width;
    const wrapped = this.wrap(normalise(raw).trim(), font, size, room);
    return wrapped.map((text, i) => ({
      text,
      font,
      size,
      color,
      after: i === wrapped.length - 1 ? after : 0,
      icon: i === 0 ? icon : undefined,
    }));
  }

  private label(text: string, width: number): Line[] {
    return this.lines(text, width, { size: 8, color: MUTED, after: 1 });
  }

  /** Draws one line with its baseline at `y`. */
  private text(s: string, x: number, y: number, font: ReceiptFont, size: number, color: Color) {
    if (!s) return;
    const printed = font.printed(s);
    const replaced = printed !== s;
    if (printed.includes("\uFFFD")) this.boxes = true;
    const ops = [
      beginText(),
      setFillingColor(color),
      setFontAndSize(PDFName.of(font.key), size),
      moveText(x, y),
      showText(font.encode(s)),
      endText(),
    ];
    if (replaced) {
      // Searching, copying and reading aloud still give the original characters.
      const actual = `<</ActualText ${PDFHexString.fromText(s)}>>`;
      ops.unshift(PDFOperator.of(PDFOperatorNames.BeginMarkedContentSequence, ["/Span", actual]));
      ops.push(PDFOperator.of(PDFOperatorNames.EndMarkedContent));
    }
    this.page.pushOperators(...ops);
  }

  private textRight(s: string, y: number, font: ReceiptFont, size: number, color: Color) {
    this.text(s, RIGHT - font.width(s, size), y, font, size, color);
  }

  // ── Shapes ─────────────────────────────────────────────────────────────────

  private stroke(
    path: string,
    x: number,
    y: number,
    scale: number,
    width: number,
    color: Color,
    dash?: number[],
  ): void {
    this.page.drawSvgPath(path, {
      x,
      y,
      scale,
      // pdf-lib scales the pen with the path.
      borderWidth: width / scale,
      borderColor: color,
      borderLineCap: LineCapStyle.Round,
      borderDashArray: dash,
    });
  }

  private rule(y: number, thickness = 0.75, color: Color = LINE, from = MARGIN_X, to = RIGHT) {
    this.page.drawLine({ start: { x: from, y }, end: { x: to, y }, thickness, color });
  }

  /** A small mark that fits a line of text of `size`, standing on its baseline. */
  private icon(kind: Icon, x: number, baseline: number, size: number, color: Color): void {
    const cx = x + size * 0.45;
    const cy = baseline + size * 0.35;
    if (kind === "alert") {
      this.stroke("M0 -5L5.500 4.500H-5.500Z", cx, cy, size / 11.5, 0.9, color);
      this.stroke("M0 -1.800V1.200M0 2.900V3", cx, cy, size / 11.5, 0.9, color);
    } else {
      this.stroke(kind === "tick" ? TICK : CROSS, cx, cy, size / 85, 1.4, color);
    }
  }

  /** Green and filled on record; an open red ring when rejected, so grey prints differ too. */
  private seal(cx: number, cy: number, radius: number): void {
    if (this.rejected) {
      this.page.drawCircle({
        x: cx,
        y: cy,
        size: radius - 2,
        borderColor: RED,
        borderWidth: 2,
      });
      this.stroke(CROSS, cx, cy, radius / 62, 3.2, RED);
      return;
    }
    const scale = radius / 100;
    this.page.drawSvgPath(SEAL, {
      x: cx - 107 * scale,
      y: cy + 101 * scale,
      scale,
      color: GREEN_DARK,
    });
    this.page.drawCircle({ x: cx, y: cy, size: 66 * scale, color: GREEN });
    this.stroke(TICK, cx, cy, scale, 13 * scale, WHITE);
  }

  // ── Pages and flow ─────────────────────────────────────────────────────────

  private addPage(continuation = true): void {
    this.page = this.doc.addPage([PAGE_W, PAGE_H]);
    this.page.node.setFontDictionary(PDFName.of(this.f.regular.key), this.f.regular.ref);
    this.page.node.setFontDictionary(PDFName.of(this.f.bold.key), this.f.bold.ref);
    this.pages.push(this.page);
    this.y = PAGE_H - MARGIN_TOP;
    if (continuation) this.continuationHeader();
  }

  /** Starts a new page unless `h` points still fit above the footer. */
  private ensure(h: number): void {
    if (this.y - h < FOOTER_TOP) this.addPage();
  }

  private continuationHeader(): void {
    const { organization, handover } = this.d;
    const right = handover.receiptNumber
      ? `Receipt ${normalise(handover.receiptNumber)} (continued)`
      : this.rejected
      ? "Handover rejected (continued)"
      : "Handover receipt (continued)";
    const width = CONTENT_W - this.f.regular.width(right, 8.5) - COLUMN_GAP;
    const org = this.lines(organization.name, width, { font: this.f.bold, size: 8.5 });
    this.textRight(right, this.y - 8.5, this.f.regular, 8.5, MUTED);
    this.drawLines({ x: MARGIN_X, width, lines: org }, this.y);
    this.y -= heightOf(org) + 5;
    this.rule(this.y);
    this.y -= 12;
    this.contentTop = this.y;
  }

  /** Draws lines from `top` down to the footer. Returns the y reached and the lines left over. */
  private drawLines(col: Column, top: number): { y: number; rest: Line[] } {
    let y = top;
    for (const [i, line] of col.lines.entries()) {
      const h = lineHeight(line.size);
      if (y - h < FOOTER_TOP) return { y, rest: col.lines.slice(i) };
      const indent = line.icon ? iconWidth(line.size) : 0;
      const x = col.align === "center"
        ? col.x + (col.width - line.font.width(line.text, line.size) - indent) / 2
        : col.x;
      const baseline = y - line.size;
      if (line.icon) this.icon(line.icon, x, baseline, line.size, line.color);
      this.text(line.text, x + indent, baseline, line.font, line.size, line.color);
      y -= h + line.after;
    }
    return { y, rest: [] };
  }

  /**
   * Columns side by side. What does not fit continues in the same columns on the next page, and
   * each page is written column by column, so the text reads in order. `name` heads what continues.
   */
  private flow(columns: Column[], name?: string): void {
    let todo = columns;
    while (true) {
      const done = todo.map((col) => this.drawLines(col, this.y));
      const next = todo.map((col, i) => ({ ...col, lines: done[i].rest }));
      if (next.every((col) => col.lines.length === 0)) {
        this.y = Math.min(this.y, ...done.map((r) => r.y));
        return;
      }
      this.addPage();
      if (name) {
        this.text(`${name}, continued`, MARGIN_X, this.y - 8, this.f.regular, 8, MUTED);
        this.y -= 15;
      }
      todo = next;
    }
  }

  /** A heading that stays with what follows: all of it if short, else its first part. */
  private section(title: string, follows: number): void {
    this.ensure(SECTION_H + Math.min(follows, 130));
    if (this.y < this.contentTop) { // the page header already draws the line
      this.y -= 8;
      this.rule(this.y);
      this.y -= 7;
    }
    this.text(title, MARGIN_X, this.y - 11, this.f.bold, 11, INK);
    this.y -= 17;
  }

  private ack(party: PartyRole): ReceiptAcknowledgement | undefined {
    return this.d.acknowledgements.find((a) => a.party === party);
  }

  // ── Sections ───────────────────────────────────────────────────────────────

  header(logo: PDFImage | null): void {
    const { handover, organization } = this.d;
    const radius = 31;
    const width = CONTENT_W - 2 * radius - COLUMN_GAP;
    const top = this.y;

    // The organisation that keeps the record, then what the document is.
    let x = MARGIN_X;
    let logoH = 0;
    if (logo) {
      const scale = Math.min(120 / logo.width, 32 / logo.height);
      logoH = logo.height * scale;
      this.page.drawImage(logo, { x, y: top - logoH, width: logo.width * scale, height: logoH });
      x += logo.width * scale + 10;
    }
    const orgWidth = MARGIN_X + width - x;
    const org = this.lines(organization.name, orgWidth, { font: this.f.bold, size: 11 });
    const orgH = heightOf(org);
    const rowH = Math.max(logoH, orgH);
    this.drawLines({ x, width: orgWidth, lines: org }, top - (rowH - orgH) / 2);
    this.y = top - rowH - 12;

    const number = handover.receiptNumber
      ? `Receipt number ${handover.receiptNumber}`
      : this.rejected
      ? "No receipt number: the handover was rejected"
      : "Receipt number not assigned";
    this.flow([{
      x: MARGIN_X,
      width,
      lines: [
        ...this.lines(this.rejected ? "Handover rejected" : "Handover receipt", width, {
          font: this.f.bold,
          size: 23,
          after: 1,
        }),
        ...this.lines(number, width, {
          font: handover.receiptNumber ? this.f.bold : this.f.regular,
          size: 11,
          after: 2,
        }),
        ...this.lines(
          `Type: ${typeLabel(handover.type)}   \u2022   Status: ${statusLabel(handover.status)}`,
          width,
          { color: MUTED },
        ),
      ],
    }]);

    const cx = RIGHT - radius;
    this.seal(cx, top - radius, radius);
    const word = this.rejected ? "Rejected" : "On record";
    const wordX = cx - this.f.bold.width(word, 9) / 2;
    this.text(word, wordX, top - 2 * radius - 12, this.f.bold, 9, this.rejected ? RED : GREEN);
    this.y = Math.min(this.y, top - 2 * radius - 16) - 10;
    this.rule(this.y);
    this.y -= 13;
  }

  /** Who gave what to whom: two people and the item on the thread between them. */
  thread(): void {
    const { asset, sender, receiver, handover } = this.d;
    const r = 22;
    const side = 152;
    const middle = CONTENT_W - 2 * side - 2 * 14;
    const mid = this.y - r;
    const left = MARGIN_X + side / 2;
    const centre = PAGE_W / 2;
    const right = RIGHT - side / 2;

    // From hand to hand. It is broken off after the item when the receiver did not take it.
    const reach = centre - left;
    this.stroke(
      `M0 0C${reach * 0.4} -26 ${reach * 0.6} 20 ${reach} 0`,
      left,
      mid,
      1,
      2,
      this.accent,
    );
    this.stroke(
      `M0 0C${reach * 0.4} -20 ${reach * 0.55} 0 ${reach - r - 4} 0`,
      centre,
      mid,
      1,
      2,
      this.accent,
      this.rejected ? [0.1, 5] : undefined,
    );
    if (!this.rejected) {
      this.stroke("M-6 -5L0 0L-6 5", right - r - 4, mid, 1, 2, this.accent);
    }

    this.face(left, mid, r, sender.name);
    this.face(right, mid, r, receiver.name);
    this.page.drawSvgPath(
      "M-12 -23H12A11 11 0 0 1 23 -12V12A11 11 0 0 1 12 23H-12A11 11 0 0 1 -23 12V-12A11 11 0 0 1 -12 -23Z",
      {
        x: centre,
        y: mid,
        color: WHITE,
        borderColor: this.accent,
        borderWidth: 1.75,
      },
    );
    this.stroke(BOX_ICON, centre, mid, 1, 1.5, INK);
    if (this.rejected || this.ack("receiver")) {
      const color = this.rejected ? RED : GREEN;
      const at = { x: right + 17, y: mid - 15 };
      this.page.drawCircle({ ...at, size: 8, color, borderColor: WHITE, borderWidth: 2 });
      this.stroke(this.rejected ? CROSS : TICK, at.x, at.y, 0.12, 1.5, WHITE);
    }
    this.y = mid - r - 9;

    const from = this.rejected
      ? "Offered by"
      : handover.type === "return"
      ? "Returned by"
      : "Given by";
    const item = [
      ...this.label("Item", middle),
      ...this.lines(asset.name, middle, { font: this.f.bold, size: 11.5, after: 1 }),
      ...this.lines(asset.assetTag, middle, { font: this.f.bold, size: 9 }),
    ];
    const details: [string, string | null][] = [
      ["Category", asset.category],
      ["Brand and model", brandModel(asset.brand, asset.model)],
      ["Serial number", asset.serialNumber],
    ];
    for (const [name, value] of details) {
      if (value?.trim()) {
        item.push(...this.lines(`${name}: ${value}`, middle, { size: 8.5, color: MUTED }));
      }
    }
    this.flow([
      { x: MARGIN_X, width: side, lines: this.person(from, sender, side), align: "center" },
      { x: centre - middle / 2, width: middle, lines: item, align: "center" },
      {
        x: RIGHT - side,
        width: side,
        lines: this.person(this.rejected ? "Offered to" : "Received by", receiver, side),
        align: "center",
      },
    ]);
    this.y -= 8;
  }

  private face(x: number, y: number, r: number, name: string): void {
    this.page.drawCircle({ x, y, size: r, color: WHITE, borderColor: INK, borderWidth: 1.5 });
    const letters = normalise(initials(name));
    if (letters && !this.f.bold.printed(letters).includes("\uFFFD")) {
      const w = this.f.bold.width(letters, 14);
      // Decoration: the name follows in full.
      this.page.pushOperators(
        PDFOperator.of(PDFOperatorNames.BeginMarkedContent, [PDFName.of("Artifact")]),
      );
      this.text(letters, x - w / 2, y - 5, this.f.bold, 14, INK);
      this.page.pushOperators(PDFOperator.of(PDFOperatorNames.EndMarkedContent));
    } else {
      this.page.drawCircle({ x, y: y + 6, size: 5, borderColor: INK, borderWidth: 1.5 });
      this.stroke(PERSON_ICON, x, y, 1, 1.5, INK);
    }
  }

  private person(label: string, p: ReceiptParty, width: number): Line[] {
    const small = { size: 8.5, color: MUTED };
    const out = [
      ...this.label(label, width),
      ...this.lines(p.name, width, { font: this.f.bold, size: 11.5, after: 1 }),
      ...this.lines(partyRoleLine(p), width, { size: 9 }),
    ];
    const unit = p.external ? p.company : p.department;
    if (unit?.trim()) out.push(...this.lines(unit, width, small));
    if (p.email?.trim()) out.push(...this.lines(p.email, width, small));
    return out;
  }

  /** What is out of the ordinary about the outcome, before the details. */
  statusNote(): void {
    const n = this.d.discrepancies.length;
    if (!this.rejected && n === 0) return;
    const message = this.rejected
      ? rejectionMessage(this.d)
      : `Accepted with ${n} recorded problem${n === 1 ? "" : "s"}, listed below.`;
    const color = this.rejected ? RED : AMBER;
    const lines = this.lines(message, CONTENT_W - 24, {
      font: this.f.bold,
      color,
      icon: this.rejected ? "cross" : "alert",
    });
    const h = heightOf(lines) + 14;
    this.ensure(h + 12);
    this.y -= 3;
    this.page.drawRectangle({
      x: MARGIN_X,
      y: this.y - h,
      width: CONTENT_W,
      height: h,
      borderColor: color,
      borderWidth: 1,
    });
    this.drawLines({ x: MARGIN_X + 12, width: CONTENT_W - 24, lines }, this.y - 6.5);
    this.y -= h + 9;
  }

  /** When and where. */
  facts(): void {
    const { handover, organization, location } = this.d;
    const width = (CONTENT_W - 2 * COLUMN_GAP) / 3;
    const moment = (label: string, iso: string) => {
      const t = timestampParts(iso, organization.timezone);
      return [
        ...this.label(label, width),
        ...this.lines(t.when, width, { font: this.f.bold, size: 10 }),
        ...(t.zone ? this.lines(t.zone, width, { size: 8.5, color: MUTED }) : []),
      ];
    };
    const started = moment("Started", handover.initiatedAt);
    if (handover.initiatedBy?.trim()) {
      started.push(
        ...this.lines(`By ${handover.initiatedBy}`, width, { size: 8.5, color: MUTED }),
      );
    }
    const cells = [
      moment(this.rejected ? "Rejected" : "Completed", handover.finalizedAt),
      started,
    ];
    if (location) {
      cells.push([
        ...this.label("Location", width),
        ...this.lines(location.name, width, { font: this.f.bold, size: 10 }),
        ...(location.address?.trim()
          ? this.lines(location.address, width, { size: 8.5, color: MUTED })
          : []),
      ]);
    }
    this.ensure(Math.min(Math.max(...cells.map(heightOf)), 130) + 9);
    this.rule(this.y);
    this.y -= 9;
    this.flow(cells.map((lines, i) => ({
      x: MARGIN_X + i * (width + COLUMN_GAP),
      width,
      lines,
    })));
  }

  condition(): void {
    const cells = (["sender", "receiver"] as PartyRole[]).map((party) => {
      const ack = this.ack(party);
      const person = party === "sender" ? this.d.sender : this.d.receiver;
      const moment = party === "receiver"
        ? this.rejected ? "When checked" : "When received"
        : this.rejected
        ? "When offered"
        : "When given";
      const out = this.label(`${moment}, by ${ack?.confirmedByName ?? person.name}`, HALF);
      if (!ack) return [...out, ...this.lines("Not inspected", HALF, { color: MUTED })];
      const [color, icon] = conditionStyle(ack.condition);
      out.push(
        ...this.lines(conditionLabel(ack.condition), HALF, {
          font: this.f.bold,
          size: 12,
          color,
          icon,
          after: 2,
        }),
      );
      if (ack.notes?.trim()) out.push(...this.lines(ack.notes, HALF));
      return out;
    });
    this.section("Condition", Math.max(...cells.map(heightOf)));
    this.flow(this.halves(cells), "Condition");
  }

  private halves(cells: Line[][]): Column[] {
    return cells.map((lines, i) => ({
      x: MARGIN_X + i * (HALF + COLUMN_GAP),
      width: HALF,
      lines,
    }));
  }

  notes(): void {
    const notes = this.d.handover.notes;
    if (!notes?.trim()) return;
    const lines = this.lines(notes, CONTENT_W);
    this.section("Handover notes", heightOf(lines));
    this.flow([{ x: MARGIN_X, width: CONTENT_W, lines }], "Handover notes");
  }

  problems(): void {
    const entries = this.d.discrepancies.map((p) => [
      ...this.lines(
        p.accessoryName
          ? `${discrepancyLabel(p.type)}: ${p.accessoryName}`
          : discrepancyLabel(p.type),
        CONTENT_W,
        { font: this.f.bold, color: AMBER, icon: "alert" },
      ),
      ...this.lines(p.description, CONTENT_W),
      ...this.lines(`Reported by ${p.reportedBy}`, CONTENT_W, {
        size: 8.5,
        color: MUTED,
        after: 7,
      }),
    ]);
    if (entries.length === 0) return;
    this.section(`Problems (${entries.length})`, heightOf(entries[0]));
    for (const lines of entries) {
      this.ensure(Math.min(heightOf(lines), 130));
      this.flow([{ x: MARGIN_X, width: CONTENT_W, lines }], "Problems");
    }
    this.y += 4;
  }

  /** A table whose headings repeat on every page. */
  accessories(): void {
    const { accessories } = this.d;
    if (accessories.length === 0) {
      // Worth a line: it settles that nothing else came with the item.
      const lines = this.lines("No accessories recorded.", CONTENT_W, { color: MUTED });
      this.section("Accessories", heightOf(lines));
      this.flow([{ x: MARGIN_X, width: CONTENT_W, lines }]);
      return;
    }
    const widths = [CONTENT_W - 50 - 2 * 100, 50, 100, 100];
    const xs = widths.map((_, i) => MARGIN_X + widths.slice(0, i).reduce((s, w) => s + w, 0));
    const state = (present: boolean | null, width: number): Line[] =>
      present === null
        ? this.lines(this.rejected ? "Not checked" : "Not recorded", width, {
          size: 9,
          color: MUTED,
        })
        : present
        ? this.lines("Present", width, { size: 9, color: GREEN_DARK, icon: "tick" })
        : this.lines("Missing", width, { size: 9, font: this.f.bold, color: RED, icon: "cross" });
    const rows = accessories.map((a) => [
      this.lines(a.name, widths[0] - 12, { size: 9 }),
      this.lines(String(a.quantity), widths[1], { size: 9 }),
      state(a.presentAtSend, widths[2]),
      state(a.presentAtReceipt, widths[3]),
    ]);
    const columns = (cells: Line[][]) =>
      cells.map((lines, i) => ({ x: xs[i], width: widths[i], lines }));
    const titles = [
      "Item",
      "Quantity",
      this.rejected ? "When offered" : "When given",
      this.rejected ? "When checked" : "When received",
    ].map((t, i) => this.lines(t, widths[i], { size: 8, color: MUTED }));
    const pad = 2.5;
    const heightOfRow = (row: Line[][]) => Math.max(...row.map(heightOf)) + 2 * pad;
    const head = () => {
      this.flow(columns(titles));
      this.y -= 2;
      this.rule(this.y, 0.75, MUTED);
    };

    this.section("Accessories", 14 + rows.slice(0, 3).reduce((s, r) => s + heightOfRow(r), 0));
    head();
    for (const [i, row] of rows.entries()) {
      if (this.y - heightOfRow(row) < FOOTER_TOP) {
        this.addPage();
        head();
      }
      this.y -= pad;
      this.flow(columns(row));
      this.y -= pad;
      if (i < rows.length - 1) this.rule(this.y, 0.5);
    }
  }

  async embedImage(bytes: Uint8Array | null | undefined): Promise<PDFImage | null> {
    if (!bytes || bytes.length < 8) return null;
    try {
      if (bytes[0] === 0x89 && bytes[1] === 0x50 && bytes[2] === 0x4e && bytes[3] === 0x47) {
        return await this.doc.embedPng(bytes);
      }
      if (bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) {
        return await this.doc.embedJpg(bytes);
      }
    } catch {
      // A corrupt or unsupported image is left out rather than failing the receipt.
    }
    return null;
  }

  async photos(bytes: Map<string, Uint8Array> | undefined, max: number): Promise<void> {
    const total = this.d.photos.length;
    if (total === 0) return;
    const shown: { img: PDFImage; label: string }[] = [];
    for (const photo of this.d.photos) {
      if (shown.length >= max) break;
      const img = await this.embedImage(bytes?.get(photo.storagePath));
      if (!img) continue;
      const caption = photo.caption?.trim();
      const party = partyLabel(photo.party);
      shown.push({ img, label: caption ? `${party}: ${caption}` : party });
    }
    const perRow = 3;
    const gap = 12;
    const cellW = (CONTENT_W - gap * (perRow - 1)) / perRow;
    const imgH = 108;
    // A photo that is on the record but not on paper is said to be so, never dropped silently.
    const printed = shown.length === 0
      ? `None of the ${total} photos could be printed here.`
      : `${shown.length} of ${total} photos are printed here.`;
    const missing = shown.length === total ? [] : this.lines(
      total === 1
        ? "The photo could not be printed here. The handover record lists it."
        : `${printed} The handover record lists all of them.`,
      CONTENT_W,
      { size: 8.5, color: MUTED },
    );
    this.section("Photos", shown.length ? imgH + 22 : heightOf(missing));
    if (shown.length) this.y -= 3;
    for (let i = 0; i < shown.length; i += perRow) {
      const captions = shown.slice(i, i + perRow).map((p, col) => ({
        x: MARGIN_X + col * (cellW + gap),
        width: cellW,
        lines: this.lines(p.label, cellW, { size: 8.5, color: MUTED }),
      }));
      this.ensure(imgH + 5 + Math.max(...captions.map((c) => heightOf(c.lines))));
      captions.forEach(({ x }, col) => {
        const { img } = shown[i + col];
        const scale = Math.min(cellW / img.width, imgH / img.height);
        const size = { width: img.width * scale, height: img.height * scale };
        const at = { x, y: this.y - size.height, ...size };
        this.page.drawImage(img, at);
        this.page.drawRectangle({ ...at, borderColor: LINE, borderWidth: 0.5 });
      });
      this.y -= imgH + 4;
      this.flow(captions);
      this.y -= 6;
    }
    if (missing.length) this.flow([{ x: MARGIN_X, width: CONTENT_W, lines: missing }]);
  }

  /** Each person's own statement, with the signature they drew. */
  async confirmations(signatures: Partial<Record<PartyRole, Uint8Array>>): Promise<void> {
    const parties: PartyRole[] = ["sender", "receiver"];
    const images: (PDFImage | null)[] = [];
    for (const party of parties) images.push(await this.embedImage(signatures[party]));
    const signed = images.some((i) => i !== null);
    const signatureH = signed ? 54 : 0;

    const cells = parties.map((party) => {
      const ack = this.ack(party);
      const person = party === "sender" ? this.d.sender : this.d.receiver;
      const out = this.lines(
        `${partyLabel(party)}: ${ack?.confirmedByName ?? person.name}`,
        HALF,
        { font: this.f.bold, size: 10.5, after: 2 },
      );
      if (!ack) {
        const none = "No electronic confirmation recorded.";
        return [...out, ...this.lines(none, HALF, { size: 9, color: MUTED })];
      }
      const verb = ack.decision === "rejected" ? "Rejected" : "Confirmed";
      const who = ack.confirmedByEmail
        ? `${ack.confirmedByName} (${ack.confirmedByEmail})`
        : ack.confirmedByName;
      const when = formatTimestamp(ack.acknowledgedAt, this.d.organization.timezone);
      const [color, icon]: [Color, Icon] = ack.decision === "rejected"
        ? [RED, "cross"]
        : ack.decision === "accepted_with_discrepancies"
        ? [AMBER, "alert"]
        : [GREEN_DARK, "tick"];
      return [
        ...out,
        ...this.lines(`Decision: ${decisionLabel(ack.decision)}`, HALF, {
          font: this.f.bold,
          color,
          icon,
          after: 2,
        }),
        ...this.lines(`${verb} electronically by ${who} on ${when}.`, HALF, { size: 9 }),
      ];
    });

    // Signature, name and statement belong on one page.
    const h = signatureH + Math.max(...cells.map(heightOf));
    this.ensure(Math.min(SECTION_H + h, 500));
    this.section("Confirmations", h);
    if (signed) {
      images.forEach((img, i) => {
        const x = MARGIN_X + i * (HALF + COLUMN_GAP);
        const base = this.y - signatureH + 8;
        if (img) {
          const scale = Math.min(170 / img.width, (signatureH - 10) / img.height);
          this.page.drawImage(img, {
            x,
            y: base + 1,
            width: img.width * scale,
            height: img.height * scale,
          });
        } else {
          this.text("No signature image", x, base + 5, this.f.regular, 8.5, MUTED);
        }
        this.rule(base, 0.75, INK, x, x + HALF);
      });
      this.y -= signatureH - 4;
    }
    this.flow(this.halves(cells));
  }

  footers(): void {
    const total = this.pages.length;
    const id = normalise(this.d.handover.id);
    const verify =
      `Verify: the SHA-256 of this file is recorded with the handover. Handover ID ${id}`;
    this.pages.forEach((page, i) => {
      this.page = page;
      this.rule(58);
      const made = "Generated by Handover \u00B7 Nothing changes hands without a record.";
      this.text(made, MARGIN_X, 46, this.f.bold, 8, INK);
      this.textRight(`Page ${i + 1} of ${total}`, 46, this.f.regular, 8, MUTED);
      this.text(verify, MARGIN_X, 35, this.f.regular, 8, MUTED);
      if (this.boxes) {
        const boxes =
          "An empty box stands for a character this document cannot print. The handover record has the full text.";
        this.text(boxes, MARGIN_X, 24, this.f.regular, 8, MUTED);
      }
    });
  }
}

function conditionStyle(c: string): [Color, Icon | undefined] {
  switch (c) {
    case "new":
    case "good":
    case "fair":
      return [INK, undefined];
    case "poor":
      return [AMBER, "alert"];
    default:
      return [RED, "alert"];
  }
}

/**
 * Explains a rejected handover. A rejection without a receiver acknowledgement was made by the
 * system because the receiver deleted their account (see docs/api/account-deletion.md).
 */
export function rejectionMessage(data: Pick<ReceiptData, "acknowledgements">): string {
  const byReceiver = data.acknowledgements.some((a) => a.party === "receiver");
  return byReceiver
    ? "The receiver rejected this handover. Custody did not change: the item stays with the sender."
    : "This handover was rejected automatically because the receiver's account was deleted. Custody did not change: the item stays with the sender.";
}
