/** A drawn signature. Coordinates are fractions of the pad's width, so it survives a resize. */
export type Stroke = [x: number, y: number][];

/** Height of the pad as a fraction of its width. */
export const PAD_RATIO = 0.48;
/** Limit of GuestSignature.signature. */
const MAX_BYTES = 60_000;

/** A tap or a tiny mark is not a signature. */
export function isSigned(strokes: readonly Stroke[]): boolean {
  let length = 0;
  for (const stroke of strokes) {
    for (let i = 1; i < stroke.length; i++) {
      const [ax, ay] = stroke[i - 1] as [number, number];
      const [bx, by] = stroke[i] as [number, number];
      length += Math.hypot(bx - ax, by - ay);
    }
  }
  return length > 0.15;
}

/** SVG path data; curves through the midpoints so the line looks drawn, not plotted. */
export function strokePath(stroke: Stroke, width: number): string {
  const points = stroke.map(([x, y]) => [round(x * width), round(y * width)] as const);
  const first = points[0];
  if (!first) return '';
  let d = `M${first[0]} ${first[1]}`;
  if (points.length === 1) return `${d}l.01 0`;
  for (let i = 1; i < points.length - 1; i++) {
    const [x, y] = points[i] as readonly [number, number];
    const [nx, ny] = points[i + 1] as readonly [number, number];
    d += `Q${x} ${y} ${round((x + nx) / 2)} ${round((y + ny) / 2)}`;
  }
  const last = points[points.length - 1] as readonly [number, number];
  return `${d}L${last[0]} ${last[1]}`;
}

function round(n: number): number {
  return Math.round(n * 10) / 10;
}

/** The drawn signature as a PNG data URL within the size limit, or null when that is impossible. */
export function signaturePng(strokes: readonly Stroke[]): string | null {
  return picture((ctx, width) => {
    ctx.lineWidth = width * 0.009;
    ctx.lineCap = 'round';
    ctx.lineJoin = 'round';
    for (const stroke of strokes) ctx.stroke(new Path2D(strokePath(stroke, width)));
  });
}

/** A typed name as a picture, as the app does it: it counts where a signature is required. */
export function typedPng(name: string): string | null {
  return picture((ctx, width) => {
    const font = (size: number) => `italic 500 ${size}px Onest, 'Segoe UI', Roboto, sans-serif`;
    ctx.font = font(width * 0.1);
    ctx.font = font(width * 0.1 * Math.min(1, (width * 0.86) / ctx.measureText(name).width));
    ctx.fillText(name, width * 0.07, width * 0.26);
    // So that nobody mistakes it for a drawing.
    ctx.font = `400 ${width * 0.045}px Onest, 'Segoe UI', Roboto, sans-serif`;
    ctx.fillStyle = '#56617f';
    ctx.fillText('Typed name', width * 0.07, width * 0.37);
  });
}

function picture(draw: (ctx: CanvasRenderingContext2D, width: number) => void): string | null {
  for (const width of [600, 420, 300]) {
    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = Math.round(width * PAD_RATIO);
    const ctx = canvas.getContext('2d');
    if (!ctx) return null;
    ctx.strokeStyle = '#0c1633';
    ctx.fillStyle = '#0c1633';
    draw(ctx, width);
    const url = canvas.toDataURL('image/png');
    if (url.length <= MAX_BYTES) return url;
  }
  return null;
}
