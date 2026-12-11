import { assert, assertEquals, assertFalse } from "@std/assert";
import { memoryLogger } from "../_shared/log.ts";
import { FakeDb, FakeStorage } from "../_shared/testing.ts";
import { type Deps, extractHandoverId, handle, receiptPath, sha256Hex } from "./handler.ts";
import type { ReceiptData } from "./model.ts";
import { render } from "./render.ts";
import { sampleImages } from "./sample.ts";
import { fixtureRpcs, fixtureTables, FOLDER, HANDOVER, ORG } from "./testdata.ts";

const SERVICE_KEY = "service-role-key-for-tests";
const SECRET = "webhook-secret-0123456789abcdef";
const PATH = receiptPath(ORG, HANDOVER);

function setup(status = "completed") {
  // notify_receipt_ready behaves like the SQL function: once per handover, then 0.
  const notified = new Set<string>();
  const db = new FakeDb(fixtureTables(status), {
    ...fixtureRpcs(),
    notify_receipt_ready: (args) => {
      const id = String(args.p_handover_id);
      if (notified.has(id)) return 0;
      notified.add(id);
      return 2;
    },
  });
  const images = sampleImages();
  const storage = new FakeStorage({
    [`org-branding/${ORG}/logo.png`]: images.logo!,
    [`signatures/${FOLDER}/sender.png`]: images.signatures!.sender!,
    [`handover-photos/${FOLDER}/s1.jpg`]: images.photos!.get("p/sender-1.jpg")!,
  });
  let renders = 0;
  const log = memoryLogger();
  const deps: Deps = {
    serviceRoleKey: SERVICE_KEY,
    webhookSecret: SECRET,
    db,
    storage,
    log,
    render: (data: ReceiptData, imgs) => {
      renders++;
      return render(data, imgs);
    },
  };
  return { db, storage, deps, log, renders: () => renders };
}

function req(body: unknown, headers: Record<string, string> = { "x-webhook-secret": SECRET }) {
  return new Request("http://localhost/generate-receipt", {
    method: "POST",
    headers: { "content-type": "application/json", ...headers },
    body: JSON.stringify(body),
  });
}

function webhook(status = "completed") {
  return {
    type: "UPDATE",
    table: "handovers",
    schema: "public",
    record: { id: HANDOVER, status },
    old_record: { id: HANDOVER, status: "pending" },
  };
}

Deno.test("rejects requests without valid credentials", async () => {
  const { deps, storage, db } = setup();
  for (
    const headers of [
      {},
      { "x-webhook-secret": "wrong" },
      { "x-webhook-secret": SECRET + "x" },
      { authorization: "Bearer not-the-key" },
      { authorization: SERVICE_KEY }, // missing "Bearer"
    ] as Record<string, string>[]
  ) {
    const res = await handle(req(webhook(), headers), deps);
    assertEquals(res.status, 401, JSON.stringify(headers));
    assertEquals((await res.json()).error.code, "UNAUTHORIZED");
  }
  assertEquals(storage.uploads.length, 0);
  assertEquals(db.queries.length, 0);
});

Deno.test("rejects every webhook secret when none is configured", async () => {
  const { deps } = setup();
  deps.webhookSecret = undefined;
  const res = await handle(req(webhook(), { "x-webhook-secret": "" }), deps);
  assertEquals(res.status, 401);
});

Deno.test("accepts the service-role key as a bearer token", async () => {
  const { deps } = setup("pending");
  const res = await handle(req(webhook(), { authorization: `Bearer ${SERVICE_KEY}` }), deps);
  assertEquals(res.status, 200);
});

Deno.test("only POST is allowed; OPTIONS is a CORS preflight", async () => {
  const { deps } = setup();
  const get = await handle(new Request("http://localhost/", { method: "GET" }), deps);
  assertEquals(get.status, 405);
  await get.body?.cancel();
  const opt = await handle(new Request("http://localhost/", { method: "OPTIONS" }), deps);
  assertEquals(opt.status, 204);
});

Deno.test("validates the handover id", async () => {
  const { deps } = setup();
  assertEquals((await handle(req({ handover_id: "nope" }), deps)).status, 400);
  assertEquals((await handle(req({ something: 1 }), deps)).status, 400);
  const bad = new Request("http://localhost/", {
    method: "POST",
    headers: { "x-webhook-secret": SECRET },
    body: "{not json",
  });
  assertEquals((await handle(bad, deps)).status, 400);
  assertEquals(extractHandoverId({ table: "assets", record: { id: HANDOVER } }), null);
  assertEquals(extractHandoverId({ handover_id: HANDOVER }), HANDOVER);
});

Deno.test("404 for an unknown handover", async () => {
  const { deps } = setup();
  const res = await handle(req({ handover_id: crypto.randomUUID() }), deps);
  assertEquals(res.status, 404);
});

Deno.test("skips handovers that are not final, trusting the database over the payload", async () => {
  for (const status of ["pending", "cancelled", "expired"]) {
    const { deps, storage, renders } = setup(status);
    // The payload claims completed; the database says otherwise.
    const res = await handle(req(webhook("completed")), deps);
    assertEquals(res.status, 200);
    assertEquals(await res.json(), { result: "skipped", reason: "status_not_final", status });
    assertEquals(renders(), 0);
    assertEquals(storage.uploads.length, 0);
  }
});

Deno.test("is idempotent when receipt_path is already set", async () => {
  const { deps, db, storage, renders } = setup();
  Object.assign(db.tables.handovers[0], { receipt_path: PATH, receipt_sha256: "abc" });
  const res = await handle(req(webhook()), deps);
  assertEquals(res.status, 200);
  assertEquals(await res.json(), {
    result: "already_generated",
    receipt_path: PATH,
    receipt_sha256: "abc",
    notified: 2, // an earlier run that stopped before notifying is completed now
  });
  assertEquals(renders(), 0);
  assertEquals(storage.uploads.length, 0);
  assertEquals(db.updates.length, 0);
});

