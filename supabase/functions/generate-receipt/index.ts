// generate-receipt: renders, stores and fingerprints the PDF receipt of a finalized handover.
// Invoked by a Database Webhook on `handovers` UPDATE, or manually with `{ "handover_id": "…" }`.
// See docs/api/receipts.md. Deployed with --no-verify-jwt: the function authenticates callers
// itself (service-role bearer token or x-webhook-secret).

import { createLogger } from "../_shared/log.ts";
import { createAdminClient, supabaseDb, supabaseStorage } from "../_shared/supabase.ts";
import { handle } from "./handler.ts";

const client = createAdminClient();
const deps = {
  serviceRoleKey: Deno.env.get("SUPABASE_SERVICE_ROLE_KEY"),
  webhookSecret: Deno.env.get("RECEIPT_WEBHOOK_SECRET"),
  db: supabaseDb(client),
  storage: supabaseStorage(client),
  log: createLogger("generate-receipt"),
};

Deno.serve((req) => handle(req, deps));
