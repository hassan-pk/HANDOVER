import type { ReactNode } from 'react';
import { itemKind, type ItemKind } from './itemKind';

/** Flat drawings in the palette of the Desk, each in its own viewBox. */
const ART: Record<ItemKind, { box: string; art: ReactNode }> = {
  laptop: {
    box: '0 0 220 140',
    art: (
      <>
        <rect x="38" y="6" width="144" height="98" rx="10" fill="#0C1633" />
        <rect x="47" y="15" width="126" height="80" rx="4" fill="#1F4BFF" />
        <path d="M47 95L117 15h56v80z" fill="#4D70FF" />
        <path d="M18 108h184l-8 16a8 8 0 0 1-7 4H33a8 8 0 0 1-7-4z" fill="#8FA2D6" />
      </>
    ),
  },
  phone: {
    box: '0 0 70 120',
    art: (
      <>
        <rect x="2" y="2" width="66" height="116" rx="13" fill="#0C1633" />
        <rect x="7" y="7" width="56" height="106" rx="9" fill="#12805C" />
        <path d="M7 84L63 30v74a9 9 0 0 1-9 9H16a9 9 0 0 1-9-9z" fill="#0F704F" />
        <circle cx="35" cy="15" r="3" fill="#0C1633" />
      </>
    ),
  },
  tablet: {
    box: '50 6 220 132',
    art: (
      <>
        <rect x="56" y="12" width="208" height="120" rx="14" fill="#0C1633" />
        <path d="M68 22h184v100H68z" fill="#1F4BFF" />
        <path d="M68 122L188 22h64v100z" fill="#4D70FF" />
      </>
    ),
  },
  camera: {
    box: '0 0 120 90',
    art: (
      <>
        <path d="M40 16l7-10h26l7 10z" fill="#1B2748" />
        <rect x="6" y="16" width="108" height="68" rx="14" fill="#0C1633" />
        <path d="M6 34h108v10H6z" fill="#FF6B3D" />
        <circle cx="60" cy="52" r="25" fill="#CFDDFF" />
        <circle cx="60" cy="52" r="17" fill="#1F4BFF" />
        <circle cx="67" cy="45" r="5" fill="#FFFFFF" />
      </>
    ),
  },
  drill: {
    box: '26 30 184 108',
    art: (
      <>
        <path
          d="M30 34h104a14 14 0 0 1 14 14v22a14 14 0 0 1-14 14H44a14 14 0 0 1-14-14z"
          fill="#FF6B3D"
        />
        <path d="M30 62h118v8a14 14 0 0 1-14 14H44a14 14 0 0 1-14-14z" fill="#D94C20" />
        <path d="M148 48h18v22h-18zM54 84h34l-8 40H52z" fill="#0C1633" />
        <path d="M166 56h40l6 3-6 3h-40z" fill="#56617F" />
        <path d="M44 122h46a6 6 0 0 1 6 6v8H38v-8a6 6 0 0 1 6-6z" fill="#FF6B3D" />
      </>
    ),
  },
  laser: {
    box: '0 0 62 44',
    art: (
      <>
        <rect x="2" y="14" width="42" height="26" rx="6" fill="#1F4BFF" />
        <rect x="2" y="30" width="42" height="10" rx="5" fill="#1838BF" />
        <circle cx="34" cy="25" r="6" fill="#CFDDFF" />
        <path d="M40 25h20" stroke="#FF6B3D" strokeWidth="3" strokeLinecap="round" />
        <rect x="12" y="5" width="20" height="9" rx="3" fill="#0C1633" />
      </>
    ),
  },
  saw: {
    box: '24 30 276 98',
    art: (
      <>
        <path
          d="M40 56h96a12 12 0 0 1 12 12v44a10 10 0 0 1-10 10H46a16 16 0 0 1-16-16V66a10 10 0 0 1 10-10z"
          fill="#FF6B3D"
        />
        <path d="M148 78h134a14 14 0 0 1 0 28H148z" fill="#8FA2D6" />
        <path d="M60 56c0-26 64-26 64 0h-12c0-12-40-12-40 0zM44 88h60v10H44z" fill="#0C1633" />
      </>
    ),
  },
  ladder: {
    box: '0 0 80 120',
    art: (
      <>
        <path d="M20 20h40M17 44h46M14 68h52M11 92h58" stroke="#E0A100" strokeWidth="9" />
        <path d="M24 6L8 114M56 6l16 108" stroke="#0C1633" strokeWidth="8" strokeLinecap="round" />
      </>
    ),
  },
  key: {
    box: '0 0 120 60',
    art: (
      <>
        <path
          fillRule="evenodd"
          d="M30 4a26 26 0 1 1 0 52 26 26 0 0 1 0-52zm-6 18a8 8 0 1 0 0 16 8 8 0 0 0 0-16z"
          fill="#E0A100"
        />
        <path d="M54 24h60v12h-9v13H94V36h-9v9H74v-9H54z" fill="#C48C00" />
      </>
    ),
  },
  card: {
    box: '0 0 90 120',
    art: (
      <>
        <path d="M37 0h16v14H37z" fill="#56617F" />
        <rect x="8" y="10" width="74" height="106" rx="10" fill="#FFFFFF" />
        <rect
          x="9"
          y="11"
          width="72"
          height="104"
          rx="9"
          fill="none"
          stroke="#B9C1D6"
          strokeWidth="2"
        />
        <path d="M8 20a10 10 0 0 1 10-10h54a10 10 0 0 1 10 10v20H8z" fill="#1F4BFF" />
        <circle cx="45" cy="63" r="13" fill="#FFD9CB" />
        <path d="M24 98c0-13 9-20 21-20s21 7 21 20z" fill="#0C1633" />
      </>
    ),
  },
  vehicle: {
    box: '12 22 300 122',
    art: (
      <>
        <path
          d="M18 116V44a16 16 0 0 1 16-16h168c14 0 24 6 32 18l20 30 36 10a14 14 0 0 1 12 14v16z"
          fill="#1F4BFF"
        />
        <path d="M178 42h22c9 0 16 4 21 12l14 22h-57zM38 42h126v34H38z" fill="#CFDDFF" />
        <circle cx="76" cy="116" r="22" fill="#0C1633" />
        <circle cx="244" cy="116" r="22" fill="#0C1633" />
        <circle cx="76" cy="116" r="9" fill="#C9D2EC" />
        <circle cx="244" cy="116" r="9" fill="#C9D2EC" />
      </>
    ),
  },
  monitor: {
    box: '50 4 220 144',
    art: (
      <>
        <rect x="54" y="8" width="212" height="112" rx="10" fill="#0C1633" />
        <path d="M64 18h192v92H64z" fill="#1F4BFF" />
        <path d="M64 110L180 18h76v92z" fill="#4D70FF" />
        <path d="M146 120h28v14h34v10h-96v-10h34z" fill="#8FA2D6" />
      </>
    ),
  },
  audio: {
    box: '0 0 110 100',
    art: (
      <>
        <path d="M16 62V50a39 39 0 0 1 78 0v12" fill="none" stroke="#0C1633" strokeWidth="10" />
        <rect x="6" y="54" width="26" height="40" rx="11" fill="#1F4BFF" />
        <rect x="78" y="54" width="26" height="40" rx="11" fill="#1F4BFF" />
      </>
    ),
  },
  box: {
    box: '0 0 110 104',
    art: (
      <>
        <path d="M55 4l48 24v48L55 100 7 76V28z" fill="#CFDDFF" />
        <path d="M55 52l48-24v48L55 100z" fill="#1F4BFF" />
        <path d="M55 52L7 28v48l48 24z" fill="#4D70FF" />
        <path d="M31 16l48 24v16l-10-5V45L21 21z" fill="#FF6B3D" />
      </>
    ),
  },
};

/** A small picture of what kind of thing an item is, found from its name and category. */
export function ItemArt({
  category,
  name,
  className = 'h-11 w-[62px]',
}: {
  category: string;
  name?: string;
  className?: string;
}) {
  const { box, art } = ART[itemKind(category, name)];
  return (
    <svg viewBox={box} aria-hidden="true" className={`shrink-0 ${className}`}>
      {art}
    </svg>
  );
}
