// The invitation email: subject, HTML and plain text. Every value that comes from users
// (organization name, inviter name, address) is escaped for HTML; the subject is stripped of
// control characters. Brand colours: ink #172B4D, primary #3977D5, background #F7F8FA.

import { ROLE_LABEL } from "../_shared/invitations.ts";

export interface InvitationEmailInput {
  organizationName: string;
  invitedByName: string | null;
  role: string;
  email: string;
  expiresAt: string;
  link: string;
}

export interface RenderedEmail {
  subject: string;
  html: string;
  text: string;
}

const ROLE_HINT: Record<string, string> = {
  admin: "Admins invite people and manage settings and departments.",
  manager: "Managers add and edit assets and locations, and issue items.",
  member: "Members receive, return and hand over their own items.",
};

export function escapeHtml(value: string): string {
  return value
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;")
    .replaceAll("'", "&#39;");
}

/** One line of plain text: no control characters (no header or line injection), collapsed spaces. */
export function plainLine(value: string, max = 200): string {
  const cleaned = Array.from(value, (ch) => isControl(ch) ? " " : ch).join("").replace(/\s+/g, " ")
    .trim();
  return cleaned.length > max ? `${cleaned.slice(0, max - 1)}…` : cleaned;
}

export function formatExpiry(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  const day = new Intl.DateTimeFormat("en-GB", { dateStyle: "long", timeZone: "UTC" }).format(date);
  const time = new Intl.DateTimeFormat("en-GB", {
    hour: "2-digit",
    minute: "2-digit",
    timeZone: "UTC",
  }).format(date);
  return `${day}, ${time} UTC`;
}

export function renderInvitationEmail(input: InvitationEmailInput): RenderedEmail {
  const org = plainLine(input.organizationName, 120);
  const inviter = input.invitedByName ? plainLine(input.invitedByName, 120) : null;
  const role = ROLE_LABEL[input.role] ?? "Member";
  const hint = ROLE_HINT[input.role] ?? ROLE_HINT.member;
  const expires = formatExpiry(input.expiresAt);
  const subject = plainLine(
    inviter
      ? `${inviter} invited you to join ${org} on Handover`
      : `You're invited to join ${org} on Handover`,
    180,
  );
  const intro = inviter
    ? `${inviter} invited you to join ${org} on Handover as ${article(role)} ${role}.`
    : `You've been invited to join ${org} on Handover as ${article(role)} ${role}.`;

  const text = [
    `Join ${org} on Handover`,
    "",
    intro,
    hint,
    "",
    "Accept the invitation:",
    input.link,
    "",
    "Handover is an Android app. The link opens the app, or shows you how to install it first.",
    "You'll choose a password and be in straight away.",
    "",
    `This invitation was sent to ${input.email} and expires on ${expires}.`,
    "If you weren't expecting it, you can ignore this email.",
  ].join("\n");

  const e = escapeHtml;
  const link = e(input.link);
  const html = `<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="color-scheme" content="light">
<title>${e(subject)}</title>
</head>
<body style="margin:0;padding:0;background:#F7F8FA;">
<div style="display:none;max-height:0;overflow:hidden;">${e(intro)}</div>
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="background:#F7F8FA;">
<tr><td align="center" style="padding:32px 16px;">
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="max-width:520px;background:#FFFFFF;border-radius:12px;border:1px solid #DFE1E6;">
<tr><td style="padding:32px 32px 8px 32px;font-family:Inter,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#172B4D;">
<p style="margin:0 0 24px 0;font-size:15px;font-weight:700;letter-spacing:0.2px;color:#3977D5;">Handover</p>
<h1 style="margin:0 0 16px 0;font-size:22px;line-height:1.3;font-weight:700;color:#172B4D;">Join ${
    e(org)
  } on Handover</h1>
<p style="margin:0 0 8px 0;font-size:15px;line-height:1.5;color:#172B4D;">${e(intro)}</p>
<p style="margin:0 0 24px 0;font-size:14px;line-height:1.5;color:#5E6C84;">${e(hint)}</p>
</td></tr>
<tr><td align="center" style="padding:0 32px 8px 32px;">
<table role="presentation" cellpadding="0" cellspacing="0" border="0" width="100%"><tr>
<td align="center" bgcolor="#3977D5" style="border-radius:8px;">
<a href="${link}" target="_blank" style="display:block;padding:16px 24px;font-family:Inter,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;font-size:17px;font-weight:700;color:#FFFFFF;text-decoration:none;border-radius:8px;">Accept invitation</a>
</td></tr></table>
</td></tr>
<tr><td style="padding:16px 32px 32px 32px;font-family:Inter,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#5E6C84;font-size:13px;line-height:1.5;">
<p style="margin:0 0 12px 0;">Handover is an Android app. The button opens the app, or shows you how to install it first. You'll choose a password and be in straight away.</p>
<p style="margin:0 0 12px 0;">Button not working? Copy this link into your phone's browser:<br><a href="${link}" style="color:#3977D5;word-break:break-all;">${link}</a></p>
<p style="margin:0;">This invitation was sent to ${e(input.email)} and expires on ${
    e(expires)
  }. If you weren't expecting it, you can ignore this email.</p>
</td></tr>
</table>
</td></tr>
</table>
</body>
</html>`;

  return { subject, html, text };
}

/** C0/C1 controls, DEL and the Unicode line/paragraph separators. */
function isControl(ch: string): boolean {
  const c = ch.codePointAt(0) ?? 0;
  return c < 0x20 || (c >= 0x7f && c < 0xa0) || c === 0x2028 || c === 0x2029;
}

function article(word: string): string {
  return /^[AEIOU]/i.test(word) ? "an" : "a";
}
