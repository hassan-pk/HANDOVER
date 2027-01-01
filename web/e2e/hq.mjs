/** The form on the website, and the console where its answers arrive. */
import { equal, noProblems, refused, serveDesk, serveSite, suite } from './harness.mjs';
import { addItem, createOrganization, createPerson, sql, visitor } from './stack.mjs';

await suite('hq', async ({ step, open, signIn, shot, closing }) => {
  const [site, desk] = [await serveSite(), await serveDesk()];
  closing(site.close);
  closing(desk.close);
  // Each run asks from the same address, which may ask ten times in an hour.
  sql('delete from private.rate_limits');
  const org = await createOrganization('Kunde Eins', 'Europe/Berlin', [['Karla Kunde', 'owner']]);
  await addItem(org, 'Geheimer Bohrer', 'Tool');
  const admin = await createPerson('Hanna Handover');
  sql(`insert into public.platform_admins (user_id) values ('${admin.userId}')`);
  const company = `Test ${Date.now()}`;

  await step('ask for early access on the website', async () => {
    const page = await open(`${site.url}/early-access`, { phone: true });
    await page.getByRole('button', { name: 'Ask for early access' }).click();
    await page.getByText('Please enter your name.').waitFor();
    await page.getByLabel('Your name').fill('Ada Anders');
    await page.getByLabel('Work email').fill(`ada.${Date.now()}@example.com`);
    await page.getByLabel('Company').fill(company);
    await page.getByRole('checkbox', { name: 'Tools' }).check();
    await page.getByRole('radio', { name: '4 to 10' }).check();
    await page.getByRole('button', { name: 'Ask for early access' }).click();
    await page.getByRole('heading', { name: 'You’re on the list' }).waitFor();
    await shot('asked');
    noProblems(page);
  });

  await step('a program that fills in the hidden field leaves nothing behind', async () => {
    await visitor.rpc('request_early_access', {
      p: {
        name: 'Bot',
        email: 'bot@example.com',
        company: 'Bot',
        hands_over: ['Tools'],
        team_size: '1-3',
        website: 'http://spam.example',
      },
    });
    return equal(
      sql(`select count(*) from public.early_access_requests where email = 'bot@example.com'`),
      '0',
      'stored',
    );
  });

  await step(
    'the owner of the product sees the request, and only counts of customers',
    async () => {
      const page = await open(`${desk.url}/hq`);
      // Signing in leads back to where the person wanted to go.
      await page.getByLabel('Email').fill(admin.email);
      await page.getByLabel('Password').fill('E2ePassw0rd2026');
      await page.getByRole('button', { name: 'Sign in' }).click();
      await page.getByText(company).waitFor();
      await page.getByText('Kunde Eins').first().waitFor();
      const text = await page.locator('body').innerText();
      if (/Geheimer Bohrer|Karla/.test(text))
        throw new Error('The console shows customer content.');
      await shot('console');
      await page.getByRole('button', { name: `Decline ${company}` }).click();
      await page.getByText(/Joined or declined: \d+/).waitFor();
      noProblems(page);
      return equal(
        sql(`select status from public.early_access_requests where company = '${company}'`),
        'declined',
        'status',
      );
    },
  );

  await step('anyone else gets "not found" and no data', async () => {
    const [owner] = org.team;
    const page = await signIn(desk.url, owner);
    await page.goto(`${desk.url}/hq`);
    await page.getByRole('heading', { name: /not found|isn’t here|doesn’t exist/i }).waitFor();
    noProblems(page);
    await refused(visitor.rpc('hq_data'), '42501');
    return refused(owner.rpc('hq_data'), 'NOT_AUTHORIZED');
  });

  await step('the form says so when someone asks too often', async () => {
    for (let i = 0; i < 12; i++) {
      await visitor.rpc('request_early_access', { p: {} }).catch(() => undefined);
    }
    const page = await open(`${site.url}/early-access`);
    await page.getByLabel('Your name').fill('Ada Anders');
    await page.getByLabel('Work email').fill('ada@example.com');
    await page.getByLabel('Company').fill('Anders');
    await page.getByRole('checkbox', { name: 'Tools' }).check();
    await page.getByRole('radio', { name: 'More' }).check();
    await page.getByRole('button', { name: 'Ask for early access' }).click();
    return page.getByText(/Too many requests right now/).innerText();
  });
});
