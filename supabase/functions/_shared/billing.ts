// Database access for the billing functions, behind an interface so handlers can be tested with
// FakeBillingStore (billing_testing.ts). The Supabase implementation uses the service role and the
// service-role-only RPCs from migration 20261217000001_billing.sql.

import type { SupabaseClient } from "@supabase/supabase-js";
import { BackendError } from "./supabase.ts";

export type EventSource = "verify" | "play_rtdn";

export interface BillingProduct {
  productId: string;
  tier: string;
  period: string;
  active: boolean;
}

export interface ApplyInput {
  organizationId: string;
  productId: string;
  purchaseToken: string;
  playState: string;
  expiry: string | null;
  purchasedBy: string | null;
  source: EventSource;
  eventType: string;
  messageId?: string | null;
  payload?: Record<string, unknown>;
}

export interface BillingState {
  result: "applied" | "pending" | "ignored_stale_token" | "duplicate";
  organization_id: string;
  tier: string;
  effective_tier: string;
  status: string;
  current_period_end: string | null;
}

export interface EventInput {
  organizationId: string | null;
  source: EventSource;
  eventType: string;
  result: string;
  messageId?: string | null;
  purchaseToken?: string | null;
  productId?: string | null;
  playState?: string | null;
  payload?: Record<string, unknown>;
}

export interface BillingStore {
  /** True when the user is the active owner of the organization. */
  isOwner(organizationId: string, userId: string): Promise<boolean>;
  product(productId: string): Promise<BillingProduct | null>;
  /** The organization's obfuscated account id (created on first use). */
  accountId(organizationId: string): Promise<string>;
  organizationForAccount(obfuscatedAccountId: string): Promise<string | null>;
  /** The organization whose current subscription holds this purchase token. */
  organizationForToken(purchaseToken: string): Promise<string | null>;
  messageSeen(messageId: string): Promise<boolean>;
  /** Throws BillingRuleError for business-rule rejections. */
  apply(input: ApplyInput): Promise<BillingState>;
  /** False when the message id was already recorded. */
  recordEvent(input: EventInput): Promise<boolean>;
}

/** A rule violation raised by the database (`P0001`), e.g. PURCHASE_TOKEN_IN_USE. Permanent. */
export class BillingRuleError extends Error {
  constructor(readonly code: string) {
    super(code);
    this.name = "BillingRuleError";
  }
}

export function supabaseBillingStore(client: SupabaseClient): BillingStore {
  async function rpc<T>(fn: string, args: Record<string, unknown>): Promise<T> {
    const { data, error } = await client.rpc(fn, args);
    if (error) {
      if (error.code === "P0001") throw new BillingRuleError(error.message);
      throw new BackendError(`rpc ${fn}: ${error.message}`, error.code);
    }
    return data as T;
  }

  return {
    async isOwner(organizationId, userId) {
      const { data, error } = await client.from("organization_members").select("id")
        .eq("organization_id", organizationId).eq("user_id", userId)
        .eq("role", "owner").eq("status", "active").maybeSingle();
      if (error) {
        throw new BackendError(`select organization_members: ${error.message}`, error.code);
      }
      return data !== null;
    },
    async product(productId) {
      const { data, error } = await client.from("billing_products")
        .select("product_id, tier, period, active").eq("product_id", productId).maybeSingle();
      if (error) throw new BackendError(`select billing_products: ${error.message}`, error.code);
      if (!data) return null;
      return {
        productId: data.product_id,
        tier: data.tier,
        period: data.period,
        active: data.active,
      };
    },
    accountId(organizationId) {
      return rpc<string>("play_account_id", { p_organization_id: organizationId });
    },
    organizationForAccount(obfuscatedAccountId) {
      return rpc<string | null>("play_account_organization", {
        p_obfuscated_account_id: obfuscatedAccountId,
      });
    },
    async organizationForToken(purchaseToken) {
      const { data, error } = await client.from("subscriptions").select("organization_id")
        .eq("purchase_token", purchaseToken).maybeSingle();
      if (error) throw new BackendError(`select subscriptions: ${error.message}`, error.code);
      return (data?.organization_id as string | undefined) ?? null;
    },
    async messageSeen(messageId) {
      const { data, error } = await client.from("billing_events").select("id")
        .eq("message_id", messageId).maybeSingle();
      if (error) throw new BackendError(`select billing_events: ${error.message}`, error.code);
      return data !== null;
    },
    apply(i) {
      return rpc<BillingState>("play_apply_subscription", {
        p_organization_id: i.organizationId,
        p_product_id: i.productId,
        p_purchase_token: i.purchaseToken,
        p_play_state: i.playState,
        p_expiry: i.expiry,
        p_purchased_by: i.purchasedBy,
        p_source: i.source,
        p_event_type: i.eventType,
        p_message_id: i.messageId ?? null,
        p_payload: i.payload ?? {},
      });
    },
    recordEvent(i) {
      return rpc<boolean>("play_record_event", {
        p_organization_id: i.organizationId,
        p_source: i.source,
        p_event_type: i.eventType,
        p_result: i.result,
        p_message_id: i.messageId ?? null,
        p_purchase_token: i.purchaseToken ?? null,
        p_product_id: i.productId ?? null,
        p_play_state: i.playState ?? null,
        p_payload: i.payload ?? {},
      });
    },
  };
}
