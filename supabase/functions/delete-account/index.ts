// delete-account: deletes the signed-in user's account (Google Play account-deletion requirement).
// POST with the user's access token and `{ "confirm": "DELETE" }`. See docs/api/account-deletion.md.
// Deployed with JWT verification on (the default); the handler verifies the token again with Auth.

import { createLogger } from "../_shared/log.ts";
import { createAdminClient, requireEnv } from "../_shared/supabase.ts";
import { createDeps } from "./deps.ts";
import { handle } from "./handler.ts";

const deps = createDeps(
  createAdminClient(),
  requireEnv("SUPABASE_URL"),
  requireEnv("SUPABASE_ANON_KEY"),
  createLogger("delete-account"),
);

Deno.serve((req) => handle(req, deps));
