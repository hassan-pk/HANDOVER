/** Client-side checks and object names for the org-branding and asset-photos buckets. */

export const LOGO_MAX_BYTES = 1024 * 1024;
export const PHOTO_MAX_BYTES = 5 * 1024 * 1024;
export const MAX_ASSET_PHOTOS = 10;

const IMAGE_EXT: Record<string, 'png' | 'jpg' | 'webp'> = {
  'image/png': 'png',
  'image/jpeg': 'jpg',
  'image/webp': 'webp',
};

export const ACCEPTED_IMAGE_TYPES = Object.keys(IMAGE_EXT).join(',');

function formatBytes(bytes: number): string {
  return bytes >= 1024 * 1024
    ? `${(bytes / 1024 / 1024).toFixed(1)} MB`
    : `${Math.ceil(bytes / 1024)} KB`;
}

/** PNG, JPEG or WebP up to 1 MB (SVG is refused: it could carry script). */
export function validateLogoFile(file: Pick<File, 'type' | 'size'>): string | undefined {
  if (!(file.type in IMAGE_EXT)) return 'Choose a PNG, JPEG or WebP image. SVG isn’t supported.';
  if (file.size > LOGO_MAX_BYTES) {
    return `The logo is ${formatBytes(file.size)}. Use an image of at most 1 MB.`;
  }
  return undefined;
}

/** `{org}/logo.png|jpg|webp` (branding.md §Storage). */
export function logoPath(organizationId: string, mimeType: string): string {
  const ext = IMAGE_EXT[mimeType];
  if (!ext) throw new Error(`Unsupported logo type: ${mimeType}`);
  return `${organizationId}/logo.${ext}`;
}

export const BRAND_COLOR_RE = /^#[0-9A-Fa-f]{6}$/;

/** Normalises user input to `#RRGGBB` (upper case), or returns an error. */
export function parseBrandColor(
  input: string,
): { ok: true; value: string | null } | { ok: false; error: string } {
  const trimmed = input.trim();
  if (!trimmed) return { ok: true, value: null };
  const withHash = trimmed.startsWith('#') ? trimmed : `#${trimmed}`;
  if (!BRAND_COLOR_RE.test(withHash)) {
    return { ok: false, error: 'Use a hex colour like #1A73E8.' };
  }
  return { ok: true, value: withHash.toUpperCase() };
}

/** WCAG relative-luminance contrast of a colour against white (for a hint on brand colours). */
export function contrastWithWhite(hex: string): number {
  const channel = (i: number) => {
    const c = Number.parseInt(hex.slice(i, i + 2), 16) / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  };
  const l = 0.2126 * channel(1) + 0.7152 * channel(3) + 0.0722 * channel(5);
  return 1.05 / (l + 0.05);
}

export function validatePhotoFile(
  file: Pick<File, 'type' | 'size'>,
  existingCount: number,
): string | undefined {
  if (existingCount >= MAX_ASSET_PHOTOS) {
    return `An asset can have at most ${MAX_ASSET_PHOTOS} photos. Remove one first.`;
  }
  if (!(file.type in IMAGE_EXT)) return 'Choose a JPEG, PNG or WebP photo.';
  // Larger originals are fine: they are resized below 5 MB before upload.
  if (file.size > 40 * 1024 * 1024) return 'This photo is too large (over 40 MB).';
  return undefined;
}

/** `{org}/{asset}/{uuid}.jpg` (assets.md §Storage). */
export function assetPhotoPath(organizationId: string, assetId: string, id: string): string {
  return `${organizationId}/${assetId}/${id}.jpg`;
}

/** Scales (w, h) to fit in `max` on the long side, never upscaling. */
export function fitWithin(width: number, height: number, max: number) {
  const scale = Math.min(1, max / Math.max(width, height));
  return { width: Math.round(width * scale), height: Math.round(height * scale) };
}

/**
 * Re-encodes a photo as JPEG (max 1600 px, quality 0.8). Drawing to a canvas also drops EXIF
 * metadata such as GPS location, as assets.md asks.
 */
export async function compressPhoto(file: Blob): Promise<Blob> {
  const bitmap = await createImageBitmap(file);
  const { width, height } = fitWithin(bitmap.width, bitmap.height, 1600);
  const canvas = document.createElement('canvas');
  canvas.width = width;
  canvas.height = height;
  const ctx = canvas.getContext('2d');
  if (!ctx) throw new Error('Your browser can’t process images.');
  ctx.fillStyle = '#fff';
  ctx.fillRect(0, 0, width, height);
  ctx.drawImage(bitmap, 0, 0, width, height);
  bitmap.close();
  const blob = await new Promise<Blob | null>((resolve) => {
    canvas.toBlob(resolve, 'image/jpeg', 0.8);
  });
  if (!blob) throw new Error('The photo could not be processed.');
  if (blob.size > PHOTO_MAX_BYTES) throw new Error('The photo is still larger than 5 MB.');
  return blob;
}
