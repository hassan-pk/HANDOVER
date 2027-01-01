// accept-invitation-signup: creates an account for an invited person. With the link from the
// invitation email it is confirmed and joined in one request; with a link the inviter copied, the
// person confirms their address first. POST {token, password, full_name}; no sign-in needed. See
// docs/api/team.md. Deployed with --no-verify-jwt (the invitee has no session yet); the token is
// the credential and is checked by the database, which also says whether it came from the inbox.

import { createClient } from "@supabase/supabase-js";
import { createLogger } from "../_shared/log.ts";
import { createAdminClient, requireEnv, supabaseDb } from "../_shared/supabase.ts";
import { supabaseAuthAdmin } from "./auth.ts";
import { handle } from "./handler.ts";

const client = createAdminClient();
// A client of its own per sign-up, with the public key: the same request anyone can make to Supabase
// Auth, and nothing of it stays behind in the service-role client.
const publicClient = () =>
  createClient(requireEnv("SUPABASE_URL"), requireEnv("SUPABASE_ANON_KEY"), {
    auth: { persistSession: false, autoRefreshToken: false, detectSessionInUrl: false },
  });
const deps = {
  db: supabaseDb(client),
  auth: supabaseAuthAdmin(client, publicClient),
  log: createLogger("accept-invitation-signup"),
};

Deno.serve((req) => handle(req, deps));
