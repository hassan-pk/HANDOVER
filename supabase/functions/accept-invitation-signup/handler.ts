// accept-invitation-signup: onboarding for an invited person without an account.
// POST {token, password, full_name} (no sign-in; deployed with --no-verify-jwt). See
// docs/api/team.md#sign-up-with-an-invitation.
//
// An invitation has two tokens. The one in the invitation email exists nowhere else, so holding it
// proves ownership of the address: the account is created already confirmed (no confirmation email)
// and the invitation is accepted for it in the same request. The app then signs in with the email and
// password. The other one is the link the inviter can copy. It proves nothing about the inbox, so
// with it this function does no more than anybody can do with Supabase Auth: an ordinary sign-up,
// whose account is unusable until the person opens the confirmation email.
//
// Flow: validate input → invitation_signup_context (valid token, rate limit, existing account? from
// the inbox?) → a copied link: ordinary sign-up → 409 EMAIL_CONFIRMATION_REQUIRED (`account_created:
//   true`, `email`): versions of the app that do not know the code try to sign in and show Supabase
//   Auth's own "confirm your email address first";
// an emailed link:
//   no account: create it (Auth admin API, email_confirm) — the auth trigger creates the profile;
//   an account that was never confirmed and never signed in: set the password and confirm it (the
//     token proves the inbox, exactly like the confirmation link that never arrived);
//   any other account: 409 ACCOUNT_EXISTS with the address, so the app offers "Sign in to accept";
// → accept_invitation_for_user → 200 {status: "joined", email, organization_id}.
//
// Errors are `{error: {code, message}}`: INVITATION_INVALID (400; unknown, revoked or used tokens
// are not told apart), INVITATION_EXPIRED (410), RATE_LIMITED (429), VALIDATION_FAILED /
// WEAK_PASSWORD (400), ACCOUNT_EXISTS and EMAIL_CONFIRMATION_REQUIRED (409, with `email`), a business rule of accept_invitation
// such as PLAN_LIMIT_REACHED (409, with `account_created: true` and `email`), INTERNAL (500).
// Tokens and passwords are never logged.

import { preflight } from "../_shared/cors.ts";
import { errorResponse, json } from "../_shared/http.ts";
import { ruleCode, TOKEN_PATTERN } from "../_shared/invitations.ts";
import { errorMessage, type Logger } from "../_shared/log.ts";
import type { Db } from "../_shared/supabase.ts";

/** Same as Supabase Auth's minimum_password_length (supabase/config.toml) and the app. */
export const MIN_PASSWORD_LENGTH = 8;
/** bcrypt ignores bytes past 72. */
export const MAX_PASSWORD_BYTES = 72;
export const MAX_FULL_NAME_LENGTH = 120;

export type CreateUserResult =
  | { ok: true; id: string }
  | { ok: false; reason: "exists" | "weak_password" | "other"; message?: string };

export type SignUpResult =
  /** `confirmed`: Supabase Auth did not ask for a confirmation, which means that it is switched off. */
  | { ok: true; confirmed: boolean }
  | {
    ok: false;
    reason: "exists" | "weak_password" | "rate_limited" | "other";
    message?: string;
  };

export interface ExistingUser {
  id: string;
  confirmed: boolean;
  hasSignedIn: boolean;
}

/** The parts of the Supabase Auth admin API this function uses. */
export interface AuthAdmin {
  createUser(email: string, password: string, fullName: string): Promise<CreateUserResult>;
  getUser(id: string): Promise<ExistingUser | null>;
  /** Sets the password and confirms the address of a never-confirmed account. */
  confirmWithPassword(id: string, password: string, fullName: string): Promise<CreateUserResult>;
  /**
   * The ordinary, public sign-up: sends the confirmation email. For an address that waits for its
   * confirmation it sends the email again and leaves the account, and its password, as they are.
   */
  signUp(email: string, password: string, fullName: string): Promise<SignUpResult>;
}

export interface Deps {
  db: Db;
  auth: AuthAdmin;
  log: Logger;
}

interface SignupCheck {
  invitation_id: string;
  organization_id: string;
  email: string;
  existing_user_id: string | null;
  /** Only the token of the invitation email does. */
  proves_inbox: boolean;
}

export function validatePassword(password: unknown): string | null {
  if (typeof password !== "string") return "Enter a password.";
  if (password.length < MIN_PASSWORD_LENGTH) {
    return `Use at least ${MIN_PASSWORD_LENGTH} characters.`;
  }
  if (new TextEncoder().encode(password).length > MAX_PASSWORD_BYTES) {
    return `Use at most ${MAX_PASSWORD_BYTES} characters.`;
  }
  return null;
}

export function normalizeName(value: unknown): string | null {
  if (typeof value !== "string") return null;
  const name = value.replace(/\s+/g, " ").trim();
  return name.length >= 1 && name.length <= MAX_FULL_NAME_LENGTH ? name : null;
}

const INVALID = () => errorResponse(400, "INVITATION_INVALID", "This invitation is not valid.");

