import { assert, assertEquals, assertNotEquals } from "@std/assert";
import { decodePDFRawStream, PDFDocument, PDFRawStream } from "pdf-lib";
import type { ReceiptData } from "./model.ts";
import {
  CREATOR,
  normalise,
  PRODUCER,
  readableOnWhite,
  rejectionMessage,
  render,
} from "./render.ts";
import { sampleImages, sampleReceipt, solidPng } from "./sample.ts";

const decoder = new TextDecoder("latin1");

/** The text of each page in the order it is written, read back through the fonts' own tables. */
async function pageTexts(bytes: Uint8Array): Promise<string[]> {
  const doc = await PDFDocument.load(bytes, { updateMetadata: false });
  const streams = doc.context.enumerateIndirectObjects().map(([, o]) => o)
    .filter((o): o is PDFRawStream => o instanceof PDFRawStream)
    .filter((o) => !o.dict.toString().includes("/Image"))
    .map((o) => decoder.decode(decodePDFRawStream(o).decode()));
  // Regular is written before bold.
  const maps = streams.filter((s) => s.includes("beginbfchar")).map((s) =>
    new Map(
      [...s.matchAll(/^<(\w{4})> <(\w{4})>$/gm)].map((
        m,
      ) => [m[1], String.fromCharCode(parseInt(m[2], 16))]),
    )
  );
  return streams.filter((s) => s.includes("BT\n")).map((s) =>
    [...s.matchAll(/\/F([12]) [\d.]+ Tf\n[^\n]+\n<(\w*)> Tj/g)].map((m) =>
      (m[2].match(/.{4}/g) ?? []).map((c) => maps[Number(m[1]) - 1].get(c)).join("")
    ).join("\n")
  );
}

/** A handover with nothing unusual: the case that must stay on one page. */
function ordinarySample(): ReceiptData {
  const base = sampleReceipt();
  return sampleReceipt({
    acknowledgements: base.acknowledgements.map((a) => ({ ...a, decision: "confirmed" as const })),
    accessories: base.accessories.map((a) => ({ ...a, presentAtReceipt: true })),
    discrepancies: [],
    photos: [],
  });
}

function rejectedSample(): ReceiptData {
  const base = sampleReceipt();
  return sampleReceipt({
    handover: { ...base.handover, status: "rejected", receiptNumber: null },
    acknowledgements: [
      base.acknowledgements[0],
      { ...base.acknowledgements[1], decision: "rejected", condition: "damaged" },
    ],
    accessories: base.accessories.map((a) => ({ ...a, presentAtReceipt: null })),
    discrepancies: [],
  });
}

Deno.test("render produces a valid PDF that parses back", async () => {
  const bytes = await render(sampleReceipt(), sampleImages());
  assertEquals(decoder.decode(bytes.subarray(0, 5)), "%PDF-");
  const doc = await PDFDocument.load(bytes, { updateMetadata: false });
  assert(doc.getPageCount() >= 1);
  const { width, height } = doc.getPage(0).getSize();
  assertEquals([Math.round(width), Math.round(height)], [595, 842]); // A4
  assertEquals(doc.getTitle(), "Handover Receipt HO-2026-000123");
  assertEquals(doc.getAuthor(), "Northwind Logistics");
  assertEquals(doc.getProducer(), PRODUCER);
  assertEquals(doc.getCreator(), CREATOR);
  assertEquals(doc.getCreationDate()?.toISOString(), "2026-12-10T11:03:09.000Z");
  assertEquals(doc.getModificationDate()?.toISOString(), "2026-12-10T11:03:09.000Z");
});

Deno.test("render is deterministic for the same input", async () => {
  const a = await render(sampleReceipt(), sampleImages());
  const b = await render(sampleReceipt(), sampleImages());
  assertEquals(a, b);
  const c = await render(
    sampleReceipt({ asset: { ...sampleReceipt().asset, serialNumber: "OTHER" } }),
    sampleImages(),
  );
  assertNotEquals(a, c);
});

Deno.test("render embeds images when given and still works without them", async () => {
  const withImages = await render(sampleReceipt(), sampleImages());
  const without = await render(sampleReceipt(), {});
  assert(withImages.length > without.length + 1000);
  assert(decoder.decode(withImages).includes("/Subtype /Image"));
  assert(!decoder.decode(without).includes("/Subtype /Image"));
});

