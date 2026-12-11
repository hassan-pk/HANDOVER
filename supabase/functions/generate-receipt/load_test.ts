import { assert, assertEquals, assertRejects, assertThrows } from "@std/assert";
import { migrationSchema } from "../_shared/schema_testing.ts";
import { FakeDb } from "../_shared/testing.ts";
import {
  COLUMNS,
  loadBranding,
  loadHandoverState,
  loadReceiptData,
  NotFoundError,
} from "./load.ts";
import { fixtureRpcs, fixtureTables, FOLDER, HANDOVER, ORG } from "./testdata.ts";

const db = (status = "completed", tier: "free" | "pro" = "pro") =>
  new FakeDb(fixtureTables(status), fixtureRpcs(tier));

Deno.test("every column the loader reads exists in the migrations", () => {
  const schema = migrationSchema();
  for (const [table, columns] of Object.entries(COLUMNS)) {
    const known = schema.get(table);
    assert(known, `table ${table}`);
    for (const c of columns) assert(known.has(c), `${table}.${c}`);
  }
});

Deno.test("the fake database rejects unknown tables and columns", () => {
  assertThrows(() => new FakeDb({ handovers: [{ id: "x", completed: true }] }), Error, "column");
  assertThrows(() => new FakeDb({ handover: [] }), Error, "relation");
  const fake = new FakeDb(fixtureTables());
  assertThrows(() => fake.one("handovers", "id,rejected_at", { eq: { id: HANDOVER } }), Error);
  assertThrows(() => fake.one("handovers", "id", { eq: { handover_id: HANDOVER } }), Error);
});

Deno.test("loadReceiptData maps a completed handover", async () => {
  const data = await loadReceiptData(db(), HANDOVER);
  assertEquals(data.handover, {
    id: HANDOVER,
    receiptNumber: "HO-2026-000007",
    type: "issue",
    status: "completed",
    notes: "Desk handover",
    initiatedAt: "2026-12-10T09:00:00+00:00",
    initiatedBy: "Sam Sender",
    finalizedAt: "2026-12-10T10:30:00+00:00",
  });
  assertEquals(data.organization, {
    id: ORG,
    name: "Acme",
    timezone: "Europe/Berlin",
    logoPath: `${ORG}/logo.png`,
    brandColor: "#0F766E",
  });
  assertEquals(data.asset.assetTag, "PH-1");
  assertEquals(data.sender, {
    name: "Sam Sender",
    email: "sam@acme.example",
    role: "manager",
    jobTitle: "IT lead",
    department: "IT",
    company: null,
    external: false,
  });
  assertEquals(data.receiver.name, "Rae Receiver");
  assertEquals(data.receiver.department, null);
  assertEquals(data.location, { name: "HQ", address: null });
  assertEquals(data.acknowledgements.map((a) => [a.party, a.confirmedByName, a.decision]), [
    ["sender", "Sam Sender", "confirmed"],
    ["receiver", "Rae Receiver", "accepted_with_discrepancies"],
  ]);
  // Ordered by position.
  assertEquals(data.accessories.map((a) => [a.name, a.presentAtReceipt]), [
    ["Charger", true],
    ["Case", false],
  ]);
  assertEquals(data.discrepancies, [{
    type: "missing_accessory",
    description: "No case",
    reportedBy: "Rae Receiver",
    accessoryName: "Case",
  }]);
  // Sender photos first; rows outside the handover's folder or of another tenant are never included.
  assertEquals(data.photos.map((p) => p.storagePath), [`${FOLDER}/s1.jpg`, `${FOLDER}/r1.jpg`]);
  assertEquals(data.acknowledgements[0].signaturePath, `${FOLDER}/sender.png`);
});

Deno.test("loadReceiptData drops branding when the plan does not include it", async () => {
  const data = await loadReceiptData(db("completed", "free"), HANDOVER);
  assertEquals(data.organization.logoPath, null);
  assertEquals(data.organization.brandColor, null);
});

Deno.test("loadBranding validates what the database returns", async () => {
  const fake = (answer: unknown) => new FakeDb({}, { receipt_branding: () => answer });
  assertEquals(await loadBranding(fake(null), ORG), { logoPath: null, brandColor: null });
  assertEquals(
    await loadBranding(
      fake({ enabled: true, logo_path: "other-org/logo.png", brand_color: "red" }),
      ORG,
    ),
    { logoPath: null, brandColor: null },
  );
  assertEquals(
    await loadBranding(
      fake({ enabled: true, logo_path: `${ORG}/logo.webp`, brand_color: "#a1b2c3" }),
      ORG,
    ),
    { logoPath: `${ORG}/logo.webp`, brandColor: "#A1B2C3" },
  );
});

Deno.test("loadReceiptData ignores a signature outside the handover's folder", async () => {
  const tables = fixtureTables();
  tables.handover_acknowledgements[0].signature_path = `${ORG}/elsewhere/sender.png`;
  const data = await loadReceiptData(new FakeDb(tables, fixtureRpcs()), HANDOVER);
  assertEquals(data.acknowledgements[0].signaturePath, null);
});

Deno.test("loadReceiptData uses the rejection acknowledgement time for rejected handovers", async () => {
  const data = await loadReceiptData(db("rejected"), HANDOVER);
  assertEquals(data.handover.status, "rejected");
  assertEquals(data.handover.receiptNumber, null);
  assertEquals(data.handover.finalizedAt, "2026-12-10T10:29:59+00:00");
  assertEquals(data.accessories.every((a) => a.presentAtReceipt === null), true);
});

Deno.test("loadReceiptData supports an external recipient", async () => {
  const tables = fixtureTables();
  Object.assign(tables.handovers[0], {
    receiver_member_id: null,
    external_recipient: { name: "Vendor Rep", email: "rep@vendor.example", company: "Vendor" },
  });
  tables.handover_acknowledgements[1].member_id = null;
  const data = await loadReceiptData(new FakeDb(tables, fixtureRpcs()), HANDOVER);
  assertEquals(data.receiver.external, true);
  assertEquals(data.receiver.company, "Vendor");
  assertEquals(data.acknowledgements[1].confirmedByEmail, "rep@vendor.example");
});

Deno.test("loadReceiptData refuses non-final and missing handovers", async () => {
  await assertRejects(
    () => loadReceiptData(db("pending"), HANDOVER),
    Error,
    "not final",
  );
  await assertRejects(
    () => loadReceiptData(db(), crypto.randomUUID()),
    NotFoundError,
  );
});

Deno.test("loadHandoverState", async () => {
  const state = await loadHandoverState(db(), HANDOVER);
  assertEquals(state, {
    id: HANDOVER,
    organizationId: ORG,
    status: "completed",
    receiptPath: null,
    receiptSha256: null,
  });
});
