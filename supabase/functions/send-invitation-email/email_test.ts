import { assertEquals, assertFalse, assertStringIncludes } from "@std/assert";
import { escapeHtml, formatExpiry, plainLine, renderInvitationEmail } from "./email.ts";

const BASE = {
  organizationName: "Acme Ltd",
  invitedByName: "Sam Lee",
  role: "admin",
  email: "alex@example.com",
  expiresAt: "2026-12-19T08:05:00Z",
  link: "https://handover.example/invite/abcDEF_ghi-0123456789",
};

Deno.test("escapeHtml escapes the five special characters", () => {
  assertEquals(
    escapeHtml(`<a href="x">'&'</a>`),
    "&lt;a href=&quot;x&quot;&gt;&#39;&amp;&#39;&lt;/a&gt;",
  );
});

Deno.test("plainLine removes control characters and line breaks", () => {
  assertEquals(plainLine("Acme\r\nBcc: evil@example.com\tLtd"), "Acme Bcc: evil@example.com Ltd");
  assertEquals(plainLine("a".repeat(10), 5), "aaaa…");
  assertEquals(plainLine(`x${String.fromCharCode(0x2028)}y${String.fromCharCode(0)}z`), "x y z");
});

Deno.test("content: subject, intro with role, button link, expiry, recipient", () => {
  const m = renderInvitationEmail(BASE);
  assertEquals(m.subject, "Sam Lee invited you to join Acme Ltd on Handover");
  assertStringIncludes(m.text, "Sam Lee invited you to join Acme Ltd on Handover as an Admin.");
  assertStringIncludes(m.html, "as an Admin.");
  assertStringIncludes(m.html, `href="${BASE.link}"`);
  assertStringIncludes(m.html, "Accept invitation");
  assertStringIncludes(m.html, "#3977D5");
  assertStringIncludes(m.html, "#172B4D");
  assertStringIncludes(m.html, "#F7F8FA");
  assertStringIncludes(m.text, "expires on 19 December 2026, 08:05 UTC");
  assertStringIncludes(m.text, "sent to alex@example.com");
  assertStringIncludes(m.text, BASE.link);
});

Deno.test("without an inviter name, and roles get the right article", () => {
  const m = renderInvitationEmail({ ...BASE, invitedByName: null, role: "member" });
  assertEquals(m.subject, "You're invited to join Acme Ltd on Handover");
  assertStringIncludes(m.text, "as a Member.");
  assertStringIncludes(renderInvitationEmail({ ...BASE, role: "manager" }).text, "as a Manager.");
  assertStringIncludes(renderInvitationEmail({ ...BASE, role: "unknown" }).text, "as a Member.");
});

Deno.test("hostile names cannot inject HTML or headers", () => {
  const m = renderInvitationEmail({
    ...BASE,
    organizationName: `<img src=x onerror=alert(1)>\r\nX-Evil: 1`,
    invitedByName: `"><script>alert(1)</script>`,
    email: `a"<b>@example.com`,
  });
  assertFalse(m.html.includes("<script>"));
  assertFalse(m.html.includes("<img"));
  assertFalse(m.subject.includes("\n"));
  assertFalse(m.subject.includes("\r"));
  assertStringIncludes(m.html, "&lt;img src=x onerror=alert(1)&gt;");
  assertStringIncludes(m.html, "a&quot;&lt;b&gt;@example.com");
});

Deno.test("formatExpiry falls back to the raw value when unparseable", () => {
  assertEquals(formatExpiry("not a date"), "not a date");
});
