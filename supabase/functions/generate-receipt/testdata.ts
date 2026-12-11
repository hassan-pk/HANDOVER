// Database rows shaped like the real schema, for load and handler tests. Not used at runtime.

import type { Row } from "../_shared/supabase.ts";
import type { RpcHandler } from "../_shared/testing.ts";

export const ORG = "11111111-1111-4111-8111-111111111111";
export const OTHER_ORG = "99999999-9999-4999-8999-999999999999";
export const HANDOVER = "22222222-2222-4222-8222-222222222222";
export const ASSET = "33333333-3333-4333-8333-333333333333";
export const SENDER = "44444444-4444-4444-8444-444444444444";
export const RECEIVER = "55555555-5555-4555-8555-555555555555";
export const SENDER_USER = "66666666-6666-4666-8666-666666666666";
export const RECEIVER_USER = "77777777-7777-4777-8777-777777777777";
export const DEPT = "88888888-8888-4888-8888-888888888888";
export const LOCATION = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
export const SENDER_ACK = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
export const RECEIVER_ACK = "cccccccc-cccc-4ccc-8ccc-cccccccccccc";
export const ACCESSORY = "dddddddd-dddd-4ddd-8ddd-dddddddddddd";
/** The handover's client_id, which names its evidence folder in handover-photos and signatures. */
export const CLIENT = "c0000000-0000-4000-8000-000000000000";
export const FOLDER = `${ORG}/${CLIENT}`;

/**
 * Fakes of the database functions the receipt generator calls. `receipt_branding` answers from the
 * fixture organization like the SQL function: `enabled` only on a paid plan.
 */
export function fixtureRpcs(tier: "free" | "pro" = "pro"): Record<string, RpcHandler> {
  return {
    receipt_branding: (args, db) => {
      const org = db.tables.organizations.find((o) => o.id === args.p_organization_id);
      if (!org) return null;
      return {
        organization_id: org.id,
        tier,
        enabled: tier !== "free",
        logo_path: org.logo_path,
        brand_color: org.brand_color,
      };
    },
    notify_receipt_ready: () => 2,
  };
}

export function fixtureTables(status = "completed"): Record<string, Row[]> {
  const completed = status === "completed";
  return {
    handovers: [{
      id: HANDOVER,
      organization_id: ORG,
      client_id: CLIENT,
      receipt_number: completed ? "HO-2026-000007" : null,
      type: "issue",
      status,
      asset_id: ASSET,
      sender_member_id: SENDER,
      receiver_member_id: RECEIVER,
      external_recipient: null,
      location_id: LOCATION,
      notes: "Desk handover",
      initiated_by: SENDER,
      expires_at: "2026-12-13T09:00:00+00:00",
      completed_at: completed ? "2026-12-10T10:30:00+00:00" : null,
      cancelled_at: null,
      cancel_reason: null,
      receipt_path: null,
      receipt_sha256: null,
      created_at: "2026-12-10T09:00:00+00:00",
      updated_at: "2026-12-10T10:30:00+00:00",
    }],
    organizations: [{
      id: ORG,
      name: "Acme",
      logo_path: `${ORG}/logo.png`,
      brand_color: "#0F766E",
      timezone: "Europe/Berlin",
    }],
    assets: [
      {
        id: ASSET,
        organization_id: ORG,
        name: "Phone",
        asset_tag: "PH-1",
        category: "Phones",
        brand: "Google",
        model: "Pixel 8",
        serial_number: "SN1",
      },
    ],
    organization_members: [
      {
        id: SENDER,
        organization_id: ORG,
        user_id: SENDER_USER,
        role: "manager",
        job_title: "IT lead",
        department_id: DEPT,
      },
      {
        id: RECEIVER,
        organization_id: ORG,
        user_id: RECEIVER_USER,
        role: "member",
        job_title: null,
        department_id: null,
      },
    ],
    profiles: [
      { id: SENDER_USER, full_name: "Sam Sender", email: "sam@acme.example" },
      { id: RECEIVER_USER, full_name: "Rae Receiver", email: "rae@acme.example" },
    ],
    departments: [{ id: DEPT, organization_id: ORG, name: "IT" }],
    locations: [{ id: LOCATION, organization_id: ORG, name: "HQ", address: null }],
    handover_acknowledgements: [
      {
        id: SENDER_ACK,
        organization_id: ORG,
        handover_id: HANDOVER,
        party: "sender",
        member_id: SENDER,
        decision: "confirmed",
        condition: "good",
        notes: null,
        signature_path: `${FOLDER}/sender.png`,
        acknowledged_at: "2026-12-10T09:00:00+00:00",
      },
      {
        id: RECEIVER_ACK,
        organization_id: ORG,
        handover_id: HANDOVER,
        party: "receiver",
        member_id: RECEIVER,
        decision: completed ? "accepted_with_discrepancies" : "rejected",
        condition: "fair",
        notes: "Case missing",
        signature_path: null,
        acknowledged_at: "2026-12-10T10:29:59+00:00",
      },
    ],
    handover_accessories: [
      {
        id: ACCESSORY,
        organization_id: ORG,
        handover_id: HANDOVER,
        name: "Case",
        quantity: 1,
        present_at_send: true,
        present_at_receipt: completed ? false : null,
        position: 1,
      },
      {
        id: "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee",
        organization_id: ORG,
        handover_id: HANDOVER,
        name: "Charger",
        quantity: 2,
        present_at_send: true,
        present_at_receipt: completed ? true : null,
        position: 0,
      },
    ],
    handover_discrepancies: completed
      ? [{
        id: "ffffffff-ffff-4fff-8fff-ffffffffffff",
        organization_id: ORG,
        handover_id: HANDOVER,
        acknowledgement_id: RECEIVER_ACK,
        type: "missing_accessory",
        description: "No case",
        accessory_id: ACCESSORY,
        reported_by: RECEIVER,
        created_at: "2026-12-10T10:29:59+00:00",
      }]
      : [],
    handover_photos: [
      {
        id: "12121212-1212-4121-8121-121212121212",
        organization_id: ORG,
        handover_id: HANDOVER,
        party: "receiver",
        storage_path: `${FOLDER}/r1.jpg`,
        caption: null,
        created_at: "2026-12-10T10:29:00+00:00",
      },
      {
        id: "13131313-1313-4131-8131-131313131313",
        organization_id: ORG,
        handover_id: HANDOVER,
        party: "sender",
        storage_path: `${FOLDER}/s1.jpg`,
        caption: "Front",
        created_at: "2026-12-10T09:00:00+00:00",
      },
      {
        // Outside the handover's folder (the RPCs never write this): never downloaded or printed.
        id: "15151515-1515-4151-8151-151515151515",
        organization_id: ORG,
        handover_id: HANDOVER,
        party: "sender",
        storage_path: `${ORG}/someone-elses-folder/s9.jpg`,
        caption: null,
        created_at: "2026-12-10T09:00:01+00:00",
      },
      {
        // Another tenant's row with the same handover id must never leak onto the receipt.
        id: "14141414-1414-4141-8141-141414141414",
        organization_id: OTHER_ORG,
        handover_id: HANDOVER,
        party: "sender",
        storage_path: `${OTHER_ORG}/x/leak.jpg`,
        caption: "leak",
        created_at: "2026-12-10T09:00:00+00:00",
      },
    ],
  };
}
