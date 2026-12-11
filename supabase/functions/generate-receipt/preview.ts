// Renders sample receipts for a visual check: `deno task preview`.
//   /tmp/receipt-preview.pdf           completed transfer with discrepancies, photos and signatures
//   /tmp/receipt-preview-rejected.pdf  rejected handover without receipt number or images

import { render } from "./render.ts";
import { sampleImages, sampleReceipt } from "./sample.ts";

const completed = await render(sampleReceipt(), sampleImages());
await Deno.writeFile("/tmp/receipt-preview.pdf", completed);

const base = sampleReceipt();
const rejected = await render(
  sampleReceipt({
    handover: { ...base.handover, status: "rejected", receiptNumber: null, type: "issue" },
    acknowledgements: [
      base.acknowledgements[0],
      {
        ...base.acknowledgements[1],
        decision: "rejected",
        condition: "damaged",
        notes: "Screen is cracked in the bottom-left corner. Not accepting this unit.",
      },
    ],
    accessories: base.accessories.map((a) => ({ ...a, presentAtReceipt: null })),
    discrepancies: [],
    photos: [],
  }),
  {},
);
await Deno.writeFile("/tmp/receipt-preview-rejected.pdf", rejected);

console.log(`wrote /tmp/receipt-preview.pdf (${completed.length} bytes)`);
console.log(`wrote /tmp/receipt-preview-rejected.pdf (${rejected.length} bytes)`);
