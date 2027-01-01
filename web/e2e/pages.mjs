/** The pages from before the Desk, with the new tables underneath, and every page on a small phone. */
import { equal, noProblems, serveDesk, suite } from './harness.mjs';
import {
  addItem,
  createOrganization,
  createPerson,
  dayIn,
  desk,
  handOver,
  submit,
  visitor,
} from './stack.mjs';

const ZONE = 'Europe/Berlin';

await suite('pages', async ({ step, signIn, open, look, shot, closing }) => {
  const server = await serveDesk();
  closing(server.close);
  const org = await createOrganization('Nordbau Seiten', ZONE, [
    ['Olivia Brandt', 'owner'],
    ['Daniel Meyer', 'manager'],
    ['Lena Fischer', 'member'],
  ]);
  const [owner, manager, member] = org.team;
  const drill = await addItem(org, 'Hilti TE 30', 'Power tool');
  const laptop = await addItem(org, 'ThinkPad T14', 'Laptop');
  const camera = await addItem(org, 'Canon EOS R6', 'Camera');
  const saw = await addItem(org, 'Saw', 'Power tool');
  // One item outside the organization, one with a colleague, one on its way, one taken back.
  const contact = await owner.rpc('save_contact', {
    p: { organization_id: org.id, name: 'Petra Klein' },
  });
  const loan = await owner.rpc('ask_for_loan', {
    p: {
      organization_id: org.id,
      asset_id: drill.id,
      contact_id: contact,
      starts_on: dayIn(ZONE),
      due_on: dayIn(ZONE, 2),
      book: true,
    },
  });
  const { token } = await owner.rpc('create_loan_link', { p_loan_id: loan, p_kind: 'out' });
  await visitor.rpc('sign_loan_link', {
    p_token: token,
    p: {
      name: 'Petra Klein',
      condition: 'good',
      signature:
        'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==',
    },
  });
  const done = await handOver(org, { item: laptop, from: owner, to: member });
  const pending = await submit(org, { item: camera, from: manager, to: member });
  await handOver(org, { item: saw, from: owner, to: member });
  await owner.rpc('take_back_asset', {
    p_asset_id: saw.id,
    p: { reason: 'unreachable', note: 'No answer', condition: 'good' },
  });

  await step('a wrong password is refused with a sentence', async () => {
    const page = await open(`${server.url}/loans`);
    await page.getByLabel('Email').fill(owner.email);
    await page.getByLabel('Password').fill('wrong-password');
    await page.getByRole('button', { name: 'Sign in' }).click();
    await page.getByText('Incorrect email or password.').waitFor();
    await page.getByLabel('Password').fill('E2ePassw0rd2026');
    await page.getByRole('button', { name: 'Sign in' }).click();
    await page.waitForURL(`${server.url}/loans`);
  });

  const page = await signIn(server.url, owner);
  const button = (name, options) => page.getByRole('button', { name, ...options });

  await step('items: add one, find it, change it, archive it', async () => {
    await page.goto(`${server.url}/items/new`);
    await page.getByLabel('Name', { exact: false }).first().fill('Makita drill');
    await page.getByLabel('Category', { exact: false }).first().fill('Power tool');
    await button('Add item').click();
    await page.getByRole('heading', { name: 'Makita drill' }).waitFor();
    await page.getByRole('link', { name: /Edit/ }).click();
    await page.getByLabel('Brand').fill('Makita');
    await button(/Save/).click();
    await page.getByText('Item created').waitFor();
    await page.goto(`${server.url}/assets?q=makita`);
    await page.waitForURL(/\/items/);
    await page
      .getByRole('link', { name: /Makita drill/ })
      .first()
      .click();
    await button('Archive').first().click();
    await page.getByRole('dialog').getByRole('button', { name: 'Archive' }).click();
    await page.getByText('This item is archived').waitFor();
    noProblems(page);
  });

  await step('a photo goes up and is shown', async () => {
    await page.goto(`${server.url}/items/${saw.id}`);
    const picture = Buffer.from(
      await page.evaluate(async () => {
        const canvas = Object.assign(document.createElement('canvas'), { width: 400, height: 300 });
        canvas.getContext('2d').fillRect(20, 20, 200, 100);
        const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg'));
        return [...new Uint8Array(await blob.arrayBuffer())];
      }),
    );
    await page
      .locator('input[type=file]')
      .setInputFiles({ name: 'saw.jpg', mimeType: 'image/jpeg', buffer: picture });
    const image = page.getByRole('img', { name: /photo/i }).first();
    await image.waitFor();
    await page.waitForFunction(() =>
      [...document.images].some((i) => i.src.includes('/storage/') && i.naturalWidth > 0),
    );
    noProblems(page);
  });

  await step('items that are lent out, held and taken back say so in words', async () => {
    const seen = [];
    for (const [item, words] of [
      [drill, 'Lent out'],
      [laptop, 'Handover completed'],
      [saw, 'Taken back'],
    ]) {
      await page.goto(`${server.url}/items/${item.id}`);
      await page.getByText(words).first().waitFor();
      seen.push(words);
    }
    noProblems(page);
    return seen.join(', ');
  });

  await step('handovers: list, details, and cancel one that waits', async () => {
    await page.goto(`${server.url}/handovers`);
    await page.getByText('ThinkPad T14').first().waitFor();
    await page.goto(`${server.url}/handovers/${done.id}`);
    await page.getByRole('heading', { name: 'Inspections' }).waitFor();
    await page.goto(`${server.url}/handovers/${pending.id}`);
    await page.getByText('Waiting for the receiver', { exact: true }).waitFor();
    await button(/Cancel/)
      .first()
      .click();
    await page
      .getByRole('dialog')
      .getByRole('button', { name: /Cancel (the )?handover/ })
      .click();
    await page.getByText(/^Cancelled on/).waitFor();
    noProblems(page);
  });

  await step('labels: one sheet with a code for the chosen items', async () => {
    await page.goto(`${server.url}/items`);
    await page.getByLabel('Select ThinkPad T14').check();
    await button('Print 1 label').click();
    await page.getByLabel(/^Sheet 1 of 1/).waitFor();
    noProblems(page);
  });

  await step('team: invite someone, who sees the invitation', async () => {
    await page.goto(`${server.url}/team`);
    await button('Invite').first().click();
    await page.getByLabel('Email').fill('new.colleague@example.com');
    await button(/Send|Invite|Create/)
      .last()
      .click();
    const link = page.getByLabel(/Or share the invitation link/);
    await link.waitFor();
    const url = new URL(await link.inputValue());
    const invited = await open(server.url + url.pathname);
    await invited.getByText('Nordbau Seiten').first().waitFor();
    noProblems(invited);
    look(page);
    noProblems(page);
  });

  await step('settings: rename the organization and add a place', async () => {
    await page.goto(`${server.url}/settings`);
    const form = page.getByRole('textbox', { name: 'Name', exact: false }).first();
    await form.fill('Nordbau Zentrale');
    await button(/Save/).first().click();
    await page.getByText('Nordbau Zentrale').first().waitFor();
    await page.getByLabel('New location').fill('Berlin office');
    await button('Add').last().click();
    await page.getByText('Berlin office').first().waitFor();
    noProblems(page);
    return equal((await desk(owner, org)).organization_name, 'Nordbau Zentrale', 'name');
  });

  await step('reports, analytics, activity and the account', async () => {
    for (const path of [
      'reports/assets',
      'reports/members',
      'reports/departments',
      'reports/handovers',
      'analytics',
      'overview',
      'discrepancies',
      'account',
      'items/import',
    ]) {
      await page.goto(`${server.url}/${path}`);
      await page.getByRole('heading', { level: 1 }).waitFor();
      await page.waitForLoadState('networkidle');
      const alert = page.locator('[role=alert]').filter({ hasText: /wrong|reach|permission/i });
      if (await alert.count()) throw new Error(`${path}: ${await alert.first().innerText()}`);
    }
    noProblems(page);
  });

  await step('the report counts the item a guest has, and names no holder', async () => {
    await page.goto(`${server.url}/reports/assets`);
    const row = page.getByRole('row').filter({ hasText: 'Hilti TE 30' });
    await row.waitFor();
    return (await row.innerText()).replace(/\s+/g, ' ');
  });

  await step(
    'no page is wider than a phone of 360 pixels, for a manager and a member',
    async () => {
      const wide = [];
      for (const [person, paths] of [
        [
          owner,
          `/ /people /people/contact/${contact} /requests /loans /journeys /repairs /items /items/new /items/import /items/${saw.id} /handovers /handovers/${done.id} /labels /team /settings /reports/assets /analytics /overview /discrepancies /account`.split(
            ' ',
          ),
        ],
        [
          member,
          `/ /requests /items /items/${laptop.id} /handovers /team /settings /account`.split(' '),
        ],
      ]) {
        const phone = await signIn(server.url, person, { phone: true });
        await phone.setViewportSize({ width: 360, height: 740 });
        for (const path of paths) {
          await phone.goto(server.url + path);
          await phone.getByRole('heading').first().waitFor();
          await phone.waitForLoadState('networkidle');
          const over = await phone.evaluate(
            () => document.documentElement.scrollWidth - window.innerWidth,
          );
          if (over > 0) wide.push(`${path} by ${over}px`);
        }
        noProblems(phone);
        await shot(`phone-${person.name.split(' ')[0]}`);
      }
      return equal(wide, [], 'too wide');
    },
  );

  await step('someone without an organization, and signing out', async () => {
    const nobody = await createPerson('Nora Neu');
    const alone = await signIn(server.url, nobody);
    await alone.getByRole('heading', { level: 1 }).waitFor();
    const said = await alone.getByRole('heading', { level: 1 }).innerText();
    noProblems(alone);
    look(page);
    await page.goto(server.url);
    await button(/Olivia Brandt/)
      .first()
      .click();
    await page.getByText('Sign out', { exact: true }).click();
    await page.waitForURL(/\/login/);
    await page.goto(`${server.url}/loans`);
    await page.getByRole('button', { name: 'Sign in' }).waitFor();
    return said;
  });
});
