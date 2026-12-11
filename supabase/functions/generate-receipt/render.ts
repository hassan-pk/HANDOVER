// Renders a handover receipt to PDF bytes. Pure: no network, no clock, no randomness. The same
// ReceiptData and images always produce byte-identical output, which is what lets the stored
// SHA-256 act as a tamper check and lets a retried upload be recognised as the same document.

import {
  type Color,
  PDFDocument,
  type PDFFont,
  type PDFImage,
  type PDFPage,
  rgb,
  StandardFonts,
} from "pdf-lib";
import {
  brandModel,
  conditionLabel,
  decisionLabel,
  discrepancyLabel,
  formatTimestamp,
  orDash,
  partyLabel,
  partyRoleLine,
  statusLabel,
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
const MARGIN_TOP = 48;
const FOOTER_TOP = 64; // content never goes below this y
const CONTENT_W = PAGE_W - 2 * MARGIN_X;

// ── Brand colours ────────────────────────────────────────────────────────────
const hex = (h: string): Color =>
  rgb(
    parseInt(h.slice(1, 3), 16) / 255,
    parseInt(h.slice(3, 5), 16) / 255,
    parseInt(h.slice(5, 7), 16) / 255,
  );
const NAVY = hex("#172B4D");
const BLUE = hex("#3977D5");
const TEXT = hex("#253858");
const MUTED = hex("#5E6C84");
const BORDER = hex("#DFE1E6");
const SURFACE = hex("#F4F5F7");
const BLUE_TINT = hex("#EBF2FC");
const SUCCESS = hex("#1F8A5B");
const SUCCESS_TINT = hex("#E6F4EE");
const WARNING = hex("#B7791F");
const WARNING_TINT = hex("#FDF4E3");
const ERROR = hex("#C53030");
const ERROR_TINT = hex("#FDECEC");

export const PRODUCER = "Handover receipt generator 1";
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
    regular: await doc.embedFont(StandardFonts.Helvetica),
    bold: await doc.embedFont(StandardFonts.HelveticaBold),
    italic: await doc.embedFont(StandardFonts.HelveticaOblique),
  };
  const r = new Renderer(doc, fonts, data);

  const finalized = new Date(data.handover.finalizedAt);
  const stamp = Number.isNaN(finalized.getTime()) ? new Date(0) : finalized;
  const title = data.handover.status === "rejected"
    ? `Handover Rejected \u2014 ${data.asset.assetTag}`
    : `Handover Receipt ${data.handover.receiptNumber ?? data.handover.id}`;
  doc.setTitle(r.clean(title));
  doc.setAuthor(r.clean(data.organization.name));
  doc.setSubject(r.clean(`Handover ${data.handover.id}`));
  doc.setKeywords(["handover", data.handover.id]);
  doc.setProducer(PRODUCER);
  doc.setCreator(CREATOR);
  doc.setCreationDate(stamp);
  doc.setModificationDate(stamp);

  const logo = await r.embedImage(images.logo);
  r.header(logo);
  r.statusBanner();
  r.assetSection();
  r.partiesSection();
  r.conditionSection();
  r.accessoriesSection();
  r.discrepanciesSection();
  await r.photosSection(images.photos, Math.min(options.maxPhotos ?? MAX_PHOTOS, MAX_PHOTOS));
  await r.confirmationsSection(images.signatures ?? {});
  r.footers();

  return await doc.save({ useObjectStreams: true });
}

interface Fonts {
  regular: PDFFont;
  bold: PDFFont;
  italic: PDFFont;
}

interface Cell {
  text: string;
  font?: PDFFont;
  color?: Color;
}

interface Column {
  title: string;
  width: number;
  align?: "left" | "right" | "center";
}

class Renderer {
  private page!: PDFPage;
  private y = 0;
  private readonly pages: PDFPage[] = [];
  private readonly encodable = new Map<string, string>();
  /** Heading accent: the organisation's brand colour when branding is enabled, else Handover blue. */
  private readonly accent: Color;

