import type { DeskApi } from './api';

/** True in the public sample: no sign-in, no network, made-up data. */
export const DEMO = import.meta.env.VITE_DEMO === '1';

let client: Promise<DeskApi> | null = null;

/** The real API or the sample, each in its own chunk, so neither carries the other's code. */
export function deskApi(): Promise<DeskApi> {
  client ??=
    import.meta.env.VITE_DEMO === '1'
      ? Promise.all([import('./demoApi'), import('./demoData')]).then(([demo, sample]) =>
          demo.createDemoApi(sample.demoData(demo.demoScenario()), 140),
        )
      : import('./supabaseApi').then((m) => m.supabaseApi);
  // A chunk that failed to load is asked for again next time.
  client.catch(() => (client = null));
  return client;
}