export async function handle(req: Request, deps: Deps): Promise<Response> {
  const pre = preflight(req);
  if (pre) return pre;
  if (req.method !== "POST") return errorResponse(405, "METHOD_NOT_ALLOWED", "Use POST.");

  let body: Record<string, unknown>;
  try {
    const parsed = await req.json();
    if (!parsed || typeof parsed !== "object") throw new Error("not an object");
    body = parsed as Record<string, unknown>;
  } catch {
    return errorResponse(400, "INVALID_JSON", "Body must be a JSON object.");
  }

  const token = body.token;
  if (typeof token !== "string" || !TOKEN_PATTERN.test(token)) return INVALID();
  const fullName = normalizeName(body.full_name);
  if (!fullName) {
    return errorResponse(
      400,
      "VALIDATION_FAILED",
      `Enter your name (at most ${MAX_FULL_NAME_LENGTH} characters).`,
    );
  }
  const passwordProblem = validatePassword(body.password);
  if (passwordProblem) return errorResponse(400, "WEAK_PASSWORD", passwordProblem);
  const password = body.password as string;

  // ── The invitation (and the rate limit) ──
  let check: SignupCheck;
  try {
    check = await deps.db.rpc("invitation_signup_context", { p_token: token }) as SignupCheck;
  } catch (e) {
    const code = ruleCode(e);
    if (code === "INVITATION_INVALID") return INVALID();
    if (code === "INVITATION_EXPIRED") {
      return errorResponse(410, code, "This invitation has expired.");
    }
    if (code === "RATE_LIMITED") {
      return errorResponse(429, code, "Too many attempts for this invitation. Try again later.");
    }
    deps.log("error", "invitation check failed", { error: errorMessage(e) });
    return errorResponse(500, "INTERNAL", "Something went wrong. Try again.");
  }
  const log: Logger = (level, msg, fields) =>
    deps.log(level, msg, { invitation_id: check.invitation_id, ...fields });
  const accountExists = () =>
    json({
      error: {
        code: "ACCOUNT_EXISTS",
        message: "You already have an account. Sign in to accept the invitation.",
      },
      email: check.email,
    }, 409);

  async function signUpUnconfirmed(): Promise<Response> {
    let result: SignUpResult;
    try {
      if (check.existing_user_id) {
        const existing = await deps.auth.getUser(check.existing_user_id);
        if (existing && (existing.confirmed || existing.hasSignedIn)) {
          log("info", "account exists");
          return accountExists();
        }
      }
      // Never the admin API here: whoever holds a copied link may not touch an existing account.
      result = await deps.auth.signUp(check.email, password, fullName as string);
    } catch (e) {
      log("error", "sign-up failed", { error: errorMessage(e) });
      return errorResponse(500, "INTERNAL", "Could not create your account. Try again.");
    }
    if (!result.ok) {
      if (result.reason === "exists") return accountExists();
      if (result.reason === "weak_password") {
        return errorResponse(400, "WEAK_PASSWORD", result.message || "Choose a stronger password.");
      }
      if (result.reason === "rate_limited") {
        return errorResponse(429, "RATE_LIMITED", "Too many attempts. Try again in a minute.");
      }
      log("error", "sign-up failed", { error: result.message ?? "unknown" });
      return errorResponse(500, "INTERNAL", "Could not create your account. Try again.");
    }
    if (result.confirmed) {
      log("error", "Supabase Auth does not confirm email addresses; turn it on");
    }
    log("info", "signed up with a copied link, waiting for the email confirmation");
    return json({
      error: {
        code: "EMAIL_CONFIRMATION_REQUIRED",
        message: "Confirm your email address first. Open the link we sent you, then sign in.",
      },
      account_created: true,
      email: check.email,
    }, 409);
  }

  // ── A link that was not delivered to the inbox ──
  // Compared with true: an answer without the field must not count as proof.
  if (check.proves_inbox !== true) return await signUpUnconfirmed();

  // ── The account ──
  let created: CreateUserResult;
  try {
    if (check.existing_user_id) {
      const existing = await deps.auth.getUser(check.existing_user_id);
      if (existing && (existing.confirmed || existing.hasSignedIn)) {
        log("info", "account exists");
        return accountExists();
      }
      // Never confirmed (e.g. the confirmation email never arrived): the token proves the inbox.
      created = existing
        ? await deps.auth.confirmWithPassword(existing.id, password, fullName)
        : await deps.auth.createUser(check.email, password, fullName);
    } else {
      created = await deps.auth.createUser(check.email, password, fullName);
    }
  } catch (e) {
    log("error", "creating the account failed", { error: errorMessage(e) });
    return errorResponse(500, "INTERNAL", "Could not create your account. Try again.");
  }
  if (!created.ok) {
    if (created.reason === "exists") {
      log("info", "account created concurrently");
      return accountExists();
    }
    if (created.reason === "weak_password") {
      return errorResponse(400, "WEAK_PASSWORD", created.message || "Choose a stronger password.");
    }
    log("error", "creating the account failed", { error: created.message ?? "unknown" });
    return errorResponse(500, "INTERNAL", "Could not create your account. Try again.");
  }
  const userId = created.id;

  // ── Join ──
  try {
    await deps.db.rpc("accept_invitation_for_user", { p_token: token, p_user_id: userId });
  } catch (e) {
    const code = ruleCode(e);
    if (code !== "ALREADY_MEMBER") {
      log(code ? "warn" : "error", "accepting the invitation failed", {
        code,
        error: code ? undefined : errorMessage(e),
      });
      // The account exists now: the app signs in and retries joining from there.
      return json({
        error: {
          code: code ?? "INTERNAL",
          message: "Your account was created, but joining failed.",
        },
        account_created: true,
        email: check.email,
      }, code ? 409 : 500);
    }
  }
  log("info", "joined by invitation", { organization_id: check.organization_id });
  return json({ status: "joined", email: check.email, organization_id: check.organization_id });
}
