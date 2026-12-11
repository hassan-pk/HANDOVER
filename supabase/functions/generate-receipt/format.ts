// Pure display helpers: dates in the organisation's time zone and human labels for enum values.

import type {
  AckDecision,
  AssetCondition,
  DiscrepancyType,
  HandoverType,
  MemberRole,
  PartyRole,
  ReceiptParty,
} from "./model.ts";

const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];

/** Returns `zone` if the runtime knows it, otherwise "UTC". */
export function resolveTimeZone(zone: string | null | undefined): string {
  if (!zone) return "UTC";
  try {
    new Intl.DateTimeFormat("en-US", { timeZone: zone });
    return zone;
  } catch {
    return "UTC";
  }
}

/** "+05:00", "-03:30" or "+00:00" for the zone's offset at `date`. */
export function utcOffset(date: Date, zone: string): string {
  const parts = zonedParts(date, zone);
  const asUtc = Date.UTC(
    parts.year,
    parts.month - 1,
    parts.day,
    parts.hour,
    parts.minute,
    parts.second,
  );
  const minutes = Math.round((asUtc - Math.floor(date.getTime() / 1000) * 1000) / 60000);
  const sign = minutes < 0 ? "-" : "+";
  const abs = Math.abs(minutes);
  return `${sign}${pad(Math.floor(abs / 60))}:${pad(abs % 60)}`;
}

/**
 * Formats a timestamp in the organisation's zone, with the zone named so the reader never has to
 * guess: `11 Dec 2026, 14:05:09 Asia/Karachi (UTC+05:00)`.
 */
export function formatTimestamp(iso: string, zone: string | null | undefined): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return "Unknown time";
  const tz = resolveTimeZone(zone);
  const p = zonedParts(date, tz);
  const base = `${p.day} ${MONTHS[p.month - 1]} ${p.year}, ${pad(p.hour)}:${pad(p.minute)}:${
    pad(p.second)
  }`;
  return `${base} ${tz} (UTC${utcOffset(date, tz)})`;
}

interface ZonedParts {
  year: number;
  month: number;
  day: number;
  hour: number;
  minute: number;
  second: number;
}

function zonedParts(date: Date, zone: string): ZonedParts {
  const fmt = new Intl.DateTimeFormat("en-US", {
    timeZone: zone,
    hourCycle: "h23",
    year: "numeric",
    month: "numeric",
    day: "numeric",
    hour: "numeric",
    minute: "numeric",
    second: "numeric",
  });
  const out: Record<string, number> = {};
  for (const part of fmt.formatToParts(date)) {
    if (part.type !== "literal") out[part.type] = Number(part.value);
  }
  return {
    year: out.year,
    month: out.month,
    day: out.day,
    hour: out.hour === 24 ? 0 : out.hour,
    minute: out.minute,
    second: out.second,
  };
}

function pad(n: number): string {
  return String(n).padStart(2, "0");
}

export function conditionLabel(c: AssetCondition): string {
  return ({
    new: "New",
    good: "Good",
    fair: "Fair",
    poor: "Poor",
    damaged: "Damaged",
    unusable: "Unusable",
  } as const)[c] ?? titleCase(c);
}

export function typeLabel(t: HandoverType): string {
  return ({ issue: "Issue", transfer: "Transfer", return: "Return" } as const)[t] ?? titleCase(t);
}

export function statusLabel(s: string): string {
  return ({
    completed: "Completed",
    rejected: "Rejected",
    pending: "Pending",
    cancelled: "Cancelled",
    expired: "Expired",
  } as Record<string, string>)[s] ?? titleCase(s);
}

export function decisionLabel(d: AckDecision): string {
  return ({
    confirmed: "Confirmed",
    accepted_with_discrepancies: "Accepted with discrepancies",
    rejected: "Rejected",
  } as const)[d] ?? titleCase(d);
}

export function discrepancyLabel(t: DiscrepancyType): string {
  return ({
    damage: "Damage",
    missing_accessory: "Missing accessory",
    wrong_item: "Wrong item",
    serial_mismatch: "Serial mismatch",
    other: "Other",
  } as const)[t] ?? titleCase(t);
}

export function roleLabel(r: MemberRole): string {
  return ({ owner: "Owner", admin: "Admin", manager: "Manager", member: "Member" } as const)[r] ??
    titleCase(r);
}

export function partyLabel(p: PartyRole): string {
  return p === "sender" ? "Sender" : "Receiver";
}

/** "IT Technician (Manager)", "Manager", "External recipient". */
export function partyRoleLine(p: ReceiptParty): string {
  if (p.external) return "External recipient";
  const role = p.role ? roleLabel(p.role) : null;
  if (p.jobTitle && role) return `${p.jobTitle} (${role})`;
  return p.jobTitle ?? role ?? "Member";
}

/** "Dell / Latitude 5440", "Dell", or "Not recorded". */
export function brandModel(brand: string | null, model: string | null): string {
  const parts = [brand, model].filter((v): v is string => !!v && v.trim() !== "");
  return parts.length ? parts.join(" / ") : "Not recorded";
}

export function orDash(v: string | null | undefined): string {
  return v && v.trim() !== "" ? v : "Not recorded";
}

function titleCase(s: string): string {
  const t = String(s).replaceAll("_", " ");
  return t.charAt(0).toUpperCase() + t.slice(1);
}
