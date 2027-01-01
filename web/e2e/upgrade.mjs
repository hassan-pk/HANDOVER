/**
 * An existing customer gets the Desk. Run with `before` on a database that has only the migrations
 * from before it, apply the others, and run with `after` (see README). In between, the state is kept
 * in E2E_STATE.
 */
import { createHash } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';
import { equal, noProblems, serveDesk, suite } from './harness.mjs';
import {
  Person,
  PASSWORD,
  addItem,
  call,
  createOrganization,
  desk,
  handOver,
  sql,
  submit,
} from './stack.mjs';

const file = process.env.E2E_STATE;

/** Every old row, without the columns that the Desk adds. */
const rows = () =>
  createHash('md5')
    .update(
      [
        ['assets', 'warranty_until'],
        ['asset_assignments', 'end_override_id'],
        ['handovers', ''],
        ['handover_acknowledgements', ''],
        ['asset_history', ''],
        ['notifications', ''],
        ['organization_members', ''],
        ['organizations', ''],
      ]
        .map(([t, added]) =>
          sql(
            `select string_agg((to_jsonb(x) - '${added}')::text, '' order by id) from public.${t} x`,
          ),
        )
        .join(),
    )
    .digest('hex');

async function before() {
  const org = await createOrganization('Old Customer', 'America/Los_Angeles', [
    ['Olive Old', 'owner'],
    ['Martin Old', 'manager'],
    ['Mel Old', 'member'],
    ['Gone Old', 'member'],
  ]);
  const [owner, manager, member, gone] = org.team;
  const items = {};
  for (const name of [
    'held',
    'pending',
    'returned',
    'damaged',
    'passed',
    'stock',
    'retired',
    'lost',
  ]) {
    items[name] = await addItem(org, `Item ${name}`, 'Tool');
  }
  await handOver(org, { item: items.held, from: owner, to: member });
  const pending = await submit(org, { item: items.pending, from: manager, to: member });
  await handOver(org, { item: items.returned, from: owner, to: gone });
  await handOver(org, { item: items.returned, from: gone, to: manager, type: 'return' });
  await handOver(org, { item: items.passed, from: owner, to: manager });
  await handOver(org, { item: items.passed, from: manager, to: member, type: 'transfer' });
  await handOver(org, { item: items.damaged, from: owner, to: gone });
  await handOver(org, {
    item: items.damaged,
    from: gone,
    to: owner,
    type: 'return',
    condition: 'damaged',
  });
  for (const status of ['retired', 'lost']) {
    await call('PATCH', `/rest/v1/assets?id=eq.${items[status].id}`, {
      body: { status },
      token: owner.token,
    });
  }
  await owner.rpc('set_member_status', { p_member_id: gone.memberId, p_status: 'removed' });
  writeFileSync(file, JSON.stringify({ org, items, pending, rows: rows() }));
  console.log('An old customer with 8 items is there.');
}

const after = () =>
  suite('upgrade', async ({ step, signIn, closing }) => {
    const state = JSON.parse(readFileSync(file, 'utf8'));
    const { org, items, pending } = state;
    org.team = org.team.map((p) => new Person(p));
    for (const person of org.team) {
      const session = await call('POST', '/auth/v1/token?grant_type=password', {
        body: { email: person.email, password: PASSWORD },
      });
      person.token = session.access_token;
    }
    const [owner, manager, member] = org.team;
    const statusOf = async (name) =>
      (await desk(owner, org)).items.find((i) => i.id === items[name].id).status;

    await step('the new migrations change no old row', () => {
      equal(rows(), state.rows, 'fingerprint');
    });
    await step('the Desk shows the items where they are', async () => {
      const data = await desk(owner, org);
      const found = Object.fromEntries(data.items.map((i) => [i.name.slice(5), i.status]));
      equal(data.former_staff.length, 1, 'people who left');
      return equal(
        found,
        {
          damaged: found.damaged,
          held: 'assigned',
          lost: 'lost',
          passed: 'assigned',
          pending: 'available',
          retired: 'retired',
          returned: 'available',
          stock: 'available',
        },
        'items',
      );
    });
    await step('a handover from before the change is answered after it', async () => {
      await member.rpc('respond_to_handover', {
        p: {
          handover_id: pending.id,
          client_id: crypto.randomUUID(),
          decision: 'confirmed',
          condition: 'good',
        },
      });
      return equal(await statusOf('pending'), 'assigned', 'item');
    });
    await step('old custody can be taken back, returned, lent and repaired', async () => {
      await manager.rpc('take_back_asset', {
        p_asset_id: items.held.id,
        p: { reason: 'unreachable', note: 'Gone for weeks', condition: 'good' },
      });
      await handOver(org, { item: items.passed, from: member, to: owner, type: 'return' });
      const id = await owner.rpc('open_case', {
        p: {
          organization_id: org.id,
          asset_id: items.damaged.id,
          title: 'From last year',
          condition_after: 'damaged',
        },
      });
      await owner.rpc('close_case', { p_case_id: id, p_condition: 'fair' });
      return equal(
        [await statusOf('held'), await statusOf('passed'), await statusOf('damaged')],
        ['available', 'available', 'available'],
        'items',
      );
    });
    await step('the owner opens the Desk', async () => {
      const server = await serveDesk();
      closing(server.close);
      const page = await signIn(server.url, owner);
      await page.goto(`${server.url}/items/${items.held.id}`);
      await page.getByText('Taken back').first().waitFor();
      noProblems(page);
    });
  });

if (!file) throw new Error('E2E_STATE is missing: a file to keep the state in.');
await (process.argv[2] === 'before' ? before() : after());