Deno.test("render paginates long content", async () => {
  const base = sampleReceipt();
  const longNote = Array.from({ length: 900 }, (_, i) => `word${i}`).join(" ");
  const data = sampleReceipt({
    handover: { ...base.handover, notes: longNote },
    acknowledgements: base.acknowledgements.map((a) => ({ ...a, notes: longNote })),
    accessories: Array.from({ length: 120 }, (_, i) => ({
      name: `Accessory ${i} ${i % 7 === 0 ? "with a rather long descriptive name ".repeat(4) : ""}`,
      quantity: (i % 3) + 1,
      presentAtSend: true,
      presentAtReceipt: i % 5 !== 0,
    })),
    discrepancies: [{
      type: "damage",
      description: "Very long description. ".repeat(600),
      reportedBy: "Bilal Ahmed",
      accessoryName: null,
    }],
  });
  const bytes = await render(data, sampleImages());
  const doc = await PDFDocument.load(bytes);
  assert(doc.getPageCount() >= 6, `expected many pages, got ${doc.getPageCount()}`);
  const short = await PDFDocument.load(await render(sampleReceipt(), sampleImages()));
  assert(short.getPageCount() < doc.getPageCount());
});

Deno.test("render handles missing optional data", async () => {
  const base = sampleReceipt();
  const data = sampleReceipt({
    handover: { ...base.handover, notes: null, initiatedBy: null, receiptNumber: null },
    organization: {
      ...base.organization,
      logoPath: null,
      brandColor: null,
      timezone: "Invalid/Zone",
    },
    asset: { ...base.asset, brand: null, model: null, serialNumber: null },
    sender: { ...base.sender, email: null, jobTitle: null, department: null, role: null },
    receiver: {
      name: "Visitor",
      email: null,
      role: null,
      jobTitle: null,
      department: null,
      company: null,
      external: true,
    },
    location: null,
    acknowledgements: [],
    accessories: [],
    discrepancies: [],
    photos: [],
  });
  const bytes = await render(data);
  const doc = await PDFDocument.load(bytes);
  assertEquals(doc.getPageCount(), 1);
});

Deno.test("render skips corrupt or unsupported images", async () => {
  const bytes = await render(sampleReceipt(), {
    logo: new Uint8Array([0x89, 0x50, 0x4e, 0x47, 1, 2, 3, 4, 5, 6]),
    photos: new Map([["p/sender-1.jpg", new TextEncoder().encode("GIF89a not an image")]]),
    signatures: { sender: new Uint8Array([0xff, 0xd8, 0xff, 0, 0, 0, 0, 0, 0]) },
  });
  await PDFDocument.load(bytes);
});

Deno.test("render limits photos to six", async () => {
  const photos = Array.from({ length: 9 }, (_, i) => ({
    party: (i % 2 ? "receiver" : "sender") as "sender" | "receiver",
    storagePath: `p/${i}.png`,
    caption: null,
  }));
  // Distinct images so pdf-lib cannot share one image object between photos.
  const map = new Map(
    photos.map((p, i) => [p.storagePath, solidPng(8, 8, () => [i * 20, 40, 80, 255])]),
  );
  const bytes = await render(sampleReceipt({ photos }), { photos: map });
  const imageCount = decoder.decode(bytes).split("/Subtype /Image").length - 1;
  assertEquals(imageCount, 6);
});

Deno.test("rejected variant renders without a receipt number", async () => {
  const bytes = await render(rejectedSample(), sampleImages());
  const doc = await PDFDocument.load(bytes, { updateMetadata: false });
  assertEquals(doc.getTitle(), "Handover Rejected — LAP-0042");
  assert(doc.getPageCount() >= 1);
});

Deno.test("Latin, Polish, Turkish and Cyrillic names are printed as written", async () => {
  const base = sampleReceipt();
  const names = ["Łódź Żółć", "Ğüneş İşçi", "Jürgen Groß", "Ирина Щербакова", "Ґанна Їжак"];
  for (const name of names) {
    const [text] = await pageTexts(
      await render(sampleReceipt({ receiver: { ...base.receiver, name } })),
    );
    assert(text.includes(`\n${name}\n`), `${name} missing in:\n${text}`);
    assert(!text.includes("An empty box"));
  }
});

