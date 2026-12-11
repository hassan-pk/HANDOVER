import { StrictMode, Suspense, lazy } from 'react';
import { createRoot } from 'react-dom/client';
import './index.css';
import { supabaseConfig } from './lib/env';
import { SetupPage } from './pages/SetupPage';
import { FullPageSpinner } from './components/FullPage';

// The app (and supabase-js) is only loaded once the configuration is known to be usable.
const App = lazy(() => import('./app/App').then((m) => ({ default: m.App })));

const root = document.getElementById('root');
if (!root) throw new Error('Missing #root element.');

createRoot(root).render(
  <StrictMode>
    {supabaseConfig.ok ? (
      <Suspense fallback={<FullPageSpinner />}>
        <App />
      </Suspense>
    ) : (
      <SetupPage missing={supabaseConfig.missing} invalid={supabaseConfig.invalid} />
    )}
  </StrictMode>,
);
