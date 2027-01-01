/**
 * GuestApi: what someone without an account does behind a signing link.
 *
 * It calls PostgREST directly instead of loading supabase-js. The page is opened on a phone, often
 * with a weak signal, and two requests do not need the session, storage and realtime code.
 */
import { AppError } from '../lib/errors';
import { toPayload } from '../lib/decode';
import { supabaseConfig, type SupabaseConfig } from '../lib/env';
import type { GuestApi } from './api';
import { guestView } from './decoders';
import type { GuestView } from './types';

const TIMEOUT_MS = 20_000;
/** Opaque, URL-safe. Anything else is a broken link and is not worth a request. */
const TOKEN_RE = /^[A-Za-z0-9_.-]{16,4096}$/;

/** The token of `/s/<token>`, or null. Mail programs like to add a slash or a full stop. */
export function guestToken(pathname: string): string | null {
  const token = /^\/s\/([^/]+)\/?$/.exec(pathname)?.[1]?.replace(/[.,]+$/, '');
  return token && TOKEN_RE.test(token) ? token : null;
}

export function createGuestApi(config: SupabaseConfig): GuestApi {
  async function call(name: string, args: Record<string, unknown>): Promise<unknown> {
    if (!config.ok) throw new AppError({ message: 'This site isn’t connected to Handover yet.' });
    let response: Response;
    try {
      response = await fetch(`${config.url}/rest/v1/rpc/${name}`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          apikey: config.anonKey,
          Authorization: `Bearer ${config.anonKey}`,
        },
        body: JSON.stringify(args),
        signal: AbortSignal.timeout(TIMEOUT_MS),
      });
    } catch {
      // Offline, a blocked request and a timeout look the same to the person: try again.
      throw new AppError(new TypeError('Failed to fetch'));
    }
    const body: unknown = await response.json().catch(() => null);
    if (response.ok) return body;
    throw new AppError(
      typeof body === 'object' && body !== null && 'code' in body
        ? body
        : { message: `Handover answered with an error (${response.status}).` },
    );
  }

  return {
    async view(token) {
      return guestView(await call('loan_link_view', { p_token: token }), '');
    },
    async sign(token, details) {
      await call('sign_loan_link', { p_token: token, p: toPayload(details) });
    },
  };
}

// ── Demo ────────────────────────────────────────────────────────────────────

const PREFIX = 'demo.';

const DEMO_LOAN: GuestView = {
  kind: 'out',
  organizationName: 'Nordbau GmbH',
  itemName: 'Hilti TE 30',
  itemTag: 'TL-0007',
  category: 'Power tool',
  condition: 'good',
  lenderName: 'Daniel Meyer',
  borrowerName: 'Petra Klein',
  dueOn: '2027-01-08',
  signedAt: null,
};

/**
 * A demo link carries what it shows, so it also works in a new tab, where the Desk's in-memory
 * data does not exist.
 */
export function encodeDemoToken(view: GuestView): string {
  const bytes = new TextEncoder().encode(JSON.stringify(view));
  const base64 = btoa(String.fromCharCode(...bytes));
  return PREFIX + base64.replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function decodeDemoToken(token: string): GuestView | null {
  if (!token.startsWith(PREFIX)) return null;
  try {
    const base64 = token.slice(PREFIX.length).replace(/-/g, '+').replace(/_/g, '/');
    const bytes = Uint8Array.from(atob(base64), (c) => c.charCodeAt(0));
    return JSON.parse(new TextDecoder().decode(bytes)) as GuestView;
  } catch {
    return null;
  }
}

function rule(code: string): AppError {
  return new AppError({ code: 'P0001', message: code });
}

/**
 * Sample links for VITE_DEMO, one per state of the page: `demo-loan-to-sign`, `demo-return-to-sign`,
 * `demo-already-signed`, `demo-link-expired`, `demo-link-was-used`, `demo-link-invalid`,
 * `demo-not-reachable` and `demo-fails-at-first` (signing works the second time).
 */
export function createDemoGuestApi(): GuestApi {
  const signed = new Map<string, string>();
  let failures = 0;
  const views: Record<string, () => GuestView> = {
    'demo-loan-to-sign': () => DEMO_LOAN,
    'demo-fails-at-first': () => DEMO_LOAN,
    'demo-return-to-sign': () => ({ ...DEMO_LOAN, kind: 'back', lenderName: 'Sara Haddad' }),
    'demo-already-signed': () => ({ ...DEMO_LOAN, signedAt: '2027-01-04T08:12:00Z' }),
    'demo-link-expired': () => {
      throw rule('LINK_EXPIRED');
    },
    'demo-link-was-used': () => {
      throw rule('LINK_USED');
    },
    'demo-not-reachable': () => {
      throw new AppError(new TypeError('Failed to fetch'));
    },
  };
  return {
    view: (token) =>
      new Promise((resolve) => setTimeout(resolve, 250)).then(() => {
        const view = decodeDemoToken(token) ?? views[token]?.();
        if (!view) throw rule('LINK_INVALID');
        return { ...view, signedAt: signed.get(token) ?? view.signedAt };
      }),
    sign: (token) =>
      new Promise((resolve) => setTimeout(resolve, 600)).then(() => {
        if (token === 'demo-fails-at-first' && failures++ === 0) {
          throw new AppError(new TypeError('Failed to fetch'));
        }
        signed.set(token, new Date().toISOString());
      }),
  };
}

export const isDemo = import.meta.env.VITE_DEMO === '1';

export const guestApi: GuestApi = isDemo ? createDemoGuestApi() : createGuestApi(supabaseConfig);