Deno.test("generates, uploads and records the receipt", async () => {
  const { deps, db, storage } = setup();
  const res = await handle(req(webhook()), deps);
  assertEquals(res.status, 200);
  const body = await res.json();
  assertEquals(body.result, "generated");
  assertEquals(body.receipt_path, PATH);

  const stored = storage.objects.get(`receipts/${PATH}`)!;
  assertEquals(new TextDecoder().decode(stored.subarray(0, 5)), "%PDF-");
  assertEquals(body.receipt_sha256, await sha256Hex(stored));
  assertEquals(body.receipt_sha256.length, 64);
  assertEquals(storage.uploads, [{
    bucket: "receipts",
    path: PATH,
    contentType: "application/pdf",
  }]);
  assertEquals(db.tables.handovers[0].receipt_path, PATH);
  assertEquals(db.tables.handovers[0].receipt_sha256, body.receipt_sha256);
  assertEquals(db.updates[0].filter, { eq: { id: HANDOVER }, isNull: ["receipt_path"] });
  assertEquals(body.notified, 2);
  assertEquals(db.rpcCalls.filter((c) => c.fn === "notify_receipt_ready"), [
    { fn: "notify_receipt_ready", args: { p_handover_id: HANDOVER } },
  ]);
  assertEquals(db.rpcCalls.filter((c) => c.fn === "receipt_branding"), [
    { fn: "receipt_branding", args: { p_organization_id: ORG } },
  ]);
  // Images were requested from the right buckets; missing ones were skipped.
  assert(storage.downloads.includes(`org-branding/${ORG}/logo.png`));
  assert(storage.downloads.includes(`signatures/${FOLDER}/sender.png`));
  assert(storage.downloads.includes(`handover-photos/${FOLDER}/r1.jpg`));

  // A second invocation (the webhook fires again for our own UPDATE) is a no-op.
  const again = await handle(req(webhook()), deps);
  const againBody = await again.json();
  assertEquals(againBody.result, "already_generated");
  assertEquals(againBody.notified, 0);
  assertEquals(storage.uploads.length, 1);
  assertFalse(storage.downloads.some((d) => d.includes("someone-elses-folder")));
});

Deno.test("a lapsed plan's logo is not downloaded or printed", async () => {
  const { deps, db, storage } = setup();
  deps.db = new FakeDb(db.tables, fixtureRpcs("free"));
  const res = await handle(req(webhook()), deps);
  assertEquals((await res.json()).result, "generated");
  assertFalse(storage.downloads.some((d) => d.startsWith("org-branding/")));
});

Deno.test("a failed notification does not fail the stored receipt", async () => {
  const { deps, db, log } = setup();
  db.rpcs.notify_receipt_ready = () => {
    throw new Error("boom");
  };
  const res = await handle(req(webhook()), deps);
  assertEquals(res.status, 200);
  const body = await res.json();
  assertEquals(body.result, "generated");
  assertEquals(body.notified, null);
  assertEquals(db.tables.handovers[0].receipt_path, PATH);
  assert(log.lines.some((l) => l.level === "error" && l.msg.includes("notification")));
});

Deno.test("generates a receipt for a rejected handover", async () => {
  const { deps, db } = setup("rejected");
  const res = await handle(req({ handover_id: HANDOVER }), deps);
  assertEquals(res.status, 200);
  assertEquals((await res.json()).result, "generated");
  assertEquals(db.tables.handovers[0].receipt_path, PATH);
});

Deno.test("recovers when an earlier attempt uploaded the same bytes but did not record them", async () => {
  const first = setup();
  await handle(req(webhook()), first.deps);
  const bytes = first.storage.objects.get(`receipts/${PATH}`)!;

  const { deps, storage, db } = setup();
  storage.objects.set(`receipts/${PATH}`, bytes);
  const res = await handle(req(webhook()), deps);
  assertEquals(res.status, 200);
  assertEquals((await res.json()).result, "generated");
  assertEquals(db.tables.handovers[0].receipt_sha256, await sha256Hex(bytes));
});

Deno.test("409 when a different object already exists at the receipt path", async () => {
  const { deps, storage, db } = setup();
  storage.objects.set(`receipts/${PATH}`, new TextEncoder().encode("%PDF-1.7 something else"));
  const res = await handle(req(webhook()), deps);
  assertEquals(res.status, 409);
  assertEquals((await res.json()).error.code, "RECEIPT_CONFLICT");
  assertEquals(db.updates.length, 0);
  assertEquals(db.tables.handovers[0].receipt_path, null);
});

Deno.test("409 when a concurrent run recorded a different receipt", async () => {
  const { deps, db } = setup();
  const realUpdate = db.update.bind(db);
  db.update = (table, values, filter) => {
    // Another invocation wins the race just before ours.
    Object.assign(db.tables.handovers[0], { receipt_path: PATH, receipt_sha256: "other" });
    return realUpdate(table, values, filter);
  };
  const res = await handle(req(webhook()), deps);
  assertEquals(res.status, 409);
});

Deno.test("500 with a safe message when the database fails", async () => {
  const { deps, db, log } = setup();
  db.failWith = new Error("connection refused: password=hunter2");
  const res = await handle(req(webhook()), deps);
  assertEquals(res.status, 500);
  const text = await res.text();
  assertFalse(text.includes("hunter2"));
  assertEquals(JSON.parse(text).error, {
    code: "INTERNAL",
    message: "Receipt generation failed.",
  });
  assert(log.lines.some((l) => l.level === "error"));
});