  constructor(
    private readonly doc: PDFDocument,
    private readonly f: Fonts,
    private readonly d: ReceiptData,
  ) {
    const brand = d.organization.brandColor;
    this.accent = brand && /^#[0-9A-Fa-f]{6}$/.test(brand) ? hex(brand) : BLUE;
    this.addPage(false);
  }

  // ── Text primitives ────────────────────────────────────────────────────────

  /**
   * Makes text safe for the standard (WinAnsi) fonts: characters they cannot encode are first
   * reduced to their unaccented form ("ł" stays "?" but "ő" becomes "o"), and failing that become
   * "?". Control characters other than newlines are dropped; tabs become spaces.
   */
  clean(text: string): string {
    let out = "";
    for (const ch of text.replace(/\r\n?/g, "\n").replace(/\t/g, " ")) {
      if (ch === "\n") {
        out += ch;
        continue;
      }
      const cp = ch.codePointAt(0)!;
      if (cp < 0x20 || (cp >= 0x7f && cp < 0xa0)) continue;
      out += this.encodeChar(ch);
    }
    return out;
  }

  private encodeChar(ch: string): string {
    const hit = this.encodable.get(ch);
    if (hit !== undefined) return hit;
    let result = "?";
    if (this.canEncode(ch)) {
      result = ch;
    } else {
      const base = ch.normalize("NFKD").replace(/\p{M}/gu, "");
      if (base && base !== ch && [...base].every((c) => this.canEncode(c))) result = base;
    }
    this.encodable.set(ch, result);
    return result;
  }

  private canEncode(ch: string): boolean {
    try {
      // Helvetica, Helvetica-Bold and Helvetica-Oblique share the WinAnsi encoding.
      this.f.regular.widthOfTextAtSize(ch, 10);
      return true;
    } catch {
      return false;
    }
  }

  /** Wraps already-cleaned text to `width`, honouring newlines and breaking over-long words. */
  wrap(text: string, font: PDFFont, size: number, width: number): string[] {
    const lines: string[] = [];
    for (const para of text.split("\n")) {
      const words = para.split(/ +/).filter((w) => w !== "");
      if (words.length === 0) {
        lines.push("");
        continue;
      }
      let line = "";
      for (const word of words) {
        const candidate = line ? `${line} ${word}` : word;
        if (font.widthOfTextAtSize(candidate, size) <= width) {
          line = candidate;
          continue;
        }
        if (line) lines.push(line);
        // A single word wider than the column is split character by character.
        let rest = word;
        while (font.widthOfTextAtSize(rest, size) > width) {
          let n = rest.length - 1;
          while (n > 1 && font.widthOfTextAtSize(rest.slice(0, n), size) > width) n--;
          lines.push(rest.slice(0, n));
          rest = rest.slice(n);
        }
        line = rest;
      }
      lines.push(line);
    }
    // Trailing blank lines add nothing but height.
    while (lines.length > 1 && lines[lines.length - 1] === "") lines.pop();
    return lines;
  }

  private text(
    s: string,
    x: number,
    y: number,
    font: PDFFont,
    size: number,
    color: Color = TEXT,
  ): void {
    if (s) this.page.drawText(s, { x, y, font, size, color });
  }

  private textRight(s: string, right: number, y: number, font: PDFFont, size: number, c: Color) {
    this.text(s, right - font.widthOfTextAtSize(s, size), y, font, size, c);
  }

  private lineHeight(size: number): number {
    return size * 1.35;
  }

  // ── Pagination ─────────────────────────────────────────────────────────────

  private addPage(continuation = true): void {
    this.page = this.doc.addPage([PAGE_W, PAGE_H]);
    this.pages.push(this.page);
    this.y = PAGE_H - MARGIN_TOP;
    if (continuation) this.continuationHeader();
  }

  /** Starts a new page unless `h` points still fit above the footer. */
  private ensure(h: number): void {
    if (this.y - h < FOOTER_TOP) this.addPage();
  }

  private get room(): number {
    return this.y - FOOTER_TOP;
  }

