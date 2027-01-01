/**
 * Days belong to the organization, not to the browser. One organization is 14 hours ahead of UTC and
 * one 11 hours behind, so at any moment at least one of them has another date than UTC, and each is
 * opened in a browser at the other end of the world.
 */
import { equal, noProblems, serveDesk, suite } from './harness.mjs';
import { addItem, createOrganization, dayIn, desk, sql, visitor } from './stack.mjs';

const WORLDS = [
  ['Pacific/Kiritimati', 'Pacific/Pago_Pago'],
  ['Pacific/Pago_Pago', 'Pacific/Kiritimati'],
];

await suite('zones', async ({ step, signIn, open, closing }) => {
  const server = await serveDesk();
  closing(server.close);
  for (const [zone, browserZone] of WORLDS) {
    const org = await createOrganization(`Island ${zone}`, zone, [['Isla Owner', 'owner']]);
    const [owner] = org.team;
    const item = await addItem(org, 'Drill', 'Tool');
    const contact = await owner.rpc('save_contact', {
      p: { organization_id: org.id, name: 'Petra Klein' },
    });
    const today = dayIn(zone);
    const page = await signIn(server.url, owner, { timezoneId: browserZone });
    const words = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'long' });
    const day = (offset) => words.format(new Date(`${dayIn(zone, offset)}T12:00:00Z`));
    let loan;

    await step(`${zone}: today is the organization's today, and can be booked`, async () => {
      equal((await desk(owner, org)).today, today, 'today');
      await page.goto(`${server.url}/loans?new=1`);
      const dialog = page.getByRole('dialog');
      equal(await dialog.getByLabel('From').inputValue(), today, 'first day offered');
      await dialog.getByRole('radio', { name: /Drill/ }).click({ force: true });
      await dialog.getByRole('radio', { name: /Petra/ }).click({ force: true });
      await dialog.getByLabel('Back by').fill(today);
      await dialog.getByRole('button', { name: 'Book it' }).click();
      await page.getByText(/Drill is booked for Petra Klein/).waitFor();
      [loan] = (await desk(owner, org)).loans;
      noProblems(page);
      return equal([loan.starts_on, loan.due_on], [today, today], 'loan');
    });

    await step(
      `${zone}: a loan due today is not late, for the office and for the guest`,
      async () => {
        const { token } = await owner.rpc('create_loan_link', {
          p_loan_id: loan.id,
          p_kind: 'out',
        });
        const guest = await open(`${server.url}/s/${token}`, {
          phone: true,
          timezoneId: browserZone,
        });
        await guest.getByText(day(0)).first().waitFor();
        await guest.getByRole('button', { name: 'Type your name instead' }).click();
        await guest.getByLabel('Type your full name').fill('Petra Klein');
        await guest.getByRole('button', { name: 'Accept without sliding' }).click();
        await guest.getByRole('heading', { name: 'It’s with you, on record' }).waitFor();
        noProblems(guest);
        await page.goto(`${server.url}/loans?loan=${loan.id}`);
        await page.getByRole('heading', { name: 'Nothing is late' }).waitFor();
        await page.getByRole('heading', { name: 'Comes back today' }).waitFor();
        noProblems(page);
      },
    );

    await step(
      `${zone}: a minute before midnight on the last day is on time, midnight is not`,
      async () => {
        await owner.rpc('move_loan', {
          p_loan_id: loan.id,
          p_to: 'back',
          p: { condition: 'good' },
        });
        const at = (time) =>
          sql(
            `update public.loans set back_at = ('${today} ${time}'::timestamp at time zone '${zone}') where id = '${loan.id}'`,
          );
        at('23:59');
        await page.goto(`${server.url}/people/contact/${contact}`);
        await page.getByRole('img', { name: /in order: on time$/ }).waitFor();
        await page.goto(`${server.url}/loans?loan=${loan.id}`);
        await page
          .getByRole('button', { name: new RegExp(`Drill.*returned .*${day(0)}`) })
          .waitFor();
        at('24:00');
        await page.goto(`${server.url}/people/contact/${contact}`);
        await page.getByRole('img', { name: /in order: late$/ }).waitFor();
        noProblems(page);
      },
    );

    await step(`${zone}: the loan is late from the first minute of the next day`, async () => {
      const second = await owner.rpc('ask_for_loan', {
        p: {
          organization_id: org.id,
          asset_id: item.id,
          contact_id: contact,
          starts_on: today,
          due_on: today,
          book: true,
        },
      });
      const { token } = await owner.rpc('create_loan_link', { p_loan_id: second, p_kind: 'out' });
      const { signature } = (await desk(owner, org)).signatures[0];
      await visitor.rpc('sign_loan_link', {
        p_token: token,
        p: { name: 'Petra Klein', signature, condition: 'good' },
      });
      // As if it had been due yesterday there.
      sql(
        `update public.loans set starts_on = starts_on - 1, due_on = due_on - 1 where id = '${second}'`,
      );
      await page.goto(`${server.url}/loans`);
      await page.getByRole('heading', { name: 'One loan is late' }).waitFor();
      await page.getByRole('heading', { name: /^1 day late/ }).waitFor();
      noProblems(page);
    });
  }
});
