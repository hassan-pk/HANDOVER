// verify-play-purchase: the Android app calls this after a Google Play subscription purchase. It
// re-reads the purchase from the Play Developer API, checks it belongs to the organization, updates
// `subscriptions` and acknowledges the purchase. See docs/api/billing.md. Deployed with JWT
// verification on; the handler also resolves the user from the token.

import { supabaseBillingStore } from "../_shared/billing.ts";
import { parseServiceAccount, ServiceAccountTokenSource } from "../_shared/google.ts";
import { createLogger } from "../_shared/log.ts";
import { googlePlayClient } from "../_shared/play.ts";
import { createAdminClient, requireEnv } from "../_shared/supabase.ts";
import { handle } from "./handler.ts";

const client = createAdminClient();
const tokens = new ServiceAccountTokenSource(
  parseServiceAccount(requireEnv("GOOGLE_SERVICE_ACCOUNT_JSON")),
);
const deps = {
  async authenticate(jwt: string) {
    const { data, error } = await client.auth.getUser(jwt);
    if (error) {
      // 4xx: the token is invalid or expired. Anything else is an outage, not a bad credential.
      if (error.status && error.status < 500) return null;
      throw error;
    }
    return data.user?.id ?? null;
  },
  store: supabaseBillingStore(client),
  play: googlePlayClient({ packageName: requireEnv("PLAY_PACKAGE_NAME"), tokens }),
  log: createLogger("verify-play-purchase"),
};

Deno.serve((req) => handle(req, deps));
