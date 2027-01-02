import { assertEquals } from "@std/assert";
import {
  brandModel,
  conditionLabel,
  decisionLabel,
  discrepancyLabel,
  formatTimestamp,
  initials,
  partyRoleLine,
  resolveTimeZone,
  typeLabel,
  utcOffset,
} from "./format.ts";

Deno.test("formatTimestamp renders in the organisation zone with the zone named", () => {
  assertEquals(
    formatTimestamp("2026-12-10T11:03:09.021+00:00", "Asia/Karachi"),
    "10 Dec 2026, 16:03:09 Asia/Karachi (UTC+05:00)",
  );
  assertEquals(
    formatTimestamp("2026-12-10T23:30:00Z", "Asia/Kolkata"),
    "11 Dec 2026, 05:00:00 Asia/Kolkata (UTC+05:30)",
  );
  assertEquals(
    formatTimestamp("2026-01-05T03:04:05Z", "America/New_York"),
    "4 Jan 2026, 22:04:05 America/New_York (UTC-05:00)",
  );
});

Deno.test("formatTimestamp follows daylight saving time", () => {
  assertEquals(
    formatTimestamp("2026-07-01T12:00:00Z", "Europe/Berlin"),
    "1 Jul 2026, 14:00:00 Europe/Berlin (UTC+02:00)",
  );
  assertEquals(
    formatTimestamp("2026-01-01T12:00:00Z", "Europe/Berlin"),
    "1 Jan 2026, 13:00:00 Europe/Berlin (UTC+01:00)",
  );
});

Deno.test("formatTimestamp falls back to UTC for unknown zones and handles midnight", () => {
  assertEquals(resolveTimeZone("Not/AZone"), "UTC");
  assertEquals(resolveTimeZone(null), "UTC");
  assertEquals(
    formatTimestamp("2026-03-01T00:00:00Z", "Not/AZone"),
    "1 Mar 2026, 00:00:00 UTC (UTC+00:00)",
  );
  assertEquals(formatTimestamp("garbage", "UTC"), "Unknown time");
});

Deno.test("utcOffset handles negative half-hour zones", () => {
  assertEquals(utcOffset(new Date("2026-01-15T12:00:00Z"), "America/St_Johns"), "-03:30");
});

Deno.test("labels", () => {
  assertEquals(conditionLabel("unusable"), "Unusable");
  assertEquals(typeLabel("return"), "Return");
  assertEquals(decisionLabel("accepted_with_discrepancies"), "Accepted with problems");
  assertEquals(discrepancyLabel("serial_mismatch"), "Serial mismatch");
  assertEquals(brandModel("Dell", null), "Dell");
  assertEquals(brandModel("Dell", "Latitude 5440"), "Dell Latitude 5440");
  assertEquals(brandModel(null, " "), null);
  const base = {
    name: "A",
    email: null,
    department: null,
    company: null,
    external: false,
  };
  assertEquals(partyRoleLine({ ...base, role: "admin", jobTitle: "CFO" }), "CFO (Admin)");
  assertEquals(partyRoleLine({ ...base, role: "member", jobTitle: null }), "Member");
  assertEquals(
    partyRoleLine({ ...base, role: null, jobTitle: null, external: true }),
    "External recipient",
  );
});

Deno.test("initials take the first and the last name in any script", () => {
  assertEquals(initials("Sara Haddad"), "SH");
  assertEquals(initials("  anna-maria von der Lühe "), "AL");
  assertEquals(initials("Ирина Щербакова"), "ИЩ");
  assertEquals(initials("Omar"), "O");
  assertEquals(initials("42 !"), "");
});