  private continuationHeader(): void {
    const { organization, handover } = this.d;
    const y = this.y - 10;
    this.text(this.clean(organization.name), MARGIN_X, y, this.f.bold, 9, NAVY);
    const right = handover.receiptNumber
      ? `Receipt ${handover.receiptNumber} (continued)`
      : "Handover Rejected (continued)";
    this.textRight(this.clean(right), PAGE_W - MARGIN_X, y, this.f.regular, 9, MUTED);
    this.page.drawLine({
      start: { x: MARGIN_X, y: y - 8 },
      end: { x: PAGE_W - MARGIN_X, y: y - 8 },
      thickness: 0.75,
      color: BORDER,
    });
    this.y = y - 26;
  }

  // ── Building blocks ────────────────────────────────────────────────────────

  private sectionTitle(title: string, keepWith = 48): void {
    this.ensure(26 + keepWith);
    this.y -= 10;
    const y = this.y - 11;
    this.page.drawRectangle({ x: MARGIN_X, y: y - 2, width: 3, height: 13, color: this.accent });
    this.text(title, MARGIN_X + 10, y, this.f.bold, 11.5, NAVY);
    this.y = y - 8;
    this.page.drawLine({
      start: { x: MARGIN_X, y: this.y },
      end: { x: PAGE_W - MARGIN_X, y: this.y },
      thickness: 0.5,
      color: BORDER,
    });
    this.y -= 10;
  }

  /** Draws a paragraph that may continue on following pages. */
  private paragraph(
    raw: string,
    opts: { x?: number; width?: number; font?: PDFFont; size?: number; color?: Color } = {},
  ): void {
    const x = opts.x ?? MARGIN_X;
    const width = opts.width ?? CONTENT_W;
    const font = opts.font ?? this.f.regular;
    const size = opts.size ?? 9.5;
    const lh = this.lineHeight(size);
    for (const line of this.wrap(this.clean(raw), font, size, width)) {
      this.ensure(lh);
      this.text(line, x, this.y - size, font, size, opts.color ?? TEXT);
      this.y -= lh;
    }
  }

  /** Label/value pairs in a two-column grid. */
  private fieldGrid(fields: [string, string][]): void {
    const gap = 20;
    const colW = (CONTENT_W - gap) / 2;
    for (let i = 0; i < fields.length; i += 2) {
      const row = fields.slice(i, i + 2).map(([label, value]) => ({
        label: this.clean(label.toUpperCase()),
        lines: this.wrap(this.clean(value), this.f.regular, 10, colW),
      }));
      const h = 12 + Math.max(...row.map((c) => c.lines.length)) * this.lineHeight(10) + 3;
      this.ensure(h);
      row.forEach((cell, col) => {
        const x = MARGIN_X + col * (colW + gap);
        this.text(cell.label, x, this.y - 7, this.f.bold, 7, MUTED);
        cell.lines.forEach((line, n) => {
          this.text(line, x, this.y - 20 - n * this.lineHeight(10), this.f.regular, 10, TEXT);
        });
      });
      this.y -= h;
    }
  }

  private chip(label: string, x: number, y: number, fg: Color, bg: Color): number {
    const size = 7.5;
    const w = this.f.bold.widthOfTextAtSize(label, size) + 12;
    this.page.drawRectangle({ x, y: y - 4, width: w, height: 14, color: bg });
    this.text(label, x + 6, y, this.f.bold, size, fg);
    return w;
  }

