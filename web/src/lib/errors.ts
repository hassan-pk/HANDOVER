import { PLAN_CHANGE_TEXT } from './contact';

/**
 * Turns Supabase / PostgREST / Auth / network failures into messages a person can act on.
 *
 * Server business rules raise SQLSTATE P0001 with a machine-readable code in `message` and a
 * human explanation in `details` (docs/api/assets.md §Errors). The code decides the headline;
 * the server's detail is kept as the explanation because it carries specifics (the plan limit,
 * the clashing tag, …).
 */

export type FriendlyError = {
  /** Short headline, safe to show as-is. */
  title: string;
  /** Optional longer explanation. */
  description?: string;
  /** Business-rule code (P0001 message) or SQLSTATE, for tests and logging. */
  code?: string;
};

export const RULE_MESSAGES: Record<string, string> = {
  NOT_AUTHORIZED: 'You don’t have permission to do that.',
  VALIDATION_FAILED: 'Some details need fixing.',
  PLAN_LIMIT_REACHED: 'Your plan’s limit has been reached.',
  ASSET_NOT_FOUND: 'Item not found.',
  ASSET_TAG_TAKEN: 'That tag is already in use.',
  ASSET_STATUS_MANAGED: '“Assigned” is set by handovers only.',
  ASSET_ASSIGNED: 'Assigned items can’t be archived.',
  ALREADY_MEMBER: 'This person is already a member.',
  INVITATION_INVALID: 'This invitation is no longer valid.',
  INVITATION_EXPIRED: 'This invitation has expired.',
  INVITATION_EMAIL_MISMATCH: 'This invitation was sent to a different email address.',
  APPEND_ONLY: 'Records can’t be changed once written.',
  PLAN_FEATURE_UNAVAILABLE: 'This feature isn’t included in your plan.',
  HANDOVER_NOT_PENDING: 'This handover is no longer pending.',
  HANDOVER_EXPIRED: 'This handover has expired.',
  NOT_HANDOVER_PARTY: 'You’re not a party to this handover.',
  ASSET_NOT_AVAILABLE: 'This item isn’t available.',
  ASSET_HAS_PENDING_HANDOVER: 'This item already has a pending handover.',
  SENDER_NOT_HOLDER: 'The sender no longer holds this item.',
  MEMBER_HOLDS_ASSETS: 'This person still holds items.',
  OWNER_MUST_TRANSFER: 'Transfer ownership first.',
  ACCOUNT_DELETED: 'This account has been deleted.',
  RATE_LIMITED: 'Please wait a moment and try again.',
  LOAN_CONFLICT: 'This item is already taken for some of these days.',
  LOAN_STATE: 'This loan has moved on in the meantime.',
  LOAN_NEEDS_HANDOVER: 'This step happens in the Handover app.',
  CONTACT_HOLDS_ITEMS: 'This person still has an item.',
  SIGNATURE_REQUIRED: 'A signature is needed.',
  LINK_INVALID: 'This link doesn’t work.',
  LINK_EXPIRED: 'This link has expired.',
  LINK_USED: 'This link has already been used.',
};

const RULE_FALLBACK_DETAIL: Record<string, string> = {
  NOT_AUTHORIZED: 'Ask an owner or admin of your organization if you need access.',
  PLAN_LIMIT_REACHED: `Archive something you no longer track. ${PLAN_CHANGE_TEXT}`,
  ASSET_STATUS_MANAGED: 'Hand the item over or take it back in the Handover app instead.',
  ASSET_ASSIGNED: 'Record the return in the Handover app first, then archive it.',
  PLAN_FEATURE_UNAVAILABLE: `It needs a bigger plan. ${PLAN_CHANGE_TEXT}`,
  HANDOVER_NOT_PENDING:
    'Someone responded to it, cancelled it or it expired. Reload to see its status.',
  MEMBER_HOLDS_ASSETS: 'Record the return or transfer of their items in the Handover app first.',
  OWNER_MUST_TRANSFER: 'Make someone else the owner on the Team page first.',
  LOAN_CONFLICT: 'Choose other days or another item.',
  LOAN_STATE:
    'Someone else changed it, or that step isn’t possible any more. Reload to see where it stands.',
  LOAN_NEEDS_HANDOVER:
    'A loan to a colleague starts and ends when both confirm the handover in the app.',
  CONTACT_HOLDS_ITEMS: 'Record the return of what they have first.',
  SIGNATURE_REQUIRED: 'Sign in the field, or type your name.',
  LINK_INVALID: 'Check that you opened the whole link, or ask for a new one.',
  LINK_EXPIRED: 'Signing links work for 14 days. Ask for a new one.',
  LINK_USED: 'Each link can be signed once. Ask for a new one if something has to change.',
};

const SQLSTATE_MESSAGES: Record<string, FriendlyError> = {
  '42501': {
    title: 'You don’t have permission to do that.',
    description: 'Your role in this organization doesn’t allow this change.',
  },
  '23505': {
    title: 'That name is already taken.',
    description: 'Choose a different name — names must be unique in your organization.',
  },
  '23514': {
    title: 'Some details need fixing.',
    description: 'One of the values is outside the allowed range or format.',
  },
  PGRST116: {
    title: 'Not found.',
    description: 'It may have been removed or you may not have access.',
  },
  PGRST301: { title: 'Your session has expired.', description: 'Sign in again to continue.' },
  PGRST303: { title: 'Your session has expired.', description: 'Sign in again to continue.' },
};

