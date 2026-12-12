import QRCode from 'qrcode';
import { computeSheetLayout, A4_3X8, mmToPx, qrSizeFor } from './labels';

/** The QR payload printed on asset labels (docs/api/assets.md §QR codes). */
export function assetQrPayload(qrToken: string): string {
  return `handover://a/${qrToken}`;
}

/**
 * The shareable invitation link: the public landing page `/invite/<token>` on this web app, which
 * opens the Android app (or explains how to install it). Same link as in the invitation email.
 */
export function inviteLink(token: string, origin: string = window.location.origin): string {
  return `${origin.replace(/\/+$/, '')}/invite/${encodeURIComponent(token)}`;
}

/** SVG data URL: crisp at any print size. */
export async function qrSvgDataUrl(payload: string): Promise<string> {
  const svg = await QRCode.toString(payload, {
    type: 'svg',
    margin: 0,
    errorCorrectionLevel: 'M',
    color: { dark: '#000000', light: '#ffffff' },
  });
  return `data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`;
}

export type LabelContent = {
  name: string;
  assetTag: string;
  qrToken: string;
  organizationName?: string;
};

/** Truncates text with an ellipsis so that it fits `maxWidth` on the canvas. */
function fitText(ctx: CanvasRenderingContext2D, text: string, maxWidth: number): string {
  if (ctx.measureText(text).width <= maxWidth) return text;
  let lo = 0;
  let hi = text.length;
  while (lo < hi) {
    const mid = Math.ceil((lo + hi) / 2);
    if (ctx.measureText(`${text.slice(0, mid)}…`).width <= maxWidth) lo = mid;
    else hi = mid - 1;
  }
  return `${text.slice(0, lo).trimEnd()}…`;
}

/** Splits text into at most `maxLines` lines that fit `maxWidth`. */
function wrapText(
  ctx: CanvasRenderingContext2D,
  text: string,
  maxWidth: number,
  maxLines: number,
): string[] {
  const words = text.split(/\s+/).filter(Boolean);
  const lines: string[] = [];
  let current = '';
  for (let i = 0; i < words.length; i++) {
    const word = words[i] as string;
    const candidate = current ? `${current} ${word}` : word;
    if (ctx.measureText(candidate).width <= maxWidth || !current) {
      current = candidate;
    } else {
      lines.push(current);
      current = word;
      if (lines.length === maxLines - 1) {
        current = words.slice(i).join(' ');
        break;
      }
    }
  }
  if (current) lines.push(current);
  return lines.slice(0, maxLines).map((line) => fitText(ctx, line, maxWidth));
}

/** Renders one label (same proportions as the printed sheet) to a 300 dpi PNG blob. */
export async function renderLabelPng(label: LabelContent, dpi = 300): Promise<Blob> {
  const { labelWidth, labelHeight } = computeSheetLayout(A4_3X8);
  const width = mmToPx(labelWidth, dpi);
  const height = mmToPx(labelHeight, dpi);
  const pad = mmToPx(3, dpi);
  const qrSide = mmToPx(qrSizeFor(labelWidth, labelHeight), dpi);

  const canvas = document.createElement('canvas');
  canvas.width = width;
  canvas.height = height;
  const ctx = canvas.getContext('2d');
  if (!ctx) throw new Error('Your browser cannot draw images.');

  ctx.fillStyle = '#ffffff';
  ctx.fillRect(0, 0, width, height);

  const qrCanvas = document.createElement('canvas');
  await QRCode.toCanvas(qrCanvas, assetQrPayload(label.qrToken), {
    margin: 0,
    width: qrSide,
    errorCorrectionLevel: 'M',
  });
  const qrY = Math.round((height - qrSide) / 2);
  ctx.imageSmoothingEnabled = false;
  ctx.drawImage(qrCanvas, pad, qrY, qrSide, qrSide);

  const textX = pad * 2 + qrSide;
  const textWidth = width - textX - pad;
  const font = 'Inter, "Segoe UI", Roboto, Helvetica, Arial, sans-serif';
  ctx.fillStyle = '#172B4D';
  ctx.textBaseline = 'top';

  const nameSize = Math.round(height * 0.12);
  ctx.font = `600 ${nameSize}px ${font}`;
  const nameLines = wrapText(ctx, label.name, textWidth, 2);
  let y = qrY;
  for (const line of nameLines) {
    ctx.fillText(line, textX, y);
    y += Math.round(nameSize * 1.2);
  }

  const tagSize = Math.round(height * 0.1);
  ctx.font = `700 ${tagSize}px ui-monospace, "SFMono-Regular", Menlo, Consolas, monospace`;
  ctx.fillText(fitText(ctx, label.assetTag, textWidth), textX, y + Math.round(tagSize * 0.3));

  if (label.organizationName) {
    const orgSize = Math.round(height * 0.075);
    ctx.font = `400 ${orgSize}px ${font}`;
    ctx.fillStyle = '#5E6C84';
    ctx.textBaseline = 'bottom';
    ctx.fillText(fitText(ctx, label.organizationName, textWidth), textX, qrY + qrSide);
  }

  return new Promise((resolve, reject) => {
    canvas.toBlob((blob) => {
      if (blob) resolve(blob);
      else reject(new Error('Could not create the image.'));
    }, 'image/png');
  });
}

export function downloadBlob(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

/** A safe file name for a label download, e.g. `label-AST-0001.png`. */
export function labelFileName(assetTag: string): string {
  const safe = assetTag.replace(/[^A-Za-z0-9._-]+/g, '-').replace(/^-+|-+$/g, '');
  return `label-${safe || 'asset'}.png`;
}
