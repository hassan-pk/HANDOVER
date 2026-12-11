// Everything the receipt shows, already resolved to display-ready values. `load.ts` builds it from
// the database; `render.ts` turns it into a PDF without touching the network.

export type HandoverType = "issue" | "transfer" | "return";
export type FinalStatus = "completed" | "rejected";
export type HandoverStatus = FinalStatus | "pending" | "cancelled" | "expired";
export type AssetCondition = "new" | "good" | "fair" | "poor" | "damaged" | "unusable";
export type PartyRole = "sender" | "receiver";
export type AckDecision = "confirmed" | "accepted_with_discrepancies" | "rejected";
export type DiscrepancyType =
  | "damage"
  | "missing_accessory"
  | "wrong_item"
  | "serial_mismatch"
  | "other";
export type MemberRole = "owner" | "admin" | "manager" | "member";

/** ISO-8601 timestamp with offset, as PostgREST returns `timestamptz`. */
export type Timestamp = string;

export interface ReceiptOrganization {
  id: string;
  name: string;
  /** IANA zone, e.g. "Asia/Karachi". Invalid values fall back to UTC when formatting. */
  timezone: string;
  /**
   * Path inside the `org-branding` bucket, or null. Null whenever custom branding is not enabled
   * (free or lapsed plan), even if a logo is still stored.
   */
  logoPath: string | null;
  /** `#RRGGBB` accent for headings, or null (default Handover colours). Same rule as the logo. */
  brandColor: string | null;
}

export interface ReceiptAsset {
  name: string;
  assetTag: string;
  category: string;
  brand: string | null;
  model: string | null;
  serialNumber: string | null;
}

export interface ReceiptParty {
  name: string;
  email: string | null;
  /** Organisation role; null for an external recipient. */
  role: MemberRole | null;
  jobTitle: string | null;
  department: string | null;
  /** External recipients (Phase 2) carry a company instead of a department. */
  company: string | null;
  external: boolean;
}

export interface ReceiptLocation {
  name: string;
  address: string | null;
}

export interface ReceiptAcknowledgement {
  party: PartyRole;
  decision: AckDecision;
  condition: AssetCondition;
  notes: string | null;
  /** Server clock. */
  acknowledgedAt: Timestamp;
  /** Path inside the `signatures` bucket, or null. */
  signaturePath: string | null;
  /** Who confirmed: the member's profile, or the external recipient. */
  confirmedByName: string;
  confirmedByEmail: string | null;
}

export interface ReceiptAccessory {
  name: string;
  quantity: number;
  presentAtSend: boolean;
  /** null until the receiver inspects (always null on a handover rejected without inspection). */
  presentAtReceipt: boolean | null;
}

export interface ReceiptDiscrepancy {
  type: DiscrepancyType;
  description: string;
  reportedBy: string;
  accessoryName: string | null;
}

export interface ReceiptPhoto {
  party: PartyRole;
  /** Path inside the `handover-photos` bucket. */
  storagePath: string;
  caption: string | null;
}

export interface ReceiptHandover {
  id: string;
  receiptNumber: string | null;
  type: HandoverType;
  status: FinalStatus;
  notes: string | null;
  initiatedAt: Timestamp;
  initiatedBy: string | null;
  /**
   * When the handover reached its final state: `completed_at` for completed handovers, the
   * receiver's rejection acknowledgement for rejected ones. Also the PDF's creation date, which
   * keeps the rendered bytes deterministic.
   */
  finalizedAt: Timestamp;
}

export interface ReceiptData {
  handover: ReceiptHandover;
  organization: ReceiptOrganization;
  asset: ReceiptAsset;
  sender: ReceiptParty;
  receiver: ReceiptParty;
  location: ReceiptLocation | null;
  acknowledgements: ReceiptAcknowledgement[];
  accessories: ReceiptAccessory[];
  discrepancies: ReceiptDiscrepancy[];
  photos: ReceiptPhoto[];
}

/** Binary assets fetched from Storage. Anything missing is simply left out of the receipt. */
export interface ReceiptImages {
  logo?: Uint8Array | null;
  /** Keyed by `ReceiptPhoto.storagePath`. */
  photos?: Map<string, Uint8Array>;
  /** Keyed by party. */
  signatures?: Partial<Record<PartyRole, Uint8Array>>;
}

export const MAX_PHOTOS = 6;
