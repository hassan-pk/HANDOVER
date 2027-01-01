/** The early access request: what is asked, how it is checked, and what the answers mean. */
export const things = [
  'Laptops and phones',
  'Tools',
  'Keys and cards',
  'Cameras',
  'Something else',
] as const;
/** `value` is what the database accepts (early_access_requests.team_size). */
export const teamSizes = [
  { value: '1-3', text: '1 to 3' },
  { value: '4-10', text: '4 to 10' },
  { value: '11-250', text: '11 to 250' },
  { value: '250+', text: 'More' },
] as const;
export const maxLength = { name: 120, email: 254, company: 160 } as const;

export type Answers = {
  name: string;
  email: string;
  company: string;
  handsOver: string[];
  teamSize: string;
  /** People never see this field. A program that fills in every field gives itself away. */
  website: string;
};
export type Field = 'name' | 'email' | 'company' | 'handsOver' | 'teamSize';
export type Problems = Partial<Record<Field, string>>;

export function check(a: Answers): Problems {
  const p: Problems = {};
  const email = a.email.trim();
  if (!a.name.trim()) p.name = 'Please enter your name.';
  if (!email) p.email = 'Please enter your work email.';
  else if (!/^[^@\s]+@[^@\s]+\.[^@\s.]{2,}$/.test(email))
    p.email = 'This address looks incomplete. Example: you@company.com';
  if (!a.company.trim()) p.company = 'Please enter your company.';
  if (a.handsOver.length === 0) p.handsOver = 'Pick at least one.';
  if (!a.teamSize) p.teamSize = 'Pick one.';
  return p;
}

export type SendResult = { ok: true } | { ok: false; message: string };

type Reply = { ok?: unknown; message?: unknown; details?: unknown };

const failed = 'Your answers are still here.';

export async function send(
  api: { url: string; key: string },
  a: Answers,
  fetcher: typeof fetch = fetch,
): Promise<SendResult> {
  let response: Response;
  try {
    response = await fetcher(api.url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', apikey: api.key },
      body: JSON.stringify({
        p: {
          name: a.name.trim(),
          email: a.email.trim(),
          company: a.company.trim(),
          hands_over: a.handsOver,
          team_size: a.teamSize,
          website: a.website,
        },
      }),
      signal: AbortSignal.timeout(15_000),
    });
  } catch {
    return {
      ok: false,
      message: `We could not reach the server. Check your connection and try again. ${failed}`,
    };
  }
  const body = (await response.json().catch(() => null)) as Reply | null;
  if (response.ok && body?.ok === true) return { ok: true };
  if (body?.message === 'RATE_LIMITED' || response.status === 429) {
    return { ok: false, message: `Too many requests right now. Try again later. ${failed}` };
  }
  if (body?.message === 'VALIDATION_FAILED') {
    // The details are written for people: "Please enter your work email."
    const reason = typeof body.details === 'string' ? body.details : 'Please check your answers.';
    return { ok: false, message: `That was not accepted. ${reason}` };
  }
  return { ok: false, message: `Something went wrong on our side. Please try again. ${failed}` };
}
