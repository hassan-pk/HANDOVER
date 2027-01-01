/** From an empty Desk to loans that a guest signed out and back, and a colleague through the app. */
import { equal, noProblems, refused, serveDesk, suite } from './harness.mjs';
import {
  addItem,
  createOrganization,
  dayIn,
  desk,
  handOver,
  sql,
  submit,
  visitor,
} from './stack.mjs';

const ZONE = 'Europe/Berlin';

/** Chooses from a search list in the open dialog. */
async function pick(dialog, list, words) {
  await dialog.getByLabel(`Search: ${list}`).fill(words);
  await dialog
    .getByRole('radio', { name: new RegExp(words, 'i') })
    .first()
    .click({ force: true });
}

/** Draws in the signature field and slides, as a thumb would. */
async function signByHand(page, name, slide) {
  await page.getByLabel('Your name').fill(name);
  const pad = page.getByRole('img', { name: 'Empty signature field' });
  await pad.scrollIntoViewIfNeeded();
  const box = await pad.boundingBox();
  await page.mouse.move(box.x + 40, box.y + 60);
  await page.mouse.down();
  for (let i = 1; i < 12; i++) {
    await page.mouse.move(box.x + 40 + i * 18, box.y + 60 + (i % 2 ? 30 : -25));
  }
  await page.mouse.up();
  const track = page.getByText(slide, { exact: true }).locator('..');
  await track.scrollIntoViewIfNeeded();
  const bar = await track.boundingBox();
  await page.mouse.move(bar.x + 36, bar.y + 36);
  await page.mouse.down();
  await page.mouse.move(bar.x + bar.width - 20, bar.y + 36, { steps: 8 });
  await page.mouse.up();
}

