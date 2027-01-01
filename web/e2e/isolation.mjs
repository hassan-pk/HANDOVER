/**
 * Another organization, a plain member and a visitor try every function and every table with real ids.
 * What they may call is read from the database itself, so a function added later is tried as well.
 */
import { randomUUID } from 'node:crypto';
import { suite } from './harness.mjs';
import { addItem, call, createOrganization, dayIn, desk, sql, visitor } from './stack.mjs';

const ZONE = 'Europe/Berlin';
const SECRET = 'Geheimnis';
const PNG =
  'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==';

await suite('isolation', async ({ step }) => {
  const a = await createOrganization(`${SECRET} GmbH`, ZONE, [
    [`Olga ${SECRET}`, 'owner'],
    [`Mara ${SECRET}`, 'manager'],
    [`Max ${SECRET}`, 'member'],
    [`Mia ${SECRET}`, 'member'],
  ]);
  const b = await createOrganization('Other Ltd', ZONE, [
    ['Otto Other', 'owner'],
    ['Mona Other', 'member'],
  ]);
  const [owner, , member, member2] = a.team;
  const org = { organization_id: a.id };
  const today = dayIn(ZONE);

  // One of everything in the first organization.
  const item = await addItem(a, `Drill ${SECRET}`, 'Tool', { serial_number: `SN-${SECRET}` });
  const held = await addItem(a, `Laptop ${SECRET}`, 'Laptop');
  const company = await owner.rpc('save_company', {
    p: { ...org, name: `Firma ${SECRET}`, kind: 'contractor' },
  });
  const contact = await owner.rpc('save_contact', {
    p: { ...org, name: `Petra ${SECRET}`, company_id: company, email: 'p@secret.example' },
  });
  await owner.rpc('add_contact_entry', {
    p: { ...org, contact_id: contact, kind: 'note', title: `Note ${SECRET}` },
  });
  const book = (asset, who, day) =>
    owner.rpc('ask_for_loan', {
      p: { ...org, asset_id: asset.id, ...who, starts_on: day, due_on: day, book: true },
    });
  const loan = await book(item, { contact_id: contact }, today);
  const later = await book(item, { contact_id: contact }, dayIn(ZONE, 5));
  const { token } = await owner.rpc('create_loan_link', { p_loan_id: loan, p_kind: 'out' });
  await visitor.rpc('sign_loan_link', {
    p_token: token,
    p: { name: `Petra ${SECRET}`, signature: PNG, condition: 'good' },
  });
  await owner.rpc('create_loan_link', { p_loan_id: later, p_kind: 'out' });
  await book(held, { member_id: member2.memberId }, dayIn(ZONE, 9));
  const journey = await owner.rpc('save_journey', {
    p: { ...org, kind: 'joiner', person_name: `Nina ${SECRET}`, on_date: today },
  });
  const kit = await owner.rpc('save_journey_item', {
    p: { journey_id: journey, label: `Phone ${SECRET}`, asset_id: null },
  });
  const problem = await owner.rpc('open_case', {
    p: { ...org, asset_id: held.id, title: `Broken ${SECRET}` },
  });
  const handover = await owner.rpc('submit_handover', {
    p: {
      ...org,
      client_id: randomUUID(),
      type: 'issue',
      asset_id: held.id,
      sender_member_id: owner.memberId,
      receiver_member_id: member.memberId,
      sender_ack: { client_id: randomUUID(), condition: 'good' },
    },
  });
  const ids = { a: a.id, item: item.id, company, contact, loan, journey, kit, problem };
  const before = () =>
    sql(
      `select md5(string_agg(t, '|' order by t)) from (${[
        'companies',
        'contacts',
        'contact_entries',
        'loans',
        'loan_links',
        'loan_signatures',
        'journeys',
        'journey_items',
        'custody_overrides',
        'asset_cases',
        'assets',
        'asset_assignments',
        'handovers',
        'organization_members',
        'organization_invitations',
        'departments',
        'locations',
      ]
        .map((t) => `select x::text t from public.${t} x where organization_id = '${a.id}'`)
        .join(' union all ')}) y`,
    );
  const fingerprint = before();

  const people = [
    ['owner of another organization', b.team[0]],
    ['member of another organization', b.team[1]],
    ['visitor', visitor],
  ];

  /** Arguments that would work for the owner, by name and type. */
  const payload = {
    ...org,
    id: undefined,
    client_id: randomUUID(),
    asset_id: item.id,
    company_id: company,
    member_id: member.memberId,
    journey_id: journey,
    handover_id: handover.id,
    name: 'Mallory',
    person_name: 'Mallory',
    title: 'Mallory',
    label: 'Mallory',
    kind: 'contractor',
    category: 'Tool',
    type: 'issue',
    starts_on: today,
    due_on: today,
    on_date: today,
    decision: 'repair',
    reason: 'left',
    note: 'Mallory',
    sender_member_id: owner.memberId,
    receiver_member_id: member.memberId,
    sender_ack: { client_id: randomUUID(), condition: 'good' },
    condition: 'good',
  };
  const values = {
    p_organization_id: a.id,
    p_asset_id: item.id,
    p_loan_id: loan,
    p_contact_id: contact,
    p_case_id: problem,
    p_member_id: member.memberId,
    p_new_owner_member_id: member.memberId,
    p_handover_id: handover.id,
    p_journey_id: journey,
    p_id: journey,
    p_token: item.qr_token,
    p_kind: 'back',
    p_to: 'cancelled',
    p_due_on: dayIn(ZONE, 20),
    p_condition: 'good',
    p_status: 'suspended',
    p_ids: [randomUUID()],
  };
  const functions = JSON.parse(
    sql(`select json_agg(json_build_object('name', p.proname,
        'args', (select json_agg(json_build_object('name', n, 'type', format_type(t, null)) order by o)
                 from unnest(p.proargnames[1:p.pronargs], p.proargtypes::oid[]) with ordinality x(n, t, o))) order by p.proname)
      from pg_proc p where p.pronamespace = 'public'::regnamespace and p.prorettype <> 'trigger'::regtype
        and not exists (select 1 from pg_depend d where d.objid = p.oid and d.deptype = 'e')`),
  );
  const argument = ({ name, type }) =>
    values[name] ??
    { uuid: randomUUID(), text: 'x', jsonb: payload, date: today, integer: 1, boolean: false }[
      type
    ];

  // Functions that answer about the caller or about a token, and never about someone else's data.
  const ABOUT_ME =
    /^(account_deletion_preflight|is_platform_admin|mark_notifications_read|register_device_token|unregister_device_token|request_early_access|create_organization|invitation_public_preview)$/;

  for (const [who, person] of people) {
    await step(`${who}: every function`, async () => {
      const refusals = {};
      let empty = 0;
      for (const fn of functions) {
        if (ABOUT_ME.test(fn.name)) continue;
        for (const variant of ['plain', 'edit']) {
          const args = Object.fromEntries((fn.args ?? []).map((x) => [x.name, argument(x)]));
          if (variant === 'edit') {
            if (!args.p) continue;
            args.p = { ...args.p, id: ids[fn.name.replace(/^save_/, '')] ?? kit };
          }
          let answer;
          try {
            answer = await person.rpc(fn.name, args);
          } catch (error) {
            const code = error.body?.code === 'P0001' ? error.message : error.body?.code;
            (refusals[code] ??= new Set()).add(fn.name);
            continue;
          }
          const text = JSON.stringify(answer);
          if (text.includes(SECRET)) {
            throw new Error(`${fn.name} answered with data of the other organization: ${text}`);
          }
          if (Array.isArray(answer) ? answer.length : answer && typeof answer === 'object') {
            const real = Object.values(answer).some((v) => v !== null && v !== false && v !== 0);
            if (real) throw new Error(`${fn.name} worked: ${text.slice(0, 300)}`);
          }
          empty += 1;
        }
      }
      if (before() !== fingerprint) throw new Error('Something in the organization changed.');
      // Anything but a clear "no" would mean that the call never got as far as the check.
      const clear =
        /^(NOT_AUTHORIZED|42501|ASSET_NOT_FOUND|INVITATION_INVALID|LINK_INVALID|NOT_HANDOVER_PARTY)$/;
      const other = Object.entries(refusals).filter(([code]) => !clear.test(code));
      return `${functions.length} functions, ${empty} empty answers${other.map(([code, names]) => `; ${code}: ${[...names].join(', ')}`).join('')}`;
    });
  }

  const tables = sql(
    `select string_agg(c.relname, ',' order by 1) from pg_class c where c.relnamespace = 'public'::regnamespace and c.relkind in ('r', 'v', 'm', 'p')`,
  ).split(',');
  for (const [who, person] of people) {
    await step(`${who}: read, insert, change and delete in every table`, async () => {
      let visible = 0;
      for (const table of tables) {
        const path = `/rest/v1/${table}`;
        const rows = await person.get(`${table}?select=*&limit=1000`).catch(() => []);
        visible += rows.length;
        if (JSON.stringify(rows).match(new RegExp(`${SECRET}|${a.id}`))) {
          throw new Error(`${table} shows rows of the other organization`);
        }
        for (const [method, query, body] of [
          ['POST', '', { organization_id: a.id, name: 'Mallory' }],
          ['PATCH', `?organization_id=eq.${a.id}`, { organization_id: b.id }],
          ['DELETE', `?organization_id=eq.${a.id}`, undefined],
        ]) {
          await call(method, path + query, {
            body,
            token: person.token,
            headers: { Prefer: 'return=representation' },
          }).then(
            (answer) => {
              if (answer?.length) throw new Error(`${method} ${table} worked`);
            },
            () => undefined,
          );
        }
      }
      if (before() !== fingerprint) throw new Error('Something in the organization changed.');
      return `${tables.length} tables, ${visible} rows of their own`;
    });
  }

  await step('a plain member sees only what is theirs', async () => {
    const data = JSON.stringify(await desk(member, a));
    for (const word of [
      `Petra ${SECRET}`,
      `Firma ${SECRET}`,
      `Nina ${SECRET}`,
      'qr_token',
      member2.memberId,
    ]) {
      if (data.includes(word)) throw new Error(`desk_data shows a member: ${word}`);
    }
    for (const table of [
      'companies',
      'contacts',
      'contact_entries',
      'loans',
      'loan_links',
      'loan_signatures',
      'journeys',
      'journey_items',
      'custody_overrides',
      'asset_cases',
      'early_access_requests',
      'platform_admins',
    ]) {
      const rows = await member.get(`${table}?select=*`).catch(() => []);
      if (rows.length) throw new Error(`a member reads ${rows.length} rows of ${table}`);
    }
  });

  await step('a plain member cannot use any function of a manager', async () => {
    const names =
      /^(save_|erase_|add_contact|move_loan|extend_loan|create_loan_link|take_back|remove_journey|finish_journey|open_case|decide_case|close_case|hq_data|set_early|report_|analytics|import_|open_disc)/;
    const tried = [];
    for (const fn of functions.filter((f) => names.test(f.name))) {
      const args = Object.fromEntries((fn.args ?? []).map((x) => [x.name, argument(x)]));
      await member.rpc(fn.name, args).then(
        (answer) => {
          throw new Error(`${fn.name} worked for a member: ${JSON.stringify(answer)}`);
        },
        () => tried.push(fn.name),
      );
    }
    if (before() !== fingerprint) throw new Error('Something in the organization changed.');
    return `${tried.length} functions refused`;
  });
});
