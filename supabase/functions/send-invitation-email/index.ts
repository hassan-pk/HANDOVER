// send-invitation-email: emails an invitation link through the Resend HTTP API. Invoked by the
// database (pg_net, Vault secret invite_webhook_secret) when an invitation is created or resent.
// See docs/api/team.md and docs/ops/email.md. Deployed with --no-verify-jwt: the function
// authenticates callers itself (x-webhook-secret or the service-role key).

import { createLogger } from "../_shared/log.ts";
import { createAdminClient, supabaseDb } from "../_shared/supabase.ts";
import { handle } from "./handler.ts";

const deps = {
  serviceRoleKey: Deno.env.get("SUPABASE_SERVICE_ROLE_KEY"),
  webhookSecret: Deno.env.get("INVITE_WEBHOOK_SECRET"),
  config: {
    resendApiKey: Deno.env.get("RESEND_API_KEY") || undefined,
    fromEmail: Deno.env.get("INVITE_FROM_EMAIL") || undefined,
    linkBase: Deno.env.get("INVITE_LINK_BASE") || undefined,
  },
  db: supabaseDb(createAdminClient()),
  fetch: (input: RequestInfo | URL, init?: RequestInit) => fetch(input, init),
  log: createLogger("send-invitation-email"),
};

Deno.serve((req) => handle(req, deps));
