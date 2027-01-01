/** Joiners, leavers, items taken back without the holder, repairs, and a contact who is erased. */
import { equal, noProblems, refused, serveDesk, suite } from './harness.mjs';
import { addItem, createOrganization, dayIn, desk, handOver, sql } from './stack.mjs';

const ZONE = 'Europe/Berlin';

await suite('office', async ({ step, signIn, shot, closing }) => {
  const server = await serveDesk();
  closing(server.close);
  const org = await createOrganization('Nordbau Büro', ZONE, [
    ['Olivia Brandt', 'owner'],
    ['Daniel Meyer', 'manager'],
    ['Jonas Weber', 'member'],
    ['Aylin Kaya', 'member'],
  ]);
  const [owner, manager, leaver, joiner] = org.team;
  const laptop = await addItem(org, 'ThinkPad T14', 'Laptop');
  const phone = await addItem(org, 'Pixel 8', 'Phone');
  const key = await addItem(org, 'Office key', 'Key');
  const page = await signIn(server.url, owner);
  const button = (name, options) => page.getByRole('button', { name, ...options });
  const dialog = page.getByRole('dialog');

  await step('plan a joiner, choose the kit, and hand it over in the app', async () => {
    await page.goto(`${server.url}/journeys?new=joiner`);
    await dialog.getByLabel('Search: Already in your team? (optional)').fill('Aylin');
    await dialog.getByRole('radio', { name: /Aylin/ }).click({ force: true });
    await dialog.getByLabel('First day').fill(dayIn(ZONE, 3));
    await dialog.getByText('Access card', { exact: true }).click();
    await button('Plan it').click();
    await page.getByRole('heading', { name: 'Aylin’s kit needs 2 things' }).waitFor();
    await button(/ThinkPad T14.*Add/).click();
    await page.getByRole('heading', { name: 'Aylin’s kit needs a phone' }).waitFor();
    await button(/Pixel 8.*Add/).click();
    await page.getByRole('heading', { name: 'Aylin’s kit is ready' }).waitFor();
    await shot('kit');
    await button('Hand over ThinkPad T14').click();
    await page.getByText('Hand over ThinkPad T14 with the app').waitFor();
    await handOver(org, { item: laptop, from: owner, to: joiner });
    await page.getByText('Aylin has it now').waitFor({ timeout: 10_000 });
    await button('Done').click();
    await handOver(org, { item: phone, from: owner, to: joiner });
    await page.reload();
    await page.getByRole('heading', { name: 'Aylin has everything' }).waitFor();
    await button('Finish', { exact: true }).click();
    await dialog.getByRole('button', { name: 'Finish' }).click();
    await page.getByText('Aylin Kaya is done').waitFor();
    noProblems(page);
    const [journey] = (await desk(owner, org)).journeys;
    return equal(
      [Boolean(journey.done_at), journey.kit.map((k) => k.label)],
      [true, ['Laptop', 'Phone']],
      'joiner',
    );
  });

  await step(
    'plan a leaver with a meeting; removing them is refused while they hold items',
    async () => {
      await handOver(org, { item: key, from: owner, to: leaver });
      const camera = await addItem(org, 'Canon EOS R6', 'Camera');
      await handOver(org, { item: camera, from: owner, to: leaver });
      await page.goto(`${server.url}/journeys?new=leaver`);
      await dialog.getByLabel('Search: Who is leaving').fill('Jonas');
      await dialog.getByRole('radio', { name: /Jonas.*2 items/ }).click({ force: true });
      await dialog.getByLabel('Last day').fill(dayIn(ZONE, 4));
      await button('Plan it').click();
      await page.getByRole('heading', { name: 'Get 2 items back from Jonas' }).waitFor();
      await button(/^Set \w+ at 10:00/).click();
      await button('Add to calendar').waitFor();
      const open = (await desk(owner, org)).journeys.find((j) => j.kind === 'leaver');
      await refused(
        owner.rpc('set_member_status', { p_member_id: leaver.memberId, p_status: 'removed' }),
        'MEMBER_HOLDS_ASSETS',
      );
      await refused(owner.rpc('finish_journey', { p_id: open.id }), 'MEMBER_HOLDS_ASSETS');
      await button('Check in Canon EOS R6').click();
      await page.getByText('Check in Canon EOS R6 with the app').waitFor();
      await handOver(org, { item: camera, from: leaver, to: manager, type: 'return' });
      await page.getByText('Canon EOS R6 is back').waitFor({ timeout: 10_000 });
      await button('Done').click();
      await page.getByText('Returned. Both signed in the app.').waitFor();
      noProblems(page);
      const time = new Intl.DateTimeFormat('en-GB', { timeZone: ZONE, timeStyle: 'short' });
      return equal(time.format(new Date(open.meeting_at)), '10:00', 'meeting in Berlin');
    },
  );

  await step('take back the key without the holder, finish, and remove the member', async () => {
    await button('Office key can’t be returned').click();
    await button('Take it back').click();
    await page.getByText('Write a few words, so others understand it later.').waitFor();
    await page.getByLabel('What happened').fill('Did not answer three calls');
    await button('Take it back').click();
    await shot('take-back');
    await button('Yes, take it back').click();
    await page.getByText('Office key is back with you').waitFor();
    await page.getByText('Taken back without Jonas’s signature.').waitFor();
    await button('Finish', { exact: true }).click();
    await dialog.getByRole('button', { name: 'Finish' }).click();
    await page.getByText('Jonas Weber is done').waitFor();
    await page.goto(`${server.url}/team`);
    await button('Manage Jonas Weber').click();
    await button('Remove from organization').click();
    await button('Remove', { exact: true }).click();
    await page.getByText('Jonas Weber was removed.').waitFor();
    noProblems(page);
    const data = await desk(owner, org);
    return equal(
      [
        data.take_backs[0].note,
        data.items.find((i) => i.id === key.id).status,
        data.former_staff.map((s) => s.name),
      ],
      ['Did not answer three calls', 'available', ['Jonas Weber']],
      'record',
    );
  });

  await step('the record of a take-back cannot be changed, not even by the owner', async () => {
    const [{ id }] = (await desk(owner, org)).take_backs;
    let said = '';
    try {
      sql(`update public.custody_overrides set note = 'x' where id = '${id}'`);
    } catch (error) {
      said = String(error.stderr);
    }
    if (!said.includes('APPEND_ONLY')) throw new Error('It was changed.');
    await page.goto(`${server.url}/items/${key.id}`);
    await page.getByText('Taken back').first().waitFor();
    noProblems(page);
  });

  await step('open a repair, decide it with a cost, and close it', async () => {
    const supplier = await owner.rpc('save_company', {
      p: { organization_id: org.id, name: 'Schlosserei Rot', kind: 'supplier' },
    });
    await page.goto(`${server.url}/repairs?new=1`);
    await dialog.getByLabel('Search: Item').fill('Office key');
    await dialog.getByRole('radio').first().click({ force: true });
    await dialog.getByLabel('What is wrong').fill('The key is bent');
    await dialog.getByText('Damaged', { exact: true }).click();
    await button('Save the problem').click();
    await page.getByRole('heading', { name: 'The key is bent' }).waitFor();
    equal(
      (await desk(owner, org)).items.find((i) => i.id === key.id).status,
      'maintenance',
      'status while it is broken',
    );
    await page.getByText('Repair it', { exact: true }).click();
    await page.getByLabel(/^Cost/).fill('12,50');
    await page.getByLabel('Supplier').selectOption(supplier);
    await page.getByLabel(/^Expected/).fill(dayIn(ZONE, 7));
    await button('Decide and record').click();
    await page.getByText('€12.50').first().waitFor();
    await shot('repair');
    await button('Close the case').click();
    await dialog.getByText('Good', { exact: true }).click();
    await dialog.getByRole('button', { name: 'Close the case' }).click();
    await page.getByText('What was decided').waitFor();
    noProblems(page);
    const data = await desk(owner, org);
    return equal(
      [
        data.cases[0].status,
        data.cases[0].cost_cents,
        data.cases[0].supplier_id === supplier,
        data.items.find((i) => i.id === key.id).status,
      ],
      ['closed', 1250, true, 'available'],
      'case',
    );
  });

  await step(
    'a problem reported at a handover becomes a case and is resolved with it',
    async () => {
      const h = await owner.rpc('submit_handover', {
        p: {
          client_id: crypto.randomUUID(),
          organization_id: org.id,
          type: 'issue',
          asset_id: key.id,
          sender_member_id: owner.memberId,
          receiver_member_id: manager.memberId,
          sender_ack: { client_id: crypto.randomUUID(), condition: 'good' },
        },
      });
      await manager.rpc('respond_to_handover', {
        p: {
          handover_id: h.id,
          client_id: crypto.randomUUID(),
          decision: 'accepted_with_discrepancies',
          condition: 'fair',
          discrepancies: [{ type: 'damage', description: 'Scratched' }],
        },
      });
      const [found] = await owner.rpc('open_discrepancies', { p_organization_id: org.id });
      await page.goto(`${server.url}/discrepancies`);
      await page.getByRole('heading', { name: 'Reported problems' }).waitFor();
      await page.getByText('Scratched').waitFor();
      const id = await owner.rpc('open_case', {
        p: {
          organization_id: org.id,
          asset_id: key.id,
          title: 'Scratched key',
          discrepancy_id: found.discrepancy_id,
        },
      });
      await page.goto(`${server.url}/repairs?case=${id}`);
      await page.getByText('Reported when it changed hands').waitFor();
      await owner.rpc('decide_case', {
        p_case_id: id,
        p: { decision: 'keep', note: 'Still works' },
      });
      await owner.rpc('close_case', { p_case_id: id, p_condition: 'fair' });
      noProblems(page);
      return equal(
        (await owner.rpc('open_discrepancies', { p_organization_id: org.id })).length,
        0,
        'open problems',
      );
    },
  );

  await step('erase a contact: the loans stay, the person is gone everywhere', async () => {
    const company = await owner.rpc('save_company', {
      p: { organization_id: org.id, name: 'Elektro Kranz', kind: 'contractor' },
    });
    const contact = await owner.rpc('save_contact', {
      p: {
        organization_id: org.id,
        name: 'Petronella Unusual',
        company_id: company,
        email: 'petronella@kranz.example',
      },
    });
    await owner.rpc('add_contact_entry', {
      p: { organization_id: org.id, contact_id: contact, kind: 'call', title: 'Called about it' },
    });
    await owner.rpc('ask_for_loan', {
      p: {
        organization_id: org.id,
        asset_id: laptop.id,
        contact_id: contact,
        starts_on: dayIn(ZONE, 8),
        due_on: dayIn(ZONE, 9),
        book: true,
      },
    });
    await page.goto(`${server.url}/people/contact/${contact}`);
    await button('Erase personal details').click();
    await button('Erase for good').click();
    await page.getByRole('heading', { name: 'Elektro Kranz' }).waitFor();
    noProblems(page);
    const data = JSON.stringify(await desk(owner, org));
    if (/Petronella|petronella@/.test(data)) throw new Error('The Desk still has the name.');
    equal(
      sql(`select count(*) from public.audit_logs a where a::text ilike '%petronella%'`),
      '0',
      'audit log',
    );
    const { loans, contacts } = JSON.parse(data);
    return equal(
      [contacts.map((c) => c.name), loans.find((l) => l.contact_id === contact).status],
      [['Former contact'], 'cancelled'],
      'left',
    );
  });
});
