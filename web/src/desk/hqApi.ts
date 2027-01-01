/** HqApi: the owner console. The server answers only to rows in `platform_admins`. */
import { flag } from '../lib/decode';
import type { HqApi } from './api';
import { hqData } from './decoders';
import { callRpc } from './supabaseApi';
import type { EarlyAccessRequest, HqAccount, HqData } from './types';

export const supabaseHqApi: HqApi = {
  async isAdmin() {
    return flag(await callRpc('is_platform_admin', {}), 'is_platform_admin');
  },
  async load() {
    return hqData(await callRpc('hq_data', {}), '');
  },
  async setRequestStatus(id, status) {
    await callRpc('set_early_access_status', { p_id: id, p_status: status });
  },
};

// ── Demo: the sample accounts of the approved design ────────────────────────

export const HQ_DEMO_NOW = Date.parse('2027-01-04T09:00:00+01:00');

const daysAgo = (days: number) => new Date(HQ_DEMO_NOW - days * 86_400_000).toISOString();

function account(
  name: string,
  plan: HqAccount['plan'],
  members: number,
  items: number,
  handovers: number,
  handovers30d: number,
  quietDays: number,
  paymentProblem = false,
): HqAccount {
  const free = plan === 'free';
  return {
    organizationId: name.toLowerCase().replace(/\W+/g, '-'),
    name,
    plan,
    createdAt: daysAgo(free ? Math.max(quietDays, 12) : 120),
    members,
    memberLimit: free ? 3 : 10,
    items,
    itemLimit: free ? 25 : 250,
    handovers,
    handovers30d,
    paymentProblem,
    lastActivityAt: daysAgo(quietDays),
  };
}

function request(
  name: string,
  company: string,
  handsOver: string[],
  teamSize: EarlyAccessRequest['teamSize'],
  days: number,
): EarlyAccessRequest {
  const email = `${name.toLowerCase().replace(/\W+/g, '.')}@example.com`;
  return {
    id: email,
    name,
    email,
    company,
    handsOver,
    teamSize,
    status: 'new',
    createdAt: daysAgo(days),
  };
}

export function demoHqData(): HqData {
  return {
    accounts: [
      account('Berger Haustechnik', 'free', 3, 0, 0, 0, 9),
      account('Studio Aalto', 'free', 2, 4, 0, 0, 6),
      account('Werkhof Pankow', 'free', 1, 0, 0, 0, 5),
      account('Kita Sonnenhof', 'free', 3, 23, 14, 11, 0),
      account('Rahn IT Service', 'pro', 7, 131, 96, 38, 0, true),
      account('Filmhaus Lutz', 'pro', 9, 204, 180, 57, 0),
      account('Nordbau GmbH', 'pro', 6, 48, 61, 19, 0),
    ],
    requests: [
      request('Hanna Ritter', 'Hofladen Ritter', ['Farm shop equipment'], '11-250', 1),
      request('Jan Vogt', 'Lichtblick Events', ['Event equipment'], '4-10', 2),
      request('Dr. Ute Sommer', 'Praxis am Park', ['Medical equipment'], '11-250', 3),
    ],
  };
}

export function createDemoHqApi(): HqApi {
  const data = demoHqData();
  return {
    isAdmin: () => Promise.resolve(true),
    load: () => Promise.resolve(structuredClone(data)),
    setRequestStatus: (id, status) => {
      const found = data.requests.find((r) => r.id === id);
      if (found) found.status = status;
      return Promise.resolve();
    },
  };
}

export const isDemo = import.meta.env.VITE_DEMO === '1';

export const hqApi: HqApi = isDemo ? createDemoHqApi() : supabaseHqApi;
