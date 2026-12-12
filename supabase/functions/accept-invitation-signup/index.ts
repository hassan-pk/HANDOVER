// accept-invitation-signup: creates a confirmed account for an invited person and accepts the
// invitation in one request. POST {token, password, full_name}; no sign-in needed. See
// docs/api/team.md. Deployed with --no-verify-jwt (the invitee has no session yet); the token is
// the credential and is checked by the database.

import { createLogger } from "../_shared/log.ts";
import { createAdminClient, supabaseDb } from "../_shared/supabase.ts";
import { supabaseAuthAdmin } from "./auth.ts";
import { handle } from "./handler.ts";

const client = createAdminClient();
const deps = {
  db: supabaseDb(client),
  auth: supabaseAuthAdmin(client),
  log: createLogger("accept-invitation-signup"),
};

Deno.serve((req) => handle(req, deps));