  /** Simple table with a repeated header row; rows split across pages line by line. */
  private table(columns: Column[], rows: { cells: Cell[]; fill?: Color }[]): void {
    const size = 9;
    const lh = this.lineHeight(size);
    const padX = 6;
    const padY = 5;
    const header = () => {
      this.ensure(20 + lh + 2 * padY);
      this.page.drawRectangle({
        x: MARGIN_X,
        y: this.y - 18,
        width: CONTENT_W,
        height: 18,
        color: SURFACE,
      });
      let x = MARGIN_X;
      for (const c of columns) {
        const title = this.clean(c.title.toUpperCase());
        this.alignedText(title, x, c, padX, this.y - 12, this.f.bold, 7, MUTED);
        x += c.width;
      }
      this.y -= 18;
    };
    header();
    for (const row of rows) {
      const wrapped = row.cells.map((cell, i) =>
        this.wrap(
          this.clean(cell.text),
          cell.font ?? this.f.regular,
          size,
          columns[i].width - 2 * padX,
        )
      );
      const total = Math.max(...wrapped.map((l) => l.length));
      let done = 0;
      while (done < total) {
        let fit = Math.floor((this.room - 2 * padY) / lh);
        if (fit < 1) {
          this.addPage();
          header();
          fit = Math.floor((this.room - 2 * padY) / lh);
        }
        const take = Math.min(fit, total - done);
        const h = take * lh + 2 * padY;
        if (row.fill) {
          this.page.drawRectangle({
            x: MARGIN_X,
            y: this.y - h,
            width: CONTENT_W,
            height: h,
            color: row.fill,
          });
        }
        let x = MARGIN_X;
        columns.forEach((c, i) => {
          const cell = row.cells[i];
          wrapped[i].slice(done, done + take).forEach((line, n) => {
            const y = this.y - padY - size - n * lh + 1.5;
            this.alignedText(line, x, c, padX, y, cell.font ?? this.f.regular, size, cell.color);
          });
          x += c.width;
        });
        this.y -= h;
        this.page.drawLine({
          start: { x: MARGIN_X, y: this.y },
          end: { x: PAGE_W - MARGIN_X, y: this.y },
          thickness: 0.5,
          color: BORDER,
        });
        done += take;
        if (done < total) {
          this.addPage();
          header();
        }
      }
    }
  }

