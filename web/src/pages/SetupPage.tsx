import { Logo } from '../components/Logo';

/** Shown instead of the app when the Supabase settings are missing or unsafe. */
export function SetupPage({ missing, invalid }: { missing: string[]; invalid: string[] }) {
  return (
    <div className="flex min-h-screen items-center justify-center px-6 py-12">
      <main className="w-full max-w-2xl">
        <Logo />
        <div className="mt-8 rounded-card border border-outline-variant bg-surface p-8 shadow-sm">
          <h1 className="text-2xl font-semibold tracking-tight text-ink">
            Finish setting up the dashboard
          </h1>
          <p className="mt-2 text-sm text-ink-muted">
            The dashboard needs to know which Handover backend to talk to. Add your Supabase
            project’s URL and its public <em>anon</em> key, then restart the dev server or rebuild.
          </p>

          {(missing.length > 0 || invalid.length > 0) && (
            <ul className="mt-6 space-y-2 text-sm" aria-label="Problems found">
              {missing.map((name) => (
                <li key={name} className="flex items-start gap-2 text-ink">
                  <span
                    className="mt-1.5 size-1.5 shrink-0 rounded-full bg-warning-700"
                    aria-hidden="true"
                  />
                  <span>
                    <code className="rounded bg-surface-variant px-1.5 py-0.5 font-mono text-xs">
                      {name}
                    </code>{' '}
                    is not set.
                  </span>
                </li>
              ))}
              {invalid.map((name) => (
                <li key={name} className="flex items-start gap-2 text-ink">
                  <span
                    className="mt-1.5 size-1.5 shrink-0 rounded-full bg-error-700"
                    aria-hidden="true"
                  />
                  <span>
                    <code className="rounded bg-surface-variant px-1.5 py-0.5 font-mono text-xs">
                      {name}
                    </code>{' '}
                    {name === 'VITE_SUPABASE_URL'
                      ? 'must be an http(s) URL, like https://abcd.supabase.co.'
                      : 'looks like a service-role or secret key. Use the public anon key — a secret key would bypass row-level security for everyone who opens the page.'}
                  </span>
                </li>
              ))}
            </ul>
          )}

          <ol className="mt-8 space-y-5 text-sm text-ink">
            <li>
              <p className="font-medium">
                1. Create <code className="font-mono">web/.env.local</code>
              </p>
              <pre className="mt-2 overflow-x-auto rounded-lg bg-navy-900 p-4 font-mono text-xs leading-relaxed text-navy-100">
                {`VITE_SUPABASE_URL=https://<project-ref>.supabase.co
VITE_SUPABASE_ANON_KEY=<anon public key>`}
              </pre>
              <p className="mt-2 text-ink-muted">
                Find both in the Supabase dashboard under Project Settings → API. Start from{' '}
                <code className="font-mono">web/.env.example</code>.
              </p>
            </li>
            <li>
              <p className="font-medium">2. Restart</p>
              <p className="mt-1 text-ink-muted">
                Run <code className="font-mono">npm run dev</code> again, or rebuild with{' '}
                <code className="font-mono">npm run build</code>. Settings are read at build time.
              </p>
            </li>
          </ol>

          <p className="mt-8 border-t border-outline-variant pt-5 text-xs text-ink-muted">
            Both values are public by design: every request is still checked by the database’s
            row-level security. Never use the service-role key in this app.
          </p>
        </div>
      </main>
    </div>
  );
}
