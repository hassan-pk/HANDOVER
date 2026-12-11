// Loads everything a receipt needs for one handover through the service-role client.
//
// The schema is supabase/migrations/20261214000001_handovers.sql (M3) and the tables it builds on.
// All database column names live in the `COLUMNS` map below, so a schema rename is a one-line
// change here; the unit tests check every name against the migrations. Every query is scoped by the
// handover's organization_id even though the service role bypasses RLS: a mis-joined id can never
// pull another tenant's data onto a receipt.
//
// Branding comes from `receipt_branding` (the service-role twin of `organization_branding`): the
// logo and brand colour are used only while the organization's plan includes custom branding.
// Photo and signature paths are used only inside the handover's own folder,
// `{organization_id}/{handover client_id}/`, the rule the handover RPCs enforce on write.

import type { Db, Row } from "../_shared/supabase.ts";
import type {
  AckDecision,
  AssetCondition,
  DiscrepancyType,
  FinalStatus,
  HandoverStatus,
  HandoverType,
  MemberRole,
  PartyRole,
  ReceiptAcknowledgement,
  ReceiptData,
  ReceiptParty,
} from "./model.ts";

export const COLUMNS = {
  handovers: [
    "id",
    "organization_id",
    "client_id",
    "receipt_number",
    "type",
    "status",
    "asset_id",
    "sender_member_id",
    "receiver_member_id",
    "external_recipient",
    "location_id",
    "notes",
    "initiated_by",
    "completed_at",
    "receipt_path",
    "receipt_sha256",
    "created_at",
    "updated_at",
  ],
  organizations: ["id", "name", "timezone"],
  assets: ["id", "name", "asset_tag", "category", "brand", "model", "serial_number"],
  organization_members: ["id", "user_id", "role", "job_title", "department_id"],
  profiles: ["id", "full_name", "email"],
  departments: ["id", "name"],
  locations: ["id", "name", "address"],
  handover_acknowledgements: [
    "id",
    "party",
    "member_id",
    "decision",
    "condition",
    "notes",
    "signature_path",
    "acknowledged_at",
  ],
  handover_accessories: [
    "id",
    "name",
    "quantity",
    "present_at_send",
    "present_at_receipt",
    "position",
  ],
  handover_discrepancies: [
    "id",
    "acknowledgement_id",
    "type",
    "description",
    "accessory_id",
    "reported_by",
    "created_at",
  ],
  handover_photos: ["id", "party", "storage_path", "caption", "created_at"],
} as const;

const cols = (t: keyof typeof COLUMNS) => COLUMNS[t].join(",");

/** Database function that returns `{enabled, logo_path, brand_color, …}` for the service role. */
export const BRANDING_RPC = "receipt_branding";

const HEX_COLOR = /^#[0-9A-Fa-f]{6}$/;

export interface Branding {
  logoPath: string | null;
  brandColor: string | null;
}

/** Logo and colour to print, or nulls when the plan does not include custom branding. */
export async function loadBranding(db: Db, organizationId: string): Promise<Branding> {
  const b = await db.rpc(BRANDING_RPC, { p_organization_id: organizationId }) as Row | null;
  if (!b || b.enabled !== true) return { logoPath: null, brandColor: null };
  const logo = typeof b.logo_path === "string" && b.logo_path.startsWith(`${organizationId}/`)
    ? b.logo_path
    : null;
  const color = typeof b.brand_color === "string" && HEX_COLOR.test(b.brand_color)
    ? b.brand_color.toUpperCase()
    : null;
  return { logoPath: logo, brandColor: color };
}

export class NotFoundError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "NotFoundError";
  }
}

/** The few handover fields the handler needs before deciding whether to render. */
export interface HandoverState {
  id: string;
  organizationId: string;
  status: HandoverStatus;
  receiptPath: string | null;
  receiptSha256: string | null;
}

export async function loadHandoverState(db: Db, id: string): Promise<HandoverState | null> {
  const row = await db.one(
    "handovers",
    "id,organization_id,status,receipt_path,receipt_sha256",
    { eq: { id } },
  );
  if (!row) return null;
  return {
    id: str(row, "id"),
    organizationId: str(row, "organization_id"),
    status: str(row, "status") as HandoverStatus,
    receiptPath: optStr(row, "receipt_path"),
    receiptSha256: optStr(row, "receipt_sha256"),
  };
}

