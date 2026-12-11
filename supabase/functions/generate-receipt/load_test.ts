import { assertEquals, assertRejects } from "@std/assert";
import { FakeDb } from "../_shared/testing.ts";
import { loadHandoverState, loadReceiptData, NotFoundError } from "./load.ts";
import { fixtureTables, HANDOVER, ORG } from "./testdata.ts";

Deno.test("loadReceiptData maps a completed handover", async () => {
  const data = await loadReceiptData(new FakeDb(fixtureTables()), HANDOVER);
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
  // Sender photos first; another tenant's row is never included.
  assertEquals(data.photos.map((p) => p.storagePath), [`${ORG}/c0/s1.jpg`, `${ORG}/c0/r1.jpg`]);
});

Deno.test("loadReceiptData uses the rejection acknowledgement time for rejected handovers", async () => {
  const data = await loadReceiptData(new FakeDb(fixtureTables("rejected")), HANDOVER);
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
  const data = await loadReceiptData(new FakeDb(tables), HANDOVER);
  assertEquals(data.receiver.external, true);
  assertEquals(data.receiver.company, "Vendor");
  assertEquals(data.acknowledgements[1].confirmedByEmail, "rep@vendor.example");
});

Deno.test("loadReceiptData refuses non-final and missing handovers", async () => {
  await assertRejects(
    () => loadReceiptData(new FakeDb(fixtureTables("pending")), HANDOVER),
    Error,
    "not final",
  );
  await assertRejects(
    () => loadReceiptData(new FakeDb(fixtureTables()), crypto.randomUUID()),
    NotFoundError,
  );
});

Deno.test("loadHandoverState", async () => {
  const state = await loadHandoverState(new FakeDb(fixtureTables()), HANDOVER);
  assertEquals(state, {
    id: HANDOVER,
    organizationId: ORG,
    status: "completed",
    receiptPath: null,
    receiptSha256: null,
  });
});
