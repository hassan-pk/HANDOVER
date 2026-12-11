// Sample receipt data and synthetic images for tests and the preview script. Not used at runtime.

import type { ReceiptData, ReceiptImages } from "./model.ts";

export function sampleReceipt(overrides: Partial<ReceiptData> = {}): ReceiptData {
  return {
    handover: {
      id: "5b0c7a52-3f7e-4c47-9a0e-2a6f1f0d9c11",
      receiptNumber: "HO-2026-000123",
      type: "transfer",
      status: "completed",
      notes: "Handed over at the IT desk. Charger cable slightly frayed near the plug.",
      initiatedAt: "2026-12-10T09:12:44.512+00:00",
      initiatedBy: "Ayesha Khan",
      finalizedAt: "2026-12-10T11:03:09.021+00:00",
    },
    organization: {
      id: "0f2a9a3e-8f0b-4f9b-9d55-6f6f2a1f7a10",
      name: "Northwind Logistics",
      timezone: "Asia/Karachi",
      logoPath: "0f2a9a3e-8f0b-4f9b-9d55-6f6f2a1f7a10/logo.png",
      brandColor: "#0F766E",
    },
    asset: {
      name: "Laptop - Dell Latitude 5440",
      assetTag: "LAP-0042",
      category: "Laptops",
      brand: "Dell",
      model: "Latitude 5440",
      serialNumber: "7XK2LM3",
    },
    sender: {
      name: "Ayesha Khan",
      email: "ayesha.khan@northwind.example",
      role: "manager",
      jobTitle: "IT Asset Manager",
      department: "Information Technology",
      company: null,
      external: false,
    },
    receiver: {
      name: "Bilal Ahmed",
      email: "bilal.ahmed@northwind.example",
      role: "member",
      jobTitle: "Field Engineer",
      department: "Operations",
      company: null,
      external: false,
    },
    location: { name: "Head Office - IT Desk", address: "12 Shahrah-e-Faisal, Karachi" },
    acknowledgements: [
      {
        party: "sender",
        decision: "confirmed",
        condition: "good",
        notes: "Minor scratches on the lid. Battery health 91%.",
        acknowledgedAt: "2026-12-10T09:12:44.512+00:00",
        signaturePath: "0f2a/client/sender.png",
        confirmedByName: "Ayesha Khan",
        confirmedByEmail: "ayesha.khan@northwind.example",
      },
      {
        party: "receiver",
        decision: "accepted_with_discrepancies",
        condition: "fair",
        notes: "Laptop sleeve was not in the bag. Otherwise as described.",
        acknowledgedAt: "2026-12-10T11:03:09.021+00:00",
        signaturePath: "0f2a/client/receiver.png",
        confirmedByName: "Bilal Ahmed",
        confirmedByEmail: "bilal.ahmed@northwind.example",
      },
    ],
    accessories: [
      { name: "65W USB-C charger", quantity: 1, presentAtSend: true, presentAtReceipt: true },
      { name: "Laptop sleeve", quantity: 1, presentAtSend: true, presentAtReceipt: false },
      { name: "Wireless mouse", quantity: 1, presentAtSend: true, presentAtReceipt: true },
    ],
    discrepancies: [
      {
        type: "missing_accessory",
        description: "Laptop sleeve listed by the sender was not in the bag.",
        reportedBy: "Bilal Ahmed",
        accessoryName: "Laptop sleeve",
      },
    ],
    photos: [
      { party: "sender", storagePath: "p/sender-1.jpg", caption: "Lid" },
      { party: "sender", storagePath: "p/sender-2.jpg", caption: null },
      { party: "receiver", storagePath: "p/receiver-1.jpg", caption: "Contents of bag" },
    ],
    ...overrides,
  };
}

export function sampleImages(): ReceiptImages {
  return {
    logo: solidPng(96, 96, (x, y) => {
      const inH = (x > 24 && x < 36) || (x > 60 && x < 72) ||
        (y > 42 && y < 54 && x > 24 && x < 72);
      return inH && y > 20 && y < 76 ? [255, 255, 255, 255] : [0x39, 0x77, 0xd5, 255];
    }),
    photos: new Map([
      ["p/sender-1.jpg", gradientPng(160, 120, [0x17, 0x2b, 0x4d], [0x39, 0x77, 0xd5])],
      ["p/sender-2.jpg", gradientPng(120, 160, [0x5e, 0x6c, 0x84], [0xdf, 0xe1, 0xe6])],
      ["p/receiver-1.jpg", gradientPng(160, 120, [0x1f, 0x8a, 0x5b], [0xf4, 0xf5, 0xf7])],
    ]),
    signatures: {
      sender: signaturePng(1),
      receiver: signaturePng(2),
    },
  };
}