/** Codes the web app raises itself. */
const CLIENT_MESSAGES: Record<string, FriendlyError> = {
  BAD_RESPONSE: {
    title: 'This page doesn’t understand the server’s answer.',
    description: 'Reload the page to get its newest version. If it happens again, tell us.',
  },
};

const AUTH_MESSAGES: Record<string, FriendlyError> = {
  invalid_credentials: {
    title: 'Incorrect email or password.',
    description: 'Check both and try again, or reset your password.',
  },
  email_not_confirmed: {
    title: 'Confirm your email first.',
    description: 'Open the confirmation link we sent when you signed up, then sign in.',
  },
  over_request_rate_limit: {
    title: 'Too many attempts.',
    description: 'Wait a minute and try again.',
  },
  over_email_send_rate_limit: {
    title: 'Too many emails sent.',
    description: 'Wait a few minutes before requesting another email.',
  },
  user_banned: { title: 'This account is disabled.' },
  weak_password: {
    title: 'Choose a stronger password.',
    description: 'Use at least 8 characters with a mix of letters and numbers.',
  },
  same_password: { title: 'Choose a password you haven’t used before.' },
  session_not_found: { title: 'Your session has expired.', description: 'Sign in again.' },
};

type ErrorLike = {
  code?: unknown;
  message?: unknown;
  details?: unknown;
  name?: unknown;
  status?: unknown;
};

function str(value: unknown): string | undefined {
  return typeof value === 'string' && value.trim() !== '' ? value : undefined;
}

export function toFriendlyError(error: unknown): FriendlyError {
  if (error == null) return { title: 'Something went wrong.' };

  if (typeof error === 'string') return { title: error };

  const e = error as ErrorLike;
  const code = str(e.code);
  const message = str(e.message);
  const details = str(e.details);
  const name = str(e.name);

  // Business rule raised by an RPC or trigger.
  if (code === 'P0001' && message) {
    const title = RULE_MESSAGES[message];
    if (title) {
      return { title, description: details ?? RULE_FALLBACK_DETAIL[message], code: message };
    }
    return { title: details ?? 'The server refused this change.', code: message };
  }

  // Supabase Auth errors carry a machine-readable `code`.
  if (name?.startsWith('Auth') || (code && code in AUTH_MESSAGES)) {
    const known = code ? AUTH_MESSAGES[code] : undefined;
    if (known) return { ...known, code };
    if (message === 'Invalid login credentials') {
      return {
        ...(AUTH_MESSAGES.invalid_credentials as FriendlyError),
        code: 'invalid_credentials',
      };
    }
    if (name === 'AuthRetryableFetchError') return networkError();
    return { title: message ?? 'Sign-in failed.', code };
  }

  if (code && code in SQLSTATE_MESSAGES) {
    return { ...(SQLSTATE_MESSAGES[code] as FriendlyError), code };
  }

  if (code && code in CLIENT_MESSAGES) {
    return { ...(CLIENT_MESSAGES[code] as FriendlyError), code };
  }

  if (isNetworkError(error)) return networkError();

  if (message) return { title: 'Something went wrong.', description: message, code };
  return { title: 'Something went wrong.', code };
}

export function isNetworkError(error: unknown): boolean {
  if (!(error instanceof Error) && typeof error !== 'object') return false;
  const message = str((error as ErrorLike).message) ?? '';
  return (
    (error instanceof TypeError && /fetch|network|load failed/i.test(message)) ||
    /Failed to fetch|NetworkError|Network request failed/i.test(message)
  );
}

function networkError(): FriendlyError {
  return {
    title: 'Can’t reach Handover.',
    description: 'Check your internet connection and try again.',
    code: 'NETWORK',
  };
}

/** Thrown by data helpers so components can rely on Error instances. */
export class AppError extends Error {
  readonly friendly: FriendlyError;

  constructor(cause: unknown) {
    const friendly = toFriendlyError(cause);
    super(friendly.title, { cause });
    this.name = 'AppError';
    this.friendly = friendly;
  }
}

/** Unwraps a Supabase `{ data, error }` response that must carry data, throwing an AppError on failure. */
export function unwrap<R extends { data: unknown; error: unknown }>(
  result: R,
): NonNullable<R['data']> {
  if (result.error) throw new AppError(result.error);
  if (result.data === null) throw new AppError({ message: 'The server returned no data.' });
  return result.data as NonNullable<R['data']>;
}

/** Like unwrap, for `.maybeSingle()` where "no row" is a valid answer. */
export function unwrapMaybe<R extends { data: unknown; error: unknown }>(
  result: R,
): NonNullable<R['data']> | null {
  if (result.error) throw new AppError(result.error);
  return result.data ?? null;
}

export function friendly(error: unknown): FriendlyError {
  return error instanceof AppError ? error.friendly : toFriendlyError(error);
}
