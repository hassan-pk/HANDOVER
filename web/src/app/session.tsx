import { lazy } from 'react';
import { AuthProvider } from '../auth/AuthProvider';
import { OrgProvider } from '../org/OrgProvider';

// The sample signs nobody in. Vite drops the unused half of each line from the build.
const DEMO = import.meta.env.VITE_DEMO === '1';

export const Session = DEMO
  ? lazy(() => import('./demo/DemoSession').then((m) => ({ default: m.DemoSession })))
  : AuthProvider;
export const Organization = DEMO
  ? lazy(() => import('./demo/DemoSession').then((m) => ({ default: m.DemoOrganization })))
  : OrgProvider;