await suite('loans', async ({ step, signIn, open, look, shot, closing }) => {
  const server = await serveDesk();
  closing(server.close);
  const org = await createOrganization('Nordbau Werkzeuge', ZONE, [
    ['Olivia Brandt', 'owner'],
    ['Daniel Meyer', 'manager'],
    ['Lena Fischer', 'member'],
    ['Omar Said', 'member'],
  ]);
  const [owner, manager, member] = org.team;
  const today = dayIn(ZONE);
  const loanOf = async (test) => (await desk(manager, org)).loans.find(test);

  const office = await signIn(server.url, manager);
  await step('an empty organization gets a welcome, and every page an empty state', async () => {
    await office.getByRole('heading', { name: 'Welcome, Daniel' }).waitFor();
    for (const [path, text] of [
      ['/people', 'Who has what'],
      ['/requests', 'Nobody has asked for anything yet'],
      ['/loans', 'No loans yet'],
      ['/journeys', 'Plan the next joiner or leaver'],
      ['/repairs', 'No repairs and no problems'],
    ]) {
      await office.goto(server.url + path);
      await office.getByText(text).first().waitFor();
    }
    noProblems(office);
  });

  const drill = await addItem(org, 'Hilti TE 30', 'Power tool', { asset_tag: 'TL-0007' });
  const camera = await addItem(org, 'Canon EOS R6', 'Camera');
  const spare = await addItem(org, 'Sony A7 IV', 'Camera');
  const laptop = await addItem(org, 'ThinkPad T14', 'Laptop');

  await step('add a company with a contact, then a note about the contact', async () => {
    await office.goto(`${server.url}/people?new=company`);
    const dialog = office.getByRole('dialog');
    await dialog.getByLabel('Company name').fill('Elektro Kranz');
    await dialog
      .getByRole('group', { name: 'Who you talk to there' })
      .getByLabel(/^Name/)
      .fill('Petra Klein');
    await dialog.getByLabel(/^Email/).fill('petra@kranz.example');
    await dialog.getByLabel(/^Phone/).fill('+49 30 555 0101');
    await dialog.getByRole('button', { name: 'Add company' }).click();
    await office.getByText('Elektro Kranz added').waitFor();
    const [contact] = (await desk(manager, org)).contacts;
    await office.goto(`${server.url}/people/contact/${contact.id}`);
    await office.getByRole('button', { name: 'Add a call, message or agreement' }).click();
    const note = office.getByRole('dialog');
    await note.getByRole('button', { name: 'Note' }).click();
    await note.getByLabel('In one line').fill('Picks up at the back door');
    await note.getByRole('button', { name: 'Save' }).click();
    await office.getByText('Picks up at the back door').first().waitFor();
    noProblems(office);
    const data = await desk(manager, org);
    return equal(
      [data.contacts[0].name, data.entries[0].title],
      ['Petra Klein', 'Picks up at the back door'],
      'saved',
    );
  });

  const colleague = await signIn(server.url, member);
  await step('a member asks for an item and sees none of the pages of a manager', async () => {
    look(colleague);
    await colleague.getByRole('heading', { name: 'You have no items right now' }).waitFor();
    equal(await colleague.getByRole('link', { name: 'Loans', exact: true }).count(), 0, 'links');
    await colleague.goto(`${server.url}/loans`);
    await colleague.getByText('This page is for managers and above').waitFor();
    await colleague.goto(`${server.url}/requests?new=1`);
    const dialog = colleague.getByRole('dialog');
    await pick(dialog, 'Item', 'Canon');
    await dialog.getByLabel('From').fill(dayIn(ZONE, 1));
    await dialog.getByLabel('Back by').fill(dayIn(ZONE, 3));
    await dialog.getByLabel(/^What for/).fill('Site photos');
    await dialog.getByRole('button', { name: 'Ask for it' }).click();
    await colleague.getByText('Asked. Your manager decides').waitFor();
    noProblems(colleague);
  });

  await step('a manager approves it, and it is booked', async () => {
    look(office);
    await office.goto(server.url);
    await office.getByText('Lena Fischer asks for the Canon EOS R6').first().waitFor();
    await shot('today');
    await office.goto(`${server.url}/requests`);
    await office.getByRole('button', { name: 'Approve', exact: true }).click();
    await office.getByText(/Approved\. Canon EOS R6 is booked for Lena Fischer/).waitFor();
    const loan = await loanOf((l) => l.asset_id === camera.id);
    return equal([loan.status, loan.purpose], ['approved', 'Site photos'], 'loan');
  });

  await step('a booking that clashes is not offered, and the server refuses it too', async () => {
    await office.goto(`${server.url}/loans?new=1`);
    const dialog = office.getByRole('dialog');
    await pick(dialog, 'Item', 'Canon');
    await pick(dialog, 'Who gets it', 'Petra');
    await dialog.getByLabel('From').fill(dayIn(ZONE, 2));
    await dialog.getByLabel('Back by').fill(dayIn(ZONE, 4));
    await dialog.getByText(/Lena Fischer has it booked/).waitFor();
    await dialog.getByRole('button', { name: /Take Sony A7 IV/ }).waitFor();
    equal(await dialog.getByRole('button', { name: 'Book it' }).isDisabled(), true, 'disabled');
    return refused(
      manager.rpc('ask_for_loan', {
        p: {
          organization_id: org.id,
          asset_id: camera.id,
          member_id: owner.memberId,
          starts_on: dayIn(ZONE, 3),
          due_on: dayIn(ZONE, 3),
          book: true,
        },
      }),
      'LOAN_CONFLICT',
    );
  });

  await step('a clash the page did not know about is refused with a sentence', async () => {
    await office.goto(`${server.url}/loans?new=1`);
    const dialog = office.getByRole('dialog');
    await pick(dialog, 'Item', 'Sony');
    await pick(dialog, 'Who gets it', 'Petra');
    // Someone else books the same days while the form is open.
    const other = await owner.rpc('ask_for_loan', {
      p: {
        organization_id: org.id,
        asset_id: spare.id,
        member_id: owner.memberId,
        starts_on: today,
        due_on: today,
        book: true,
      },
    });
    await dialog.getByRole('button', { name: 'Book it' }).click();
    const said = await dialog.getByText(/already taken for some of these days/).innerText();
    await owner.rpc('move_loan', { p_loan_id: other, p_to: 'cancelled' });
    return said;
  });

  let booked;
  await step('book for an outside contact; the new booking is shown afterwards', async () => {
    await office.goto(`${server.url}/loans?new=1`);
    const dialog = office.getByRole('dialog');
    await pick(dialog, 'Item', 'Hilti');
    await pick(dialog, 'Who gets it', 'Petra');
    await dialog.getByLabel('Back by').fill(dayIn(ZONE, 5));
    await dialog.getByRole('button', { name: 'Book it' }).click();
    await office.getByText(/Hilti TE 30 is booked for Elektro Kranz/).waitFor();
    booked = await loanOf((l) => l.asset_id === drill.id);
    equal(new URL(office.url()).searchParams.get('loan'), booked.id, 'loan in the address');
    await office
      .getByRole('region', { name: 'Chosen loan' })
      .getByText(/Hilti TE 30/)
      .first()
      .waitFor();
  });

  let link;
  await step('create the signing link', async () => {
    await office.goto(`${server.url}/loans?loan=${booked.id}`);
    await office.getByRole('button', { name: 'Signing link' }).click();
    await office.getByRole('button', { name: 'Create the link' }).click();
    link = await office.getByRole('textbox', { name: 'Signing link' }).inputValue();
    await shot('link');
    // Narrow and wide again, as when a phone is turned: nobody can show this link a second time.
    await office.setViewportSize({ width: 500, height: 1000 });
    await office.setViewportSize({ width: 1440, height: 1000 });
    equal(
      await office.getByRole('textbox', { name: 'Signing link' }).inputValue(),
      link,
      'link after resizing',
    );
    noProblems(office);
    return link.replace(/\/s\/.*/, '/s/…');
  });

  const guest = await open(link, { phone: true });
  await step('the guest signs by hand on a phone, without an account', async () => {
    look(guest);
    await guest.getByRole('heading', { name: 'Take over Hilti TE 30?' }).waitFor();
    equal(await guest.evaluate(() => localStorage.length), 0, 'stored sessions');
    await shot('guest');
    await signByHand(guest, 'Petra Klein', 'Slide to accept');
    await guest.getByRole('heading', { name: 'It’s with you, on record' }).waitFor();
    await guest.waitForTimeout(900);
    await shot('guest-signed');
    noProblems(guest);
  });

  await step('the open Desk sees the signature by itself, and the item is out', async () => {
    look(office);
    await office.getByText('Petra has signed').waitFor({ timeout: 12_000 });
    await office.getByRole('button', { name: 'Done' }).click();
    await office.getByText('Petra Klein signed for it').waitFor();
    const data = await desk(manager, org);
    const item = data.items.find((i) => i.id === drill.id);
    return equal(
      [item.status, item.holder_contact_id, data.signatures[0].signature.slice(0, 15)],
      ['assigned', booked.contact_id, 'data:image/png;'],
      'record',
    );
  });

  await step('the link shows "Already signed" and cannot be signed twice', async () => {
    const again = await open(link, { phone: true });
    await again.getByRole('heading', { name: 'Already signed' }).waitFor();
    noProblems(again);
    return refused(
      visitor.rpc('sign_loan_link', {
        p_token: link.split('/').at(-1),
        p: { name: 'Mallory', signature: null, condition: 'good' },
      }),
      'LINK_USED',
    );
  });

  await step('the guest signs the return with a typed name', async () => {
    look(office);
    await office.goto(`${server.url}/loans?loan=${booked.id}`);
    await office.getByRole('button', { name: 'Record return' }).click();
    await office.getByRole('button', { name: 'Let Petra sign' }).click();
    await office.getByRole('button', { name: 'Create the link' }).click();
    const url = await office.getByRole('textbox', { name: 'Signing link' }).inputValue();
    const back = await open(url, { phone: true });
    await back.getByRole('heading', { name: 'Give back Hilti TE 30?' }).waitFor();
    await back.getByLabel(/Scratches/).fill('The case has a crack');
    await back.getByRole('button', { name: 'Type your name instead' }).click();
    await back.getByLabel('Type your full name').fill('Petra Klein');
    await back.getByRole('button', { name: 'Give back without sliding' }).click();
    await back.getByRole('heading', { name: 'It’s back, on record' }).waitFor();
    noProblems(back);
    const data = await desk(manager, org);
    return equal(
      [
        data.loans.find((l) => l.id === booked.id).status,
        data.items.find((i) => i.id === drill.id).status,
        data.signatures.find((s) => s.kind === 'back').note,
      ],
      ['back', 'available', 'The case has a crack'],
      'record',
    );
  });

  const bookForPetra = (from, to) =>
    manager.rpc('ask_for_loan', {
      p: {
        organization_id: org.id,
        asset_id: drill.id,
        contact_id: booked.contact_id,
        starts_on: from,
        due_on: to,
        book: true,
      },
    });

  await step('a manager checks an item in alone; damage takes it out of stock', async () => {
    const id = await bookForPetra(today, today);
    const { token } = await manager.rpc('create_loan_link', { p_loan_id: id, p_kind: 'out' });
    const { signature } = (await desk(manager, org)).signatures[0];
    await visitor.rpc('sign_loan_link', {
      p_token: token,
      p: { name: 'Petra Klein', signature, condition: 'good' },
    });
    look(office);
    await office.goto(`${server.url}/loans?loan=${id}`);
    await office.getByRole('button', { name: 'Record return' }).click();
    const dialog = office.getByRole('dialog');
    await dialog.getByRole('button', { name: 'Record the return' }).click();
    await dialog.getByText('Choose the condition it came back in.').waitFor();
    await dialog.getByText('Damaged', { exact: true }).click();
    await dialog.getByLabel(/^Note/).fill('Chuck is bent');
    await dialog.getByRole('button', { name: 'Record the return' }).click();
    const said = await office.getByText(/^Hilti TE 30 is /).innerText();
    const data = await desk(manager, org);
    equal(
      [
        data.loans.find((l) => l.id === id).status,
        data.items.find((i) => i.id === drill.id).status,
      ],
      ['back', 'maintenance'],
      'record',
    );
    if (/in stock/.test(said)) throw new Error(`It is out of stock, but the page said “${said}”.`);
    return said;
  });

  await step('an expired link, a replaced link and a broken link each say so', async () => {
    const id = await manager.rpc('open_case', {
      p: { organization_id: org.id, asset_id: drill.id, title: 'Bent chuck' },
    });
    await manager.rpc('close_case', { p_case_id: id, p_condition: 'good' });
    const loan = await bookForPetra(dayIn(ZONE, 1), dayIn(ZONE, 2));
    const first = await manager.rpc('create_loan_link', { p_loan_id: loan, p_kind: 'out' });
    const second = await manager.rpc('create_loan_link', { p_loan_id: loan, p_kind: 'out' });
    sql(
      `update public.loan_links set created_at = now() - interval '15 days', expires_at = now() - interval '1 day' where loan_id = '${loan}' and revoked_at is null`,
    );
    for (const [token, title] of [
      [second.token, 'This link has expired'],
      [first.token, 'This link doesn’t work'],
      ['x'.repeat(32), 'This link doesn’t work'],
      ['short', 'This link doesn’t work'],
    ]) {
      const page = await open(`${server.url}/s/${token}`, { phone: true });
      await page.getByRole('heading', { name: title }).waitFor();
      noProblems(page);
    }
    await manager.rpc('move_loan', { p_loan_id: loan, p_to: 'cancelled' });
  });

  await step('a colleague’s loan goes out and comes back only through the app', async () => {
    look(office);
    const loan = await manager.rpc('ask_for_loan', {
      p: {
        organization_id: org.id,
        asset_id: laptop.id,
        member_id: member.memberId,
        starts_on: today,
        due_on: dayIn(ZONE, 2),
        book: true,
      },
    });
    const button = (name) => office.getByRole('button', { name });
    await office.goto(`${server.url}/requests`);
    await button('Mark ready: ThinkPad T14 for Lena Fischer').click();
    await office.getByText('ThinkPad T14 is ready for Lena Fischer').waitFor();
    await refused(
      manager.rpc('move_loan', { p_loan_id: loan, p_to: 'out' }),
      'LOAN_NEEDS_HANDOVER',
    );
    await button('Hand over: ThinkPad T14 for Lena Fischer').click();
    await office.getByText('Hand over ThinkPad T14 with the app').waitFor();
    await handOver(org, { item: laptop, from: manager, to: member });
    await office.getByText('Lena has it now').waitFor({ timeout: 10_000 });
    await button('Done').click();
    await button('Record return: ThinkPad T14 for Lena Fischer').click();
    await office.getByText('Check in ThinkPad T14 with the app').waitFor();
    await handOver(org, {
      item: laptop,
      from: member,
      to: manager,
      type: 'return',
      condition: 'fair',
    });
    await office.getByText('ThinkPad T14 is back').waitFor({ timeout: 10_000 });
    const after = await loanOf((l) => l.id === loan);
    return equal(
      [after.status, after.condition_out, after.condition_back],
      ['back', 'good', 'fair'],
      'loan',
    );
  });

  await step('an item on its way to a colleague cannot be signed out to a guest', async () => {
    const loan = await bookForPetra(today, today);
    const { token } = await manager.rpc('create_loan_link', { p_loan_id: loan, p_kind: 'out' });
    await submit(org, { item: drill, from: manager, to: member });
    const page = await open(`${server.url}/s/${token}`, { phone: true });
    await page.getByRole('button', { name: 'Type your name instead' }).click();
    await page.getByLabel('Type your full name').fill('Petra Klein');
    await page.getByRole('button', { name: 'Accept without sliding' }).click();
    return (
      await page.getByRole('alert').filter({ hasText: 'can’t be signed right now' }).innerText()
    ).replace(/\s+/g, ' ');
  });

  await step('a member withdraws a request and is not offered what only managers may', async () => {
    const asked = await member.rpc('ask_for_loan', {
      p: {
        organization_id: org.id,
        asset_id: laptop.id,
        member_id: member.memberId,
        starts_on: dayIn(ZONE, 9),
        due_on: dayIn(ZONE, 9),
      },
    });
    look(colleague);
    const button = (name) => colleague.getByRole('button', { name });
    await colleague.goto(`${server.url}/requests`);
    await button('Details: Canon EOS R6 for Lena Fischer').click();
    const sheet = colleague.getByRole('dialog');
    await sheet.getByText('Site photos').waitFor();
    equal(
      await sheet.getByRole('button', { name: /Cancel the booking|Extend/ }).count(),
      0,
      'buttons the server would refuse',
    );
    await sheet.getByRole('button', { name: 'Close' }).first().click();
    await button('Details: ThinkPad T14 for Lena Fischer').first().click();
    await button('Cancel the request').click();
    await button('Yes, cancel it').click();
    await colleague.getByText('The request is cancelled').waitFor();
    noProblems(colleague);
    return equal((await loanOf((l) => l.id === asked)).status, 'cancelled', 'loan');
  });
});
