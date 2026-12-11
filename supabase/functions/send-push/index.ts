// send-push: delivers a notification row to the recipient's devices through FCM HTTP v1.
// Invoked by a Database Webhook on `notifications` INSERT (or the optional pg_net trigger), or
// manually with `{ "notification_id": "…" }`. See docs/api/push.md. Deployed with --no-verify-jwt:
// the function authenticates callers itself (service-role bearer token or x-webhook-secret).

import { parseServiceAccount, ServiceAccountTokenSource } from "../_shared/google.ts";
import { createLogger, errorMessage } from "../_shared/log.ts";
import { createAdminClient, supabaseDb } from "../_shared/supabase.ts";
import { projectIdOf } from "./config.ts";
import { FCM_SCOPE } from "./fcm.ts";
import { type Deps, handle } from "./handler.ts";

const log = createLogger("send-push");
const accountJson = Deno.env.get("FIREBASE_SERVICE_ACCOUNT_JSON") ?? "";

let tokens: Deps["tokens"] = null;
try {
  tokens = new ServiceAccountTokenSource(parseServiceAccount(accountJson), { scope: FCM_SCOPE });
} catch (e) {
  // Requests still authenticate and load data; sending answers 500 PUSH_NOT_CONFIGURED.
  log("error", "FCM service account unavailable", { error: errorMessage(e) });
}

const deps: Deps = {
  serviceRoleKey: Deno.env.get("SUPABASE_SERVICE_ROLE_KEY"),
  webhookSecret: Deno.env.get("PUSH_WEBHOOK_SECRET"),
  db: supabaseDb(createAdminClient()),
  log,
  projectId: Deno.env.get("FIREBASE_PROJECT_ID") || projectIdOf(accountJson),
  tokens,
};

Deno.serve((req) => handle(req, deps));
