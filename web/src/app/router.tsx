import { lazy, type ReactNode } from 'react';
import { createBrowserRouter, Navigate, useLocation, type RouteObject } from 'react-router';
import { RequireAuth, RequireRole } from './guards';
import { RouteError } from './RouteError';
import { Organization } from './session';
import { DEMO } from '../desk/deskClient';
import { DeskGate } from '../desk/DeskGate';
import { DeskShell } from '../layout/DeskShell';
import { FullPageSpinner } from '../components/FullPage';

// One chunk per route.
const LoginPage = lazy(() => import('../pages/LoginPage'));
const ResetPasswordPage = lazy(() => import('../pages/ResetPasswordPage'));
const UpdatePasswordPage = lazy(() => import('../pages/UpdatePasswordPage'));
const OverviewPage = lazy(() => import('../pages/overview/OverviewPage'));
const AssetsPage = lazy(() => import('../pages/assets/AssetsPage'));
const AssetDetailPage = lazy(() => import('../pages/assets/AssetDetailPage'));
const AssetFormPage = lazy(() => import('../pages/assets/AssetFormPage'));
const LabelsPage = lazy(() => import('../pages/labels/LabelsPage'));
const TeamPage = lazy(() => import('../pages/team/TeamPage'));
const SettingsPage = lazy(() => import('../pages/settings/SettingsPage'));
const HandoversPage = lazy(() => import('../pages/handovers/HandoversPage'));
const HandoverDetailPage = lazy(() => import('../pages/handovers/HandoverDetailPage'));
const DiscrepanciesPage = lazy(() => import('../pages/discrepancies/DiscrepanciesPage'));
const ReportsPage = lazy(() => import('../pages/reports/ReportsPage'));
const AnalyticsPage = lazy(() => import('../pages/analytics/AnalyticsPage'));
const ImportPage = lazy(() => import('../pages/assets/ImportPage'));
const AccountPage = lazy(() => import('../pages/account/AccountPage'));
const NotFoundPage = lazy(() => import('../pages/NotFoundPage'));
const InvitePage = lazy(() => import('../pages/invite/InvitePage'));

const TodayPage = lazy(() => import('../pages/desk/today/TodayPage'));
const PeoplePage = lazy(() => import('../pages/desk/people/PeoplePage'));
const ProfilePage = lazy(() => import('../pages/desk/profile/ProfilePage'));
const RequestsPage = lazy(() => import('../pages/desk/requests/RequestsPage'));
const LoansPage = lazy(() => import('../pages/desk/loans/LoansPage'));
const JourneysPage = lazy(() => import('../pages/desk/journeys/JourneysPage'));
const RepairsPage = lazy(() => import('../pages/desk/repairs/RepairsPage'));
const HqPage = lazy(() => import('../pages/hq/HqPage'));
const DemoItemsPage = lazy(() => import('./demo/DemoItemsPage'));
const DemoItemPage = lazy(() => import('./demo/DemoItemPage'));
const DemoElsewhere = lazy(() => import('./demo/DemoElsewhere'));

/** /assets was the address before the Desk. Old links, bookmarks and labels keep working. */
function FromAssets() {
  const { pathname, search, hash, ...rest } = useLocation();
  const state: unknown = rest.state;
  return (
    <Navigate
      replace
      to={{ pathname: pathname.replace(/^\/assets/, '/items'), search, hash }}
      state={state}
    />
  );
}

const manager = (page: ReactNode) => <RequireRole min="manager">{page}</RequireRole>;
const desk = (page: ReactNode) => <DeskGate>{page}</DeskGate>;
const managerDesk = (page: ReactNode) => <DeskGate manager>{page}</DeskGate>;

const deskRoutes: RouteObject[] = [
  { index: true, element: desk(<TodayPage />) },
  { path: 'people', element: managerDesk(<PeoplePage />) },
  { path: 'people/:kind/:id', element: managerDesk(<ProfilePage />) },
  { path: 'requests', element: desk(<RequestsPage />) },
  { path: 'loans', element: managerDesk(<LoansPage />) },
  { path: 'journeys', element: managerDesk(<JourneysPage />) },
  { path: 'repairs', element: managerDesk(<RepairsPage />) },
];

/** These pages talk to the server themselves, so the sample has its own short versions. */
const serverRoutes: RouteObject[] = DEMO
  ? [
      { path: 'items', element: desk(<DemoItemsPage />) },
      { path: 'items/:assetId', element: desk(<DemoItemPage />) },
      ...[
        'items/*',
        'labels',
        'handovers/*',
        'discrepancies',
        'reports/*',
        'analytics',
        'overview',
        'account',
        'team',
        'settings',
      ].map((path) => ({ path, element: <DemoElsewhere /> })),
    ]
  : [
      { path: 'overview', element: <OverviewPage /> },
      { path: 'items', element: <AssetsPage /> },
      { path: 'items/new', element: manager(<AssetFormPage />) },
      { path: 'items/import', element: manager(<ImportPage />) },
      { path: 'items/:assetId', element: <AssetDetailPage /> },
      { path: 'items/:assetId/edit', element: manager(<AssetFormPage />) },
      { path: 'labels', element: manager(<LabelsPage />) },
      { path: 'handovers', element: <HandoversPage /> },
      { path: 'handovers/:handoverId', element: <HandoverDetailPage /> },
      { path: 'discrepancies', element: manager(<DiscrepanciesPage />) },
      { path: 'reports', element: <Navigate to="/reports/assets" replace /> },
      { path: 'reports/:kind', element: manager(<ReportsPage />) },
      { path: 'analytics', element: manager(<AnalyticsPage />) },
      { path: 'account', element: <AccountPage /> },
      { path: 'team', element: <TeamPage /> },
      { path: 'settings', element: <SettingsPage /> },
    ];

const signInRoutes: RouteObject[] = DEMO
  ? [
      { path: '/login', element: <Navigate to="/" replace /> },
      { path: '/hq', element: <HqPage /> },
    ]
  : [
      { path: '/login', element: <LoginPage /> },
      // Public: the landing page of invitation emails (no sign-in).
      { path: '/invite/:token', element: <InvitePage /> },
      { path: '/reset-password', element: <ResetPasswordPage /> },
      { path: '/reset-password/update', element: <UpdatePasswordPage /> },
      // The owner's console checks `platform_admins` itself and needs no organization.
      {
        path: '/hq',
        element: (
          <RequireAuth>
            <HqPage />
          </RequireAuth>
        ),
      },
    ];

export function createAppRouter() {
  return createBrowserRouter([
    {
      errorElement: <RouteError />,
      hydrateFallbackElement: <FullPageSpinner />,
      children: [
        ...signInRoutes,
        {
          path: '/',
          element: (
            <RequireAuth>
              <Organization>
                <DeskShell />
              </Organization>
            </RequireAuth>
          ),
          children: [
            {
              // A page that breaks leaves the navigation in place.
              errorElement: <RouteError inside />,
              children: [
                ...deskRoutes,
                ...serverRoutes,
                { path: 'assets/*', element: <FromAssets /> },
                { path: '*', element: <NotFoundPage /> },
              ],
            },
          ],
        },
      ],
    },
  ]);
}
