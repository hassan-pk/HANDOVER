import type { Condition, GuestView } from '../../desk/types';
import { CONDITION_LABEL } from '../../lib/format';
import { longDay, moment } from './words';

/** What the guest keeps. `own` is missing when the link had been signed before this visit. */
export interface ReceiptData {
  view: GuestView;
  signedAt: string;
  own: { name: string; condition: Condition; note: string; signature: string | null } | null;
}

export function receiptRows({ view, signedAt, own }: ReceiptData): [string, string][] {
  const item = [view.itemName, view.itemTag].filter(Boolean).join(', ');
  const borrower = own?.name ?? view.borrowerName;
  const back = view.kind === 'back';
  return [
    ['What', item],
    [back ? 'Given back by' : 'Lent by', back ? borrower : view.lenderName],
    ['To', back ? view.lenderName : borrower],
    // Once signed, the view holds the condition that was signed for.
    ['Condition', CONDITION_LABEL[own?.condition ?? view.condition]],
    ...(own?.note ? ([['Note', own.note]] as [string, string][]) : []),
    ...(back ? [] : ([['Bring it back by', longDay(view.dueOn)]] as [string, string][])),
    ['Signed', moment(signedAt)],
  ];
}

export function receiptTitle(view: GuestView): string {
  return view.kind === 'out' ? 'Loan receipt' : 'Return receipt';
}

const FONT = "Onest, 'Segoe UI', Roboto, sans-serif";

function wrap(ctx: CanvasRenderingContext2D, text: string, width: number): string[] {
  const lines: string[] = [];
  let line = '';
  for (const word of text.split(/\s+/)) {
    const next = line ? `${line} ${word}` : word;
    if (line && ctx.measureText(next).width > width) {
      lines.push(line);
      line = word;
    } else line = next;
  }
  return [...lines, line];
}

function loadImage(src: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const image = new Image();
    image.onload = () => resolve(image);
    image.onerror = () => reject(new Error('The signature could not be drawn.'));
    image.src = src;
  });
}

/** The receipt as a picture: every phone can keep and forward one, unlike a printed page. */
export async function receiptImage(data: ReceiptData): Promise<Blob> {
  const width = 1080;
  const margin = 90;
  const valueWidth = 560;
  const canvas = document.createElement('canvas');
  const ctx = canvas.getContext('2d');
  if (!ctx) throw new Error('This browser can’t make a picture.');
  ctx.font = `600 38px ${FONT}`;
  const rows = receiptRows(data).map(
    ([label, value]) => [label, wrap(ctx, value, valueWidth)] as const,
  );
  const signature = data.own?.signature ? await loadImage(data.own.signature) : null;
  const typed = data.own && !signature ? data.own.name : null;
  ctx.font = `400 36px ${FONT}`;
  const organization = wrap(ctx, data.view.organizationName, width - 2 * margin);
  const head = 222 + organization.length * 48;
  const rowsHeight = rows.reduce((sum, [, lines]) => sum + lines.length * 50 + 30, 0);
  const height = head - 20 + rowsHeight + (signature ? 270 : typed ? 170 : 0) + 130;
  canvas.width = width;
  canvas.height = height;

  ctx.fillStyle = '#ffffff';
  ctx.fillRect(0, 0, width, height);
  ctx.fillStyle = '#12805c';
  ctx.fillRect(0, 0, width, 24);
  ctx.textBaseline = 'alphabetic';
  ctx.fillStyle = '#0c1633';
  ctx.font = `700 52px ${FONT}`;
  ctx.fillText(receiptTitle(data.view), margin, 125);
  ctx.fillStyle = '#46506e';
  ctx.font = `400 36px ${FONT}`;
  organization.forEach((line, i) => ctx.fillText(line, margin, 178 + i * 48));

  let y = head;
  for (const [label, lines] of rows) {
    ctx.textAlign = 'left';
    ctx.font = `400 36px ${FONT}`;
    ctx.fillStyle = '#56617f';
    ctx.fillText(label, margin, y);
    ctx.textAlign = 'right';
    ctx.font = `600 38px ${FONT}`;
    ctx.fillStyle = '#0c1633';
    for (const line of lines) {
      ctx.fillText(line, width - margin, y);
      y += 50;
    }
    y += 30;
  }
  ctx.textAlign = 'left';
  if (signature) {
    const w = 560;
    ctx.drawImage(signature, margin, y - 60, w, (w * signature.height) / signature.width);
    y += 250;
  } else if (typed) {
    ctx.font = `italic 500 60px ${FONT}`;
    ctx.fillText(typed, margin, y + 50, width - 2 * margin);
    y += 150;
  }
  ctx.font = `400 30px ${FONT}`;
  ctx.fillStyle = '#56617f';
  ctx.fillText('On record with Handover. It can’t be changed afterwards.', margin, y + 20);

  return new Promise((resolve, reject) =>
    canvas.toBlob(
      (blob) => (blob ? resolve(blob) : reject(new Error('This browser can’t make a picture.'))),
      'image/png',
    ),
  );
}

export function receiptFileName({ view, signedAt }: ReceiptData): string {
  const what = (view.itemTag ?? view.itemName).replace(/[^\p{L}\p{N}]+/gu, '-');
  return `handover-${what}-${signedAt.slice(0, 10)}.png`.toLowerCase();
}

/** The share sheet on a phone (it can save to photos or send), a download elsewhere. */
export async function saveReceipt(data: ReceiptData): Promise<'shared' | 'downloaded' | 'closed'> {
  const blob = await receiptImage(data);
  const name = receiptFileName(data);
  const file = new File([blob], name, { type: 'image/png' });
  const touch = window.matchMedia('(pointer: coarse)').matches;
  // `share` and `canShare` are missing in some browsers, whatever the DOM types say.
  const nav = navigator as Partial<Navigator>;
  if (touch && nav.canShare?.({ files: [file] })) {
    try {
      await navigator.share({ files: [file], title: receiptTitle(data.view) });
      return 'shared';
    } catch (error) {
      if (error instanceof DOMException && error.name === 'AbortError') return 'closed';
      // Sharing refused (an embedded browser, for example): download instead.
    }
  }
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
  return 'downloaded';
}