export async function loadReceiptData(db: Db, handoverId: string): Promise<ReceiptData> {
  const h = await db.one("handovers", cols("handovers"), { eq: { id: handoverId } });
  if (!h) throw new NotFoundError("handover not found");
  const status = str(h, "status");
  if (status !== "completed" && status !== "rejected") {
    throw new Error(`handover is ${status}, not final`);
  }
  const orgId = str(h, "organization_id");
  const scoped = (extra: Record<string, string> = {}) => ({
    eq: { organization_id: orgId, ...extra },
  });

  // Evidence files must sit in this handover's folder; anything else is ignored.
  const folder = `${orgId}/${str(h, "client_id")}/`;
  const inFolder = (path: string | null) => path !== null && path.startsWith(folder) ? path : null;

  const children = (table: keyof typeof COLUMNS, order: string) =>
    db.many(table, cols(table), scoped({ handover_id: handoverId }), [
      { column: order },
      { column: "id" },
    ]);
  const locationId = optStr(h, "location_id");

  const [org, branding, asset, location, acks, accessories, discrepancies, photos] = await Promise
    .all([
      db.one("organizations", cols("organizations"), { eq: { id: orgId } }),
      loadBranding(db, orgId),
      db.one("assets", cols("assets"), scoped({ id: str(h, "asset_id") })),
      locationId
        ? db.one("locations", cols("locations"), scoped({ id: locationId }))
        : Promise.resolve(null),
      children("handover_acknowledgements", "acknowledged_at"),
      children("handover_accessories", "position"),
      children("handover_discrepancies", "created_at"),
      children("handover_photos", "created_at"),
    ]);
  if (!org) throw new NotFoundError("organization not found");
  if (!asset) throw new NotFoundError("asset not found");

  // Members referenced anywhere on the receipt, then their profiles and departments.
  const memberIds = unique([
    optStr(h, "sender_member_id"),
    optStr(h, "receiver_member_id"),
    optStr(h, "initiated_by"),
    ...acks.map((a) => optStr(a, "member_id")),
    ...discrepancies.map((d) => optStr(d, "reported_by")),
  ]);
  const members = await db.many("organization_members", cols("organization_members"), {
    eq: { organization_id: orgId },
    in: { column: "id", values: memberIds },
  });
  const [profiles, departments] = await Promise.all([
    db.many("profiles", cols("profiles"), {
      in: { column: "id", values: unique(members.map((m) => optStr(m, "user_id"))) },
    }),
    db.many("departments", cols("departments"), {
      eq: { organization_id: orgId },
      in: { column: "id", values: unique(members.map((m) => optStr(m, "department_id"))) },
    }),
  ]);
  const memberById = indexBy(members);
  const profileById = indexBy(profiles);
  const departmentById = indexBy(departments);

  const party = (memberId: string | null): ReceiptParty => {
    const m = memberId ? memberById.get(memberId) : undefined;
    const p = m ? profileById.get(str(m, "user_id")) : undefined;
    const dep = m && optStr(m, "department_id")
      ? departmentById.get(str(m, "department_id"))
      : undefined;
    return {
      name: p ? str(p, "full_name") : "Unknown member",
      email: p ? optStr(p, "email") : null,
      role: m ? (optStr(m, "role") as MemberRole | null) : null,
      jobTitle: m ? optStr(m, "job_title") : null,
      department: dep ? str(dep, "name") : null,
      company: null,
      external: false,
    };
  };
  const memberName = (memberId: string | null): string | null =>
    memberId ? party(memberId).name : null;

  const external = h.external_recipient as
    | { name?: string; email?: string; company?: string }
    | null
    | undefined;
  const receiver: ReceiptParty = optStr(h, "receiver_member_id") || !external
    ? party(optStr(h, "receiver_member_id"))
    : {
      name: external.name?.trim() || "External recipient",
      email: external.email?.trim() || null,
      role: null,
      jobTitle: null,
      department: null,
      company: external.company?.trim() || null,
      external: true,
    };

  const acknowledgements: ReceiptAcknowledgement[] = acks.map((a) => {
    const role = str(a, "party") as PartyRole;
    const memberId = optStr(a, "member_id");
    const who = memberId ? party(memberId) : role === "receiver" ? receiver : party(null);
    return {
      party: role,
      decision: str(a, "decision") as AckDecision,
      condition: str(a, "condition") as AssetCondition,
      notes: optStr(a, "notes"),
      acknowledgedAt: str(a, "acknowledged_at"),
      signaturePath: inFolder(optStr(a, "signature_path")),
      confirmedByName: who.name,
      confirmedByEmail: who.email,
    };
  });

  const accessoryName = new Map(accessories.map((a) => [str(a, "id"), str(a, "name")]));

  return {
    handover: {
      id: str(h, "id"),
      receiptNumber: optStr(h, "receipt_number"),
      type: str(h, "type") as HandoverType,
      status: status as FinalStatus,
      notes: optStr(h, "notes"),
      initiatedAt: str(h, "created_at"),
      initiatedBy: memberName(optStr(h, "initiated_by")),
      finalizedAt: finalizedAt(h, status as FinalStatus, acknowledgements),
    },
    organization: {
      id: str(org, "id"),
      name: str(org, "name"),
      timezone: optStr(org, "timezone") ?? "UTC",
      logoPath: branding.logoPath,
      brandColor: branding.brandColor,
    },
    asset: {
      name: str(asset, "name"),
      assetTag: str(asset, "asset_tag"),
      category: optStr(asset, "category") ?? "Uncategorised",
      brand: optStr(asset, "brand"),
      model: optStr(asset, "model"),
      serialNumber: optStr(asset, "serial_number"),
    },
    sender: party(optStr(h, "sender_member_id")),
    receiver,
    location: location
      ? { name: str(location, "name"), address: optStr(location, "address") }
      : null,
    acknowledgements,
    accessories: accessories.map((a) => ({
      name: str(a, "name"),
      quantity: Number(a.quantity ?? 1),
      presentAtSend: a.present_at_send === true,
      presentAtReceipt: typeof a.present_at_receipt === "boolean" ? a.present_at_receipt : null,
    })),
    discrepancies: discrepancies.map((d) => ({
      type: str(d, "type") as DiscrepancyType,
      description: str(d, "description"),
      reportedBy: memberName(optStr(d, "reported_by")) ?? "Unknown member",
      accessoryName: optStr(d, "accessory_id")
        ? accessoryName.get(str(d, "accessory_id")) ?? null
        : null,
    })),
    // Sender's photos first, each party's in upload order (stable sort keeps the query order).
    photos: [...photos]
      .filter((p) => inFolder(optStr(p, "storage_path")) !== null)
      .sort((a, b) => partyRank(a) - partyRank(b))
      .map((p) => ({
        party: str(p, "party") as PartyRole,
        storagePath: str(p, "storage_path"),
        caption: optStr(p, "caption"),
      })),
  };
}

