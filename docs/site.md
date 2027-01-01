# The website (`site/`)

The public pages of Handover: `/`, `/it-teams`, `/pricing`, `/trust`, `/early-access`, `/privacy`, `/terms` and the 404
page. Static files built with Astro; the browser gets three small scripts (menu, film, and the form or the plan finder),
and every page can be read without them.

## Commands (in `site/`)

| Command | What it does |
|---|---|
| `npm run dev` | Local server with live changes |
| `npm run build` / `npm run preview` | Build to `dist/` / look at the result |
| `npm run lint`, `npm run typecheck`, `npm test` | The checks of CI |
| `npm run audit:pages` | Opens the built pages in Chromium at 360, 768 and 1440 px: axe, dead links, sideways scrolling, script errors. Set `CHROMIUM_PATH` to use an installed browser. |
| `npm run legal:sync` | Copies `docs/legal` into the site, without the notes for the maintainer |
| `npm run assets` | Draws `og.png` and the icons again |

## Settings

All are read at build time; `.env.example` lists them. None is secret.

| Variable | Without it |
|---|---|
| `SITE_URL` | No canonical links and no share picture. Required for `SITE_INDEX=1`. |
| `SITE_INDEX=1` | Every page says `noindex`, and the sitemap is empty. Set it in production only. |
| `LEGAL_READY=1` | Privacy and terms are marked as drafts and stay out of search engines. The build stops if it is set while a placeholder in square brackets is left. |
| `PUBLIC_DESK_URL` | "Sign in" goes to `https://handover-web-brown.vercel.app`. |
| `PUBLIC_SUPABASE_URL`, `PUBLIC_SUPABASE_ANON_KEY` | The early access form says that sending is switched off. |
| `PUBLIC_CONTACT_EMAIL` | "Contact", "Talk to us" and the security notice lead to the early access form. |

## Deploying

A Vercel project of its own with the root directory `site`. `vercel.json` sets clean addresses, caching and the security
headers. The content security policy allows connections to `https://*.supabase.co` only: add the host there if Supabase
gets an address of its own, or the form cannot send.

## Before the launch

1. **Prices:** fill in `src/config/plans.ts`. "Price announced before launch" disappears plan by plan; the switch between
   monthly and yearly appears once every price is there. Plan sizes must match `private.plan_limit`.
2. **Legal:** complete and review `docs/legal`, run `npm run legal:sync`, set `LEGAL_READY=1`.
3. **Contact:** a mailbox that somebody reads, as `PUBLIC_CONTACT_EMAIL`. Security reports have no direct way in before
   that.
4. **Desk:** when Handover Desk and guest signing are live, change "Coming next" on the home page and "Receivers need an
   account" on `/trust`.

The pages state only what the product does today, so check them when a feature changes: import limit (1,000 rows), labels
(24 to an A4 page), roles on `/trust`, Android 8 and newer.

## Film

`public/film` holds two versions of the product film (1080p, 5.0 MB; 720p, 2.8 MB). Nothing is fetched before somebody
presses play; phones, slow connections and data saving get the small one. The captions are part of the picture, and the
page tells the film in words below it.