// ── Minimal deterministic PNG encoder (stored deflate blocks) ────────────────

type Pixel = [number, number, number, number];

export function solidPng(w: number, h: number, px: (x: number, y: number) => Pixel): Uint8Array {
  const raw = new Uint8Array(h * (1 + w * 4));
  let o = 0;
  for (let y = 0; y < h; y++) {
    raw[o++] = 0; // filter: none
    for (let x = 0; x < w; x++) {
      const p = px(x, y);
      raw.set(p, o);
      o += 4;
    }
  }
  const ihdr = new Uint8Array(13);
  const v = new DataView(ihdr.buffer);
  v.setUint32(0, w);
  v.setUint32(4, h);
  ihdr.set([8, 6, 0, 0, 0], 8); // 8-bit RGBA
  return concat([
    new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk("IHDR", ihdr),
    chunk("IDAT", zlibStored(raw)),
    chunk("IEND", new Uint8Array()),
  ]);
}

function gradientPng(
  w: number,
  h: number,
  a: [number, number, number],
  b: [number, number, number],
): Uint8Array {
  return solidPng(w, h, (x, y) => {
    const t = (x / w + y / h) / 2;
    return [
      Math.round(a[0] + (b[0] - a[0]) * t),
      Math.round(a[1] + (b[1] - a[1]) * t),
      Math.round(a[2] + (b[2] - a[2]) * t),
      255,
    ];
  });
}

function signaturePng(seed: number): Uint8Array {
  const w = 300;
  const h = 100;
  return solidPng(w, h, (x, y) => {
    const curve = 50 + 28 * Math.sin((x / w) * Math.PI * (3 + seed)) * Math.cos(x / (17 + seed));
    return Math.abs(y - curve) < 2.2 && x > 15 && x < w - 15
      ? [0x17, 0x2b, 0x4d, 255]
      : [0, 0, 0, 0];
  });
}

function zlibStored(data: Uint8Array): Uint8Array {
  const parts: Uint8Array[] = [new Uint8Array([0x78, 0x01])];
  for (let i = 0; i < data.length || i === 0; i += 65535) {
    const block = data.subarray(i, Math.min(i + 65535, data.length));
    const last = i + 65535 >= data.length ? 1 : 0;
    const head = new Uint8Array(5);
    head[0] = last;
    head[1] = block.length & 0xff;
    head[2] = block.length >> 8;
    head[3] = ~block.length & 0xff;
    head[4] = (~block.length >> 8) & 0xff;
    parts.push(head, block);
  }
  let a = 1;
  let b = 0;
  for (const byte of data) {
    a = (a + byte) % 65521;
    b = (b + a) % 65521;
  }
  const adler = new Uint8Array(4);
  new DataView(adler.buffer).setUint32(0, ((b << 16) | a) >>> 0);
  parts.push(adler);
  return concat(parts);
}

const CRC_TABLE = (() => {
  const t = new Uint32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    t[n] = c >>> 0;
  }
  return t;
})();

function chunk(type: string, data: Uint8Array): Uint8Array {
  const out = new Uint8Array(12 + data.length);
  const v = new DataView(out.buffer);
  v.setUint32(0, data.length);
  out.set(new TextEncoder().encode(type), 4);
  out.set(data, 8);
  let crc = 0xffffffff;
  for (const byte of out.subarray(4, 8 + data.length)) {
    crc = CRC_TABLE[(crc ^ byte) & 0xff] ^ (crc >>> 8);
  }
  v.setUint32(8 + data.length, (crc ^ 0xffffffff) >>> 0);
  return out;
}

function concat(parts: Uint8Array[]): Uint8Array {
  const out = new Uint8Array(parts.reduce((s, p) => s + p.length, 0));
  let o = 0;
  for (const p of parts) {
    out.set(p, o);
    o += p.length;
  }
  return out;
}