/**
 * Completed: `completed_at`. Rejected: the receiver's rejecting acknowledgement (server clock),
 * falling back to `updated_at`. Never the render time, so the PDF stays deterministic.
 */
function finalizedAt(h: Row, status: FinalStatus, acks: ReceiptAcknowledgement[]): string {
  if (status === "completed") {
    return optStr(h, "completed_at") ?? str(h, "updated_at");
  }
  const rejection = acks.find((a) => a.party === "receiver" && a.decision === "rejected") ??
    acks.find((a) => a.party === "receiver");
  return rejection?.acknowledgedAt ?? optStr(h, "completed_at") ?? str(h, "updated_at");
}

function partyRank(row: Row): number {
  return row.party === "sender" ? 0 : 1;
}

function str(row: Row, key: string): string {
  const v = row[key];
  if (v === null || v === undefined) throw new Error(`missing column value: ${key}`);
  return String(v);
}

function optStr(row: Row, key: string): string | null {
  const v = row[key];
  return v === null || v === undefined || v === "" ? null : String(v);
}

function unique(values: (string | null)[]): string[] {
  return [...new Set(values.filter((v): v is string => !!v))].sort();
}

function indexBy(rows: Row[]): Map<string, Row> {
  return new Map(rows.map((r) => [String(r.id), r]));
}
