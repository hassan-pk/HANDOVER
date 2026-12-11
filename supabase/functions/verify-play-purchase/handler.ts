// verify-play-purchase as a plain function of (request, deps), so it can be tested without a
// network. `index.ts` wires the real dependencies.
//
// Flow: authenticate the user (Supabase JWT) → validate the body → the caller must own the
// organization → the product must be on sale → fetch the purchase from the Play Developer API
// (never trust the client) → the purchase must contain the product and carry the organization's
// obfuscated account id → apply its state in the database → acknowledge it if still pending.

import { constantTimeEqual } from "../_shared/auth.ts";
import { BillingRuleError, type BillingStore } from "../_shared/billing.ts";
import { preflight } from "../_shared/cors.ts";
import { errorResponse, json } from "../_shared/http.ts";
import { errorMessage, type Logger } from "../_shared/log.ts";
import {
  isAcknowledgeable,
  isKnownState,
  lineItemFor,
  PlayApiError,
  type PlayClient,
} from "../_shared/play.ts";

export interface Deps {
  /** Resolves a Supabase access token to the user id, or null when it is not valid. */
  authenticate(jwt: string): Promise<string | null>;
  store: BillingStore;
  play: PlayClient;
  log: Logger;
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const PRODUCT_ID = /^[a-z0-9][a-z0-9._]{0,98}$/;
const TOKEN = /^[A-Za-z0-9._\-:]{1,4096}$/;

/** Database rule codes → HTTP status. Anything else is a 500. */
const RULE_STATUS: Record<string, number> = {
  PURCHASE_TOKEN_IN_USE: 409,
  SUBSCRIPTION_MANAGED_MANUALLY: 409,
  PRODUCT_NOT_AVAILABLE: 400,
  UNKNOWN_PRODUCT: 400,
  ORGANIZATION_NOT_FOUND: 404,
};

export interface VerifyRequest {
  organizationId: string;
  productId: string;
  purchaseToken: string;
}

export function parseBody(body: unknown): VerifyRequest | null {
  if (!body || typeof body !== "object") return null;
  const b = body as Record<string, unknown>;
  const { organization_id: org, product_id: product, purchase_token: token } = b;
  if (typeof org !== "string" || !UUID.test(org)) return null;
  if (typeof product !== "string" || !PRODUCT_ID.test(product)) return null;
  if (typeof token !== "string" || !TOKEN.test(token)) return null;
  return { organizationId: org.toLowerCase(), productId: product, purchaseToken: token };
}

export async function handle(req: Request, deps: Deps): Promise<Response> {
  const pre = preflight(req);
  if (pre) return pre;
  if (req.method !== "POST") return errorResponse(405, "METHOD_NOT_ALLOWED", "Use POST.");

  const auth = /^Bearer\s+(.+)$/i.exec((req.headers.get("authorization") ?? "").trim());
  let userId: string | null = null;
  if (auth) {
    try {
      userId = await deps.authenticate(auth[1].trim());
    } catch (e) {
      deps.log("error", "authentication failed", { error: errorMessage(e) });
      return errorResponse(500, "INTERNAL", "Verification failed.");
    }
  }
  if (!userId) return errorResponse(401, "UNAUTHORIZED", "Sign in to verify a purchase.");

  let body: unknown;
  try {
    body = await req.json();
  } catch {
    return errorResponse(400, "INVALID_JSON", "Body must be JSON.");
  }
  const input = parseBody(body);
  if (!input) {
    return errorResponse(
      400,
      "VALIDATION_FAILED",
      "Provide organization_id, product_id and purchase_token.",
    );
  }
  const { organizationId, productId, purchaseToken } = input;
  const log: Logger = (level, msg, fields) =>
    deps.log(level, msg, { organization_id: organizationId, product_id: productId, ...fields });

  try {
    if (!(await deps.store.isOwner(organizationId, userId))) {
      log("warn", "caller is not the owner", { user_id: userId });
      return errorResponse(403, "NOT_AUTHORIZED", "Only the owner can manage the subscription.");
    }
    const product = await deps.store.product(productId);
    if (!product?.active) {
      return errorResponse(400, "PRODUCT_NOT_AVAILABLE", "This plan is not available.");
    }

    let purchase;
    try {
      purchase = await deps.play.getSubscription(purchaseToken);
    } catch (e) {
      if (e instanceof PlayApiError && e.invalidToken) {
        log("warn", "Play rejected the purchase token", { status: e.status });
        return errorResponse(
          400,
          "INVALID_PURCHASE_TOKEN",
          "Google Play does not know this purchase.",
        );
      }
      log("error", "Play API unavailable", { error: errorMessage(e) });
      return errorResponse(502, "PLAY_UNAVAILABLE", "Google Play could not be reached. Try again.");
    }

    const item = lineItemFor(purchase, productId);
    if (!item) {
      log("warn", "purchase does not contain the product", {
        line_items: purchase.lineItems.map((i) => i.productId),
      });
      return errorResponse(400, "PRODUCT_MISMATCH", "The purchase is for a different product.");
    }

    const expected = await deps.store.accountId(organizationId);
    if (
      !purchase.obfuscatedAccountId ||
      !(await constantTimeEqual(purchase.obfuscatedAccountId, expected))
    ) {
      log("warn", "obfuscated account id mismatch");
      return errorResponse(
        403,
        "ACCOUNT_MISMATCH",
        "This purchase was not made for this organization.",
      );
    }

    if (!isKnownState(purchase.subscriptionState)) {
      log("error", "unsupported subscription state", { state: purchase.subscriptionState });
      return errorResponse(502, "PLAY_UNAVAILABLE", "Google Play returned an unexpected state.");
    }

    const state = await deps.store.apply({
      organizationId,
      productId,
      purchaseToken,
      playState: purchase.subscriptionState,
      expiry: item.expiryTime,
      purchasedBy: userId,
      source: "verify",
      eventType: "verify",
      payload: purchase.redacted,
    });

    // Acknowledge only after the entitlement is recorded: Play refunds purchases that stay
    // unacknowledged for three days. A failure here is retried by play-rtdn (and by calling this
    // function again), so it does not fail the request.
    let acknowledged = purchase.acknowledgementState === "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED";
    if (
      !acknowledged &&
      purchase.acknowledgementState === "ACKNOWLEDGEMENT_STATE_PENDING" &&
      isAcknowledgeable(purchase.subscriptionState) &&
      state.result === "applied"
    ) {
      try {
        await deps.play.acknowledge(item.productId, purchaseToken);
        acknowledged = true;
      } catch (e) {
        log("error", "acknowledge failed", { error: errorMessage(e) });
      }
    }

    log("info", "purchase verified", {
      result: state.result,
      state: purchase.subscriptionState,
      acknowledged,
      test_purchase: purchase.testPurchase,
    });
    return json({
      result: state.result,
      tier: state.tier,
      effective_tier: state.effective_tier,
      status: state.status,
      current_period_end: state.current_period_end,
      acknowledged,
    });
  } catch (e) {
    if (e instanceof BillingRuleError) {
      log("warn", "purchase rejected by a billing rule", { code: e.code });
      return errorResponse(RULE_STATUS[e.code] ?? 400, e.code, ruleMessage(e.code));
    }
    log("error", "verification failed", { error: errorMessage(e) });
    return errorResponse(500, "INTERNAL", "Verification failed.");
  }
}

function ruleMessage(code: string): string {
  switch (code) {
    case "PURCHASE_TOKEN_IN_USE":
      return "This purchase is already linked to another organization.";
    case "SUBSCRIPTION_MANAGED_MANUALLY":
      return "This organization's plan is managed by sales. Contact support.";
    case "PRODUCT_NOT_AVAILABLE":
    case "UNKNOWN_PRODUCT":
      return "This plan is not available.";
    case "ORGANIZATION_NOT_FOUND":
      return "Organization not found.";
    default:
      return "The purchase could not be applied.";
  }
}
