import { useEffect, useState } from 'react';
import { qrSvgDataUrl } from '../lib/qr';

/** Renders a QR code for `payload` as an SVG image. */
export function QrImage({
  payload,
  alt,
  className = 'size-40',
}: {
  payload: string;
  alt: string;
  className?: string;
}) {
  const [src, setSrc] = useState<string | null>(null);
  useEffect(() => {
    let active = true;
    void qrSvgDataUrl(payload).then((url) => {
      if (active) setSrc(url);
    });
    return () => {
      active = false;
    };
  }, [payload]);
  if (!src)
    return (
      <div
        className={`${className} animate-pulse rounded bg-surface-variant`}
        role="img"
        aria-label={alt}
      />
    );
  return <img src={src} alt={alt} className={className} style={{ imageRendering: 'pixelated' }} />;
}
