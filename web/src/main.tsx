import { StrictMode, Suspense, lazy } from 'react';
import { createRoot } from 'react-dom/client';
import './index.css';
import { supabaseConfig } from './lib/env';
import { SetupPage } from './pages/SetupPage';
import { FullPageSpinner } from './components/FullPage';

// Someone with a signing link needs neither the app nor an account, so they get only their page.
const GuestPage = lazy(() => import('./pages/guest/GuestPage'));
const forGuest = window.location.pathname.startsWith('/s/');
const demo = import.meta.env.VITE_DEMO === '1';

// The app (and supabase-js) is only loaded once the configuration is known to be usable.
const App = lazy(() => import('./app/App').then((m) => ({ default: m.App })));

const root = document.getElementById('root');
if (!root) throw new Error('Missing #root element.');

createRoot(root).render(
  <StrictMode>
    {forGuest ? (
      <Suspense fallback={<FullPageSpinner />}>
        <GuestPage />
      </Suspense>
    ) : supabaseConfig.ok || demo ? (
      <Suspense fallback={<FullPageSpinner />}>
        <App />
      </Suspense>
    ) : (
      <SetupPage missing={supabaseConfig.missing} invalid={supabaseConfig.invalid} />
    )}
  </StrictMode>,
);