Deno.test("text in other scripts is boxed and explained, and kept behind the boxes", async () => {
  const base = sampleReceipt();
  const data = sampleReceipt({
    organization: { ...base.organization, name: "北京物流 Łódź Ősz" },
    asset: { ...base.asset, name: "Ноутбук 💻 ‘quoted’ – dash", serialNumber: "\u0007SN\u200B1" },
    sender: { ...base.sender, name: "محمد علی" },
    receiver: { ...base.receiver, name: "\uD800 broken" },
    handover: { ...base.handover, notes: "Tab\there\r\nnew line — ok … ✓ e\u0301" },
  });
  const bytes = await render(data, sampleImages());
  const doc = await PDFDocument.load(bytes, { updateMetadata: false });
  assertEquals(doc.getAuthor(), "北京物流 Łódź Ősz");
  const text = (await pageTexts(bytes)).join("\n");
  assert(text.includes("\uFFFD\uFFFD\uFFFD\uFFFD Łódź Ősz"));
  assert(text.includes("Serial number: SN1"));
  assert(text.includes("new line — ok … ✓ é"));
  assert(text.includes("An empty box stands for a character"));
});

Deno.test("normalise joins accents and removes control characters but not line breaks", () => {
  assertEquals(normalise("e\u0301\u0007\r\nb\tc"), "é\nb c");
});

Deno.test("an ordinary handover with both signatures fits on one page, in reading order", async () => {
  const pages = await pageTexts(await render(ordinarySample(), sampleImages()));
  assertEquals(pages.length, 1);
  const order = [
    "Handover receipt",
    "Receipt number HO-2026-000123",
    "On record",
    "Given by",
    "Ayesha Khan",
    "Laptop - Dell Latitude 5440",
    "Received by",
    "Bilal Ahmed",
    "Completed",
    "Asia/Karachi (UTC+05:00)",
    "Condition",
    "Accessories",
    "Confirmations",
    "Decision: Confirmed",
    "Verify: the SHA-256 of this file",
  ];
  let at = 0;
  for (const part of order) {
    const found = pages[0].indexOf(part, at);
    assert(found >= 0, `"${part}" missing or out of order`);
    at = found;
  }
});

Deno.test("no heading is left alone at the end of a page, whatever comes before it", async () => {
  const headings = new Set([
    "Condition",
    "Handover notes",
    "Problems (1)",
    "Accessories",
    "Photos",
    "Confirmations",
  ]);
  const base = sampleReceipt();
  for (let n = 1; n <= 30; n++) {
    const accessories = Array.from({ length: n }, (_, i) => ({
      ...base.accessories[0],
      name: `Part ${i}`,
    }));
    const pages = await pageTexts(await render(sampleReceipt({ accessories }), sampleImages()));
    for (const page of pages) {
      const body = page.split("\nGenerated by Handover")[0].split("\n");
      assert(!headings.has(body[body.length - 1]), `${n}: ends with ${body[body.length - 1]}`);
    }
  }
});

Deno.test("rows with nothing recorded are left out", async () => {
  const base = ordinarySample();
  const [text] = await pageTexts(
    await render({
      ...base,
      location: null,
      asset: { ...base.asset, brand: null, model: null, serialNumber: null },
      sender: { ...base.sender, department: null },
    }),
  );
  for (const gone of ["Not recorded", "No department", "Serial number", "Location"]) {
    assert(!text.includes(gone), gone);
  }
});

Deno.test("photos that are not printed are mentioned", async () => {
  const text = (await pageTexts(await render(sampleReceipt(), {}))).join("\n");
  assert(text.includes("None of the 3 photos could be printed here."));
});

Deno.test("brand colours are darkened until they are readable on white", () => {
  assertEquals(readableOnWhite("#0F766E"), "#0F766E");
  for (const pale of ["#FFFFFF", "#FFE94A", "#7FDBFF"]) {
    assertNotEquals(readableOnWhite(pale), pale);
  }
});

Deno.test("a rejection without a receiver acknowledgement is explained as automatic", async () => {
  const rejected = rejectedSample();
  assert(rejectionMessage(rejected).startsWith("The receiver rejected"));
  const system = { ...rejected, acknowledgements: [rejected.acknowledgements[0]] };
  assert(rejectionMessage(system).includes("receiver's account was deleted"));
  const bytes = await render(system, sampleImages());
  assert((await PDFDocument.load(bytes)).getPageCount() >= 1);
});

Deno.test("the brand colour tints the thread; invalid colours fall back to the default", async () => {
  const base = sampleReceipt();
  const withColor = (brandColor: string | null) =>
    render(sampleReceipt({ organization: { ...base.organization, brandColor } }));
  const [teal, none, invalid] = await Promise.all([
    withColor("#0F766E"),
    withColor(null),
    withColor("teal"),
  ]);
  assertNotEquals(teal, none);
  assertEquals(invalid, none);
});
