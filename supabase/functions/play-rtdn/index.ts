// play-rtdn: Pub/Sub push endpoint for Google Play Real-time Developer Notifications. Renewals,
// cancellations, grace periods, holds, pauses, expiries and refunds update `subscriptions`.
// See docs/api/billing.md. Deployed with --no-verify-jwt: Pub/Sub sends a Google-signed OIDC token,
// which the handler verifies itself.

import { supabaseBillingStore } from "../_shared/billing.ts";
import {
  GoogleOidcVerifier,
  parseServiceAccount,
  ServiceAccountTokenSource,
} from "../_shared/google.ts";
import { createLogger } from "../_shared/log.ts";
import { googlePlayClient } from "../_shared/play.ts";
import { createAdminClient, requireEnv } from "../_shared/supabase.ts";
import { handle } from "./handler.ts";

const client = createAdminClient();
const packageName = requireEnv("PLAY_PACKAGE_NAME");
const tokens = new ServiceAccountTokenSource(
  parseServiceAccount(requireEnv("GOOGLE_SERVICE_ACCOUNT_JSON")),
);
const deps = {
  verifier: new GoogleOidcVerifier({
    audience: requireEnv("RTDN_AUDIENCE"),
    email: requireEnv("RTDN_SERVICE_ACCOUNT_EMAIL"),
  }),
  packageName,
  store: supabaseBillingStore(client),
  play: googlePlayClient({ packageName, tokens }),
  log: createLogger("play-rtdn"),
};

Deno.serve((req) => handle(req, deps));
