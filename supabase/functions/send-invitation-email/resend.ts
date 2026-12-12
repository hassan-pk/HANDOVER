// Sending through the Resend HTTP API (https://resend.com/docs/api-reference/emails/send-email).
// Supabase Edge Functions cannot open SMTP ports, so HTTP is the only option.

export const RESEND_ENDPOINT = "https://api.resend.com/emails";

export interface OutgoingEmail {
  from: string;
  to: string;
  subject: string;
  html: string;
  text: string;
}

export type SendResult = { ok: true; id: string | null } | { ok: false; code: string };

/**
 * Sends one email. Never throws; the error `code` is safe to store (no provider message, no
 * address): RESEND_HTTP_<status>, RESEND_TIMEOUT or RESEND_NETWORK.
 */
export async function sendWithResend(
  fetchFn: typeof fetch,
  apiKey: string,
  email: OutgoingEmail,
  idempotencyKey: string,
  timeoutMs = 10_000,
): Promise<SendResult> {
  let response: Response;
  try {
    response = await fetchFn(RESEND_ENDPOINT, {
      method: "POST",
      headers: {
        "Authorization": `Bearer ${apiKey}`,
        "Content-Type": "application/json",
        "Idempotency-Key": idempotencyKey,
        "User-Agent": "handover-edge-functions",
      },
      body: JSON.stringify({
        from: email.from,
        to: [email.to],
        subject: email.subject,
        html: email.html,
        text: email.text,
        tags: [{ name: "category", value: "invitation" }],
      }),
      signal: AbortSignal.timeout(timeoutMs),
    });
  } catch (e) {
    const name = (e as { name?: string }).name;
    return {
      ok: false,
      code: name === "TimeoutError" || name === "AbortError" ? "RESEND_TIMEOUT" : "RESEND_NETWORK",
    };
  }
  let body: unknown = null;
  try {
    body = await response.json();
  } catch {
    // An empty or non-JSON body; the status decides.
  }
  if (!response.ok) return { ok: false, code: `RESEND_HTTP_${response.status}` };
  const id = body && typeof body === "object" && typeof (body as { id?: unknown }).id === "string"
    ? (body as { id: string }).id
    : null;
  return { ok: true, id };
}