  private alignedText(
    s: string,
    x: number,
    c: Column,
    padX: number,
    y: number,
    font: PDFFont,
    size: number,
    color: Color = TEXT,
  ): void {
    const w = font.widthOfTextAtSize(s, size);
    const left = c.align === "right"
      ? x + c.width - padX - w
      : c.align === "center"
      ? x + (c.width - w) / 2
      : x + padX;
    this.text(s, left, y, font, size, color);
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

  private drawFitted(img: PDFImage, x: number, top: number, maxW: number, maxH: number) {
    const scale = Math.min(maxW / img.width, maxH / img.height, 1e9);
    const w = img.width * scale;
    const h = img.height * scale;
    this.page.drawImage(img, {
      x: x + (maxW - w) / 2,
      y: top - maxH + (maxH - h) / 2,
      width: w,
      height: h,
    });
  }

  // ── Sections ───────────────────────────────────────────────────────────────

  header(logo: PDFImage | null): void {
    const { handover, organization } = this.d;
    const rejected = handover.status === "rejected";
    const top = this.y;

    // Left: logo + organisation.
    let textX = MARGIN_X;
    if (logo) {
      const maxW = 110;
      const maxH = 44;
      const scale = Math.min(maxW / logo.width, maxH / logo.height);
      const w = logo.width * scale;
      const h = logo.height * scale;
      this.page.drawImage(logo, { x: MARGIN_X, y: top - h, width: w, height: h });
      textX = MARGIN_X + w + 12;
    }
    const orgW = PAGE_W / 2 - textX;
    const orgLines = this.wrap(this.clean(organization.name), this.f.bold, 13, orgW).slice(0, 2);
    orgLines.forEach((line, i) => this.text(line, textX, top - 14 - i * 16, this.f.bold, 13, NAVY));
    this.text(
      "Asset handover record",
      textX,
      top - 14 - orgLines.length * 16,
      this.f.regular,
      8.5,
      MUTED,
    );

    // Right: title, receipt number, chips.
    const right = PAGE_W - MARGIN_X;
    const title = rejected ? "Handover Rejected" : "Handover Receipt";
    this.textRight(title, right, top - 20, this.f.bold, 20, rejected ? ERROR : NAVY);
    const number = handover.receiptNumber
      ? `Receipt No. ${this.clean(handover.receiptNumber)}`
      : rejected
      ? "No receipt number \u2014 transfer rejected"
      : "Receipt number not assigned";
    this.textRight(
      number,
      right,
      top - 36,
      handover.receiptNumber ? this.f.bold : this.f.italic,
      10,
      handover.receiptNumber ? this.accent : MUTED,
    );
    const status = statusLabel(handover.status).toUpperCase();
    const type = typeLabel(handover.type).toUpperCase();
    const statusFg = rejected ? ERROR : SUCCESS;
    const statusBg = rejected ? ERROR_TINT : SUCCESS_TINT;
    const statusW = this.f.bold.widthOfTextAtSize(status, 7.5) + 12;
    const typeW = this.f.bold.widthOfTextAtSize(type, 7.5) + 12;
    const chipY = top - 54;
    this.chip(status, right - statusW, chipY, statusFg, statusBg);
    this.chip(type, right - statusW - 6 - typeW, chipY, BLUE, BLUE_TINT);

    this.y = Math.min(top - 66, top - (logo ? 50 : 0) - 8);
    this.page.drawRectangle({
      x: MARGIN_X,
      y: this.y - 2,
      width: CONTENT_W,
      height: 2,
      color: this.accent,
    });
    this.y -= 8;
  }

  statusBanner(): void {
    const { handover, discrepancies } = this.d;
    let message: string | null = null;
    let fg = WARNING;
    let bg = WARNING_TINT;
    if (handover.status === "rejected") {
      message = rejectionMessage(this.d);
      fg = ERROR;
      bg = ERROR_TINT;
    } else if (discrepancies.length > 0) {
      const n = discrepancies.length;
      message = `Accepted with ${n} recorded discrepanc${n === 1 ? "y" : "ies"} \u2014 see below.`;
    }
    if (!message) return;
    const lines = this.wrap(message, this.f.bold, 9.5, CONTENT_W - 24);
    const h = lines.length * this.lineHeight(9.5) + 14;
    this.y -= 6;
    this.ensure(h);
    this.page.drawRectangle({ x: MARGIN_X, y: this.y - h, width: CONTENT_W, height: h, color: bg });
    this.page.drawRectangle({ x: MARGIN_X, y: this.y - h, width: 3, height: h, color: fg });
    lines.forEach((line, i) =>
      this.text(
        line,
        MARGIN_X + 12,
        this.y - 7 - 9.5 - i * this.lineHeight(9.5) + 1.5,
        this.f.bold,
        9.5,
        fg,
      )
    );
    this.y -= h;
  }

  assetSection(): void {
    const a = this.d.asset;
    this.sectionTitle("Asset");
    this.fieldGrid([
      ["Asset", a.name],
      ["Asset tag", a.assetTag],
      ["Category", a.category],
      ["Brand / model", brandModel(a.brand, a.model)],
      ["Serial number", orDash(a.serialNumber)],
    ]);
  }

  partiesSection(): void {
    const { sender, receiver, handover, organization, location } = this.d;
    this.sectionTitle("Parties", 110);
    const arrowW = 28;
    const boxW = (CONTENT_W - arrowW) / 2;
    const pad = 10;
    const boxes = [
      this.partyLines("FROM", sender, boxW - 2 * pad),
      this.partyLines("TO", receiver, boxW - 2 * pad),
    ];
    const h = Math.max(...boxes.map((b) => b.height)) + 2 * pad;
    this.ensure(h);
    boxes.forEach((box, i) => {
      const x = MARGIN_X + i * (boxW + arrowW);
      this.page.drawRectangle({
        x,
        y: this.y - h,
        width: boxW,
        height: h,
        color: SURFACE,
        borderColor: BORDER,
        borderWidth: 0.5,
      });
      let y = this.y - pad;
      for (const line of box.lines) {
        y -= line.size;
        this.text(line.text, x + pad, y, line.font, line.size, line.color);
        y -= line.after;
      }
    });
    // Arrow between the boxes.
    const ax = MARGIN_X + boxW + 6;
    const ay = this.y - h / 2;
    this.page.drawLine({
      start: { x: ax, y: ay },
      end: { x: ax + arrowW - 12, y: ay },
      thickness: 1.5,
      color: BLUE,
    });
    this.page.drawSvgPath(`M 0 0 L -6 -4 L -6 4 Z`, {
      x: ax + arrowW - 10,
      y: ay,
      color: BLUE,
    });
    this.y -= h + 10;

    const tz = organization.timezone;
    const finalLabel = handover.status === "rejected" ? "Rejected at" : "Completed at";
    const fields: [string, string][] = [
      [
        "Location",
        location ? [location.name, location.address].filter(Boolean).join(", ") : "Not recorded",
      ],
      ["Initiated by", orDash(handover.initiatedBy)],
      ["Initiated at", formatTimestamp(handover.initiatedAt, tz)],
      [finalLabel, formatTimestamp(handover.finalizedAt, tz)],
    ];
    this.fieldGrid(fields);
    if (handover.notes && handover.notes.trim()) {
      this.ensure(30);
      this.text("HANDOVER NOTES", MARGIN_X, this.y - 7, this.f.bold, 7, MUTED);
      this.y -= 12;
      this.paragraph(handover.notes);
      this.y -= 4;
    }
  }

  private partyLines(caption: string, p: ReceiptParty, width: number) {
    const lines: { text: string; font: PDFFont; size: number; color: Color; after: number }[] = [];
    const push = (raw: string, font: PDFFont, size: number, color: Color, after: number) => {
      const wrapped = this.wrap(this.clean(raw), font, size, width);
      wrapped.forEach((text, i) =>
        lines.push({ text, font, size, color, after: i === wrapped.length - 1 ? after : 3 })
      );
    };
    push(caption, this.f.bold, 7.5, BLUE, 6);
    push(p.name, this.f.bold, 11, NAVY, 5);
    push(partyRoleLine(p), this.f.regular, 9, TEXT, 4);
    const org = p.external ? p.company : p.department;
    push(
      org ? org : p.external ? "Company not recorded" : "No department",
      this.f.regular,
      9,
      MUTED,
      4,
    );
    if (p.email) push(p.email, this.f.regular, 9, MUTED, 0);
    const height = lines.reduce((s, l) => s + l.size + l.after, 0);
    return { lines, height };
  }

  conditionSection(): void {
    this.sectionTitle("Condition at handover");
    for (const party of ["sender", "receiver"] as PartyRole[]) {
      const ack = this.ack(party);
      this.ensure(40);
      const label = `${partyLabel(party)} inspection`;
      this.text(label, MARGIN_X, this.y - 10, this.f.bold, 10, NAVY);
      const x = MARGIN_X + this.f.bold.widthOfTextAtSize(label, 10) + 10;
      if (ack) {
        const [fg, bg] = conditionColors(ack.condition);
        this.chip(conditionLabel(ack.condition).toUpperCase(), x, this.y - 9, fg, bg);
      } else {
        this.text("Not inspected", x, this.y - 10, this.f.italic, 9.5, MUTED);
      }
      this.y -= 20;
      const notes = ack?.notes?.trim();
      if (notes) {
        this.paragraph(notes, { x: MARGIN_X + 10, width: CONTENT_W - 10 });
      } else if (ack) {
        this.paragraph("No notes.", { x: MARGIN_X + 10, font: this.f.italic, color: MUTED });
      }
      this.y -= 8;
    }
  }

  accessoriesSection(): void {
    const { accessories, handover } = this.d;
    this.sectionTitle("Accessories");
    if (accessories.length === 0) {
      this.paragraph("No accessories recorded.", { font: this.f.italic, color: MUTED });
      return;
    }
    const columns: Column[] = [
      { title: "Item", width: CONTENT_W - 50 - 2 * 110 },
      { title: "Qty", width: 50, align: "center" },
      { title: "At send", width: 110, align: "center" },
      { title: "At receipt", width: 110, align: "center" },
    ];
    const rows = accessories.map((a) => {
      const missingAtSend = !a.presentAtSend;
      const missingAtReceipt = a.presentAtReceipt === false;
      const atReceipt: Cell = a.presentAtReceipt === null
        ? {
          text: handover.status === "rejected" ? "Not checked" : "Not recorded",
          font: this.f.italic,
          color: MUTED,
        }
        : a.presentAtReceipt
        ? { text: "Present", color: SUCCESS }
        : { text: "MISSING", font: this.f.bold, color: ERROR };
      return {
        cells: [
          { text: a.name, font: this.f.bold },
          { text: String(a.quantity) },
          missingAtSend
            ? { text: "MISSING", font: this.f.bold, color: ERROR }
            : { text: "Present", color: SUCCESS },
          atReceipt,
        ],
        fill: missingAtSend || missingAtReceipt ? ERROR_TINT : undefined,
      };
    });
    this.table(columns, rows);
  }

  discrepanciesSection(): void {
    const { discrepancies } = this.d;
    if (discrepancies.length === 0) return;
    this.sectionTitle("Discrepancies");
    const columns: Column[] = [
      { title: "Type", width: 110 },
      { title: "Description", width: CONTENT_W - 110 - 130 },
      { title: "Reported by", width: 130 },
    ];
    this.table(
      columns,
      discrepancies.map((d) => ({
        cells: [
          { text: discrepancyLabel(d.type), font: this.f.bold, color: WARNING },
          {
            text: d.accessoryName
              ? `${d.description}\nAccessory: ${d.accessoryName}`
              : d.description,
          },
          { text: d.reportedBy },
        ],
      })),
    );
  }

  async photosSection(bytes: Map<string, Uint8Array> | undefined, max: number): Promise<void> {
    if (!bytes || bytes.size === 0 || max <= 0) return;
    const embedded: { img: PDFImage; label: string }[] = [];
    for (const photo of this.d.photos) {
      if (embedded.length >= max) break;
      const img = await this.embedImage(bytes.get(photo.storagePath));
      if (!img) continue;
      const caption = photo.caption?.trim();
      embedded.push({
        img,
        label: caption ? `${partyLabel(photo.party)}: ${caption}` : partyLabel(photo.party),
      });
    }
    if (embedded.length === 0) return;
    const perRow = 3;
    const gap = 12;
    const cellW = (CONTENT_W - gap * (perRow - 1)) / perRow;
    const imgH = 110;
    const rowH = imgH + 22;
    this.sectionTitle("Photos", rowH);
    for (let i = 0; i < embedded.length; i += perRow) {
      this.ensure(rowH);
      embedded.slice(i, i + perRow).forEach((p, col) => {
        const x = MARGIN_X + col * (cellW + gap);
        this.page.drawRectangle({
          x,
          y: this.y - imgH,
          width: cellW,
          height: imgH,
          color: SURFACE,
          borderColor: BORDER,
          borderWidth: 0.5,
        });
        this.drawFitted(p.img, x + 2, this.y - 2, cellW - 4, imgH - 4);
        const label = this.wrap(this.clean(p.label), this.f.regular, 8, cellW)[0] ?? "";
        this.text(label, x, this.y - imgH - 11, this.f.regular, 8, MUTED);
      });
      this.y -= rowH;
    }
  }

  async confirmationsSection(signatures: Partial<Record<PartyRole, Uint8Array>>): Promise<void> {
    this.sectionTitle("Confirmations", 70);
    const tz = this.d.organization.timezone;
    for (const party of ["sender", "receiver"] as PartyRole[]) {
      const ack = this.ack(party);
      const x = MARGIN_X + 12;
      const width = CONTENT_W - 12;
      if (!ack) {
        const lines = this.wrap(
          `${partyLabel(party)}: no electronic confirmation recorded.`,
          this.f.italic,
          9.5,
          width,
        );
        this.blockWithBar(lines.length * this.lineHeight(9.5) + 8, MUTED, (top) => {
          lines.forEach((l, i) =>
            this.text(l, x, top - 9.5 - i * this.lineHeight(9.5), this.f.italic, 9.5, MUTED)
          );
        });
        continue;
      }
      const verb = ack.decision === "rejected" ? "Rejected" : "Confirmed";
      const who = ack.confirmedByEmail
        ? `${ack.confirmedByName} (${ack.confirmedByEmail})`
        : ack.confirmedByName;
      const statement = this.wrap(
        this.clean(
          `${verb} electronically by ${who} on ${formatTimestamp(ack.acknowledgedAt, tz)}.`,
        ),
        this.f.regular,
        9.5,
        width,
      );
      const sig = await this.embedImage(signatures[party]);
      const sigH = sig ? 64 : 0;
      const lh = this.lineHeight(9.5);
      const h = 14 + 4 + statement.length * lh + 14 + (sig ? sigH + 16 : 0) + 4;
      const color = ack.decision === "rejected"
        ? ERROR
        : ack.decision === "accepted_with_discrepancies"
        ? WARNING
        : SUCCESS;
      this.blockWithBar(h, color, (top) => {
        let y = top - 10;
        this.text(partyLabel(party).toUpperCase(), x, y, this.f.bold, 7.5, BLUE);
        y -= 4;
        for (const line of statement) {
          y -= lh;
          this.text(line, x, y + 2.5, this.f.regular, 9.5, TEXT);
        }
        y -= 12;
        this.text("Decision:", x, y, this.f.bold, 9.5, NAVY);
        this.text(
          decisionLabel(ack.decision),
          x + this.f.bold.widthOfTextAtSize("Decision:", 9.5) + 4,
          y,
          this.f.bold,
          9.5,
          color,
        );
        if (sig) {
          y -= 6;
          const sigW = 180;
          const scale = Math.min(sigW / sig.width, sigH / sig.height);
          const w = sig.width * scale;
          const sh = sig.height * scale;
          this.page.drawImage(sig, { x, y: y - sigH + (sigH - sh), width: w, height: sh });
          y -= sigH;
          this.page.drawLine({
            start: { x, y: y - 1 },
            end: { x: x + sigW, y: y - 1 },
            thickness: 0.5,
            color: MUTED,
          });
          this.text("Drawn signature", x, y - 10, this.f.regular, 7, MUTED);
        }
      });
    }
  }

  private blockWithBar(h: number, bar: Color, draw: (top: number) => void): void {
    this.ensure(h + 8);
    this.page.drawRectangle({ x: MARGIN_X, y: this.y - h, width: 3, height: h, color: bar });
    draw(this.y);
    this.y -= h + 10;
  }

  private ack(party: PartyRole): ReceiptAcknowledgement | undefined {
    return this.d.acknowledgements.find((a) => a.party === party);
  }

  footers(): void {
    const total = this.pages.length;
    const tagline = "Generated by Handover · Nothing changes hands without a record.";
    const verify = `Verify: SHA-256 of this file is recorded with the handover · Handover ID ${
      this.clean(this.d.handover.id)
    }`;
    this.pages.forEach((page, i) => {
      this.page = page;
      page.drawLine({
        start: { x: MARGIN_X, y: 44 },
        end: { x: PAGE_W - MARGIN_X, y: 44 },
        thickness: 0.5,
        color: BORDER,
      });
      this.text(tagline, MARGIN_X, 32, this.f.bold, 7.5, NAVY);
      this.textRight(
        `Page ${i + 1} of ${total}`,
        PAGE_W - MARGIN_X,
        32,
        this.f.regular,
        7.5,
        MUTED,
      );
      this.text(verify, MARGIN_X, 21, this.f.regular, 7, MUTED);
    });
  }
}

function conditionColors(c: string): [Color, Color] {
  switch (c) {
    case "new":
    case "good":
      return [SUCCESS, SUCCESS_TINT];
    case "fair":
      return [BLUE, BLUE_TINT];
    case "poor":
      return [WARNING, WARNING_TINT];
    default:
      return [ERROR, ERROR_TINT];
  }
}

/**
 * Banner text of a rejected handover. A rejection without a receiver acknowledgement was made by
 * the system because the receiver deleted their account (see docs/api/account-deletion.md).
 */
export function rejectionMessage(data: Pick<ReceiptData, "acknowledgements">): string {
  const byReceiver = data.acknowledgements.some((a) => a.party === "receiver");
  return byReceiver
    ? "The receiver rejected this handover. Custody did not change: the asset remains with the sender."
    : "This handover was rejected automatically because the receiver's account was deleted. Custody did not change: the asset remains with the sender.";
}
