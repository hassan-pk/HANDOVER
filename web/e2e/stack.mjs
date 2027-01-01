/**
 * Talks to a LOCAL Supabase stack only: accounts through the Auth admin API, everything else through
 * the RPCs as the signed-in person, so what the scripts start from has passed every rule.
 */
import { execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';

function need(name) {
  const value = process.env[name];
  if (!value) throw new Error(`${name} is missing. See web/e2e/README.md.`);
  return value;
}

export const API_URL = need('API_URL').replace(/\/+$/, '');
export const ANON_KEY = need('ANON_KEY');
const SERVICE_ROLE_KEY = need('SERVICE_ROLE_KEY');
const DB_URL = need('DB_URL');
for (const url of [API_URL, DB_URL]) {
  if (!['127.0.0.1', 'localhost'].includes(new URL(url).hostname)) {
    throw new Error('These scripts create and change data. They only run against a local stack.');
  }
}

export const PASSWORD = 'E2ePassw0rd2026';

/** SQL as the database owner, for what nobody can do through the API, such as moving a record in time. */
export function sql(query) {
  return execFileSync('psql', [DB_URL, '-AtqX', '-v', 'ON_ERROR_STOP=1', '-c', query], {
    encoding: 'utf8',
  }).trim();
}

export class ApiError extends Error {
  constructor(status, body) {
    super(body?.message ?? JSON.stringify(body));
    this.status = status;
    this.body = body;
  }
}

export async function call(method, path, { body, token, key = ANON_KEY, headers = {} } = {}) {
  const response = await fetch(API_URL + path, {
    method,
    headers: {
      apikey: key,
      Authorization: `Bearer ${token ?? key}`,
      'Content-Type': 'application/json',
      ...headers,
    },
    ...(body === undefined ? {} : { body: JSON.stringify(body) }),
  });
  const text = await response.text();
  let answer = text;
  try {
    answer = text ? JSON.parse(text) : null;
  } catch {
    // Not JSON: the text says what it is.
  }
  if (!response.ok) throw new ApiError(response.status, answer);
  return answer;
}

/** Someone who is signed in. `rpc` and `get` act as them, under RLS. */
export class Person {
  constructor(details) {
    Object.assign(this, details);
  }
  rpc(name, args = {}) {
    return call('POST', `/rest/v1/rpc/${name}`, { body: args, token: this.token });
  }
  get(path) {
    return call('GET', `/rest/v1/${path}`, { token: this.token });
  }
}

export const visitor = new Person({ name: 'Visitor', token: undefined });

const run = Date.now().toString(36);
let count = 0;

export async function createPerson(name) {
  count += 1;
  const email = `${name.toLowerCase().replace(/[^a-z]+/g, '.')}.${run}${count}@example.com`;
  const user = await call('POST', '/auth/v1/admin/users', {
    key: SERVICE_ROLE_KEY,
    body: { email, password: PASSWORD, email_confirm: true, user_metadata: { full_name: name } },
  });
  const session = await call('POST', '/auth/v1/token?grant_type=password', {
    body: { email, password: PASSWORD },
  });
  return new Person({ name, email, userId: user.id, token: session.access_token });
}

/** An organization with people in it. `people` are [name, role]; the first one owns it. */
export async function createOrganization(name, timeZone, people) {
  const [[ownerName], ...others] = people;
  const owner = await createPerson(ownerName);
  const { organization_id: id } = await owner.rpc('create_organization', {
    p_name: name,
    p_timezone: timeZone,
    p_department_names: ['IT', 'Workshop'],
  });
  // As sales would do: the free plan stops at three people.
  sql(
    `update public.subscriptions set tier = 'business', provider = 'manual', status = 'active' where organization_id = '${id}'`,
  );
  const team = [owner];
  for (const [other, role] of others) {
    const person = await createPerson(other);
    const { token } = await owner.rpc('create_invitation', {
      p_organization_id: id,
      p_email: person.email,
      p_role: role,
    });
    await person.rpc('accept_invitation', { p_token: token });
    team.push(person);
  }
  for (const person of team) {
    const [member] = await person.get(
      `organization_members?organization_id=eq.${id}&user_id=eq.${person.userId}&select=id`,
    );
    person.memberId = member.id;
  }
  return { id, name, timeZone, team };
}

export function addItem(org, name, category, more = {}) {
  return org.team[0].rpc('create_asset', {
    p: { client_id: randomUUID(), organization_id: org.id, name, category, ...more },
  });
}

/** What the app does first: hand over, and wait for an answer. */
export function submit(org, { item, from, to, type = 'issue', condition = 'good' }) {
  return from.rpc('submit_handover', {
    p: {
      client_id: randomUUID(),
      organization_id: org.id,
      type,
      asset_id: item.id,
      sender_member_id: from.memberId,
      receiver_member_id: to.memberId,
      sender_ack: { client_id: randomUUID(), condition },
    },
  });
}

/** The whole handover: one person gives, the other confirms. */
export async function handOver(org, details) {
  const handover = await submit(org, details);
  await details.to.rpc('respond_to_handover', {
    p: {
      handover_id: handover.id,
      client_id: randomUUID(),
      decision: 'confirmed',
      condition: details.condition ?? 'good',
      notes: null,
    },
  });
  return handover;
}

export const desk = (person, org) => person.rpc('desk_data', { p_organization_id: org.id });

/** Today, and days from it, where the organization is. */
export function dayIn(timeZone, offset = 0) {
  const today = new Intl.DateTimeFormat('en-CA', { timeZone }).format(new Date());
  return new Date(Date.parse(`${today}T00:00:00Z`) + offset * 86_400_000)
    .toISOString()
    .slice(0, 10);
}
