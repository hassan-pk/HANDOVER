import { lazy } from 'react';
import { createBrowserRouter, Navigate } from 'react-router';
import { RequireAuth, RequireRole } from './guards';
import { OrgProvider } from '../org/OrgProvider';
import { AppShell } from '../layout/AppShell';
import { RouteError } from './RouteError';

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

export function createAppRouter() {
  return createBrowserRouter([
    { path: '/login', element: <LoginPage />, errorElement: <RouteError /> },
    // Public: the landing page of invitation emails (no sign-in).
    { path: '/invite/:token', element: <InvitePage />, errorElement: <RouteError /> },
    { path: '/reset-password', element: <ResetPasswordPage />, errorElement: <RouteError /> },
    {
      path: '/reset-password/update',
      element: <UpdatePasswordPage />,
      errorElement: <RouteError />,
    },
    {
      path: '/',
      errorElement: <RouteError />,
      element: (
        <RequireAuth>
          <OrgProvider>
            <AppShell />
          </OrgProvider>
        </RequireAuth>
      ),
      children: [
        { index: true, element: <OverviewPage /> },
        { path: 'assets', element: <AssetsPage /> },
        {
          path: 'assets/new',
          element: (
            <RequireRole min="manager">
              <AssetFormPage />
            </RequireRole>
          ),
        },
        {
          path: 'assets/import',
          element: (
            <RequireRole min="manager">
              <ImportPage />
            </RequireRole>
          ),
        },
        { path: 'assets/:assetId', element: <AssetDetailPage /> },
        {
          path: 'assets/:assetId/edit',
          element: (
            <RequireRole min="manager">
              <AssetFormPage />
            </RequireRole>
          ),
        },
        {
          path: 'labels',
          element: (
            <RequireRole min="manager">
              <LabelsPage />
            </RequireRole>
          ),
        },
        { path: 'handovers', element: <HandoversPage /> },
        { path: 'handovers/:handoverId', element: <HandoverDetailPage /> },
        {
          path: 'discrepancies',
          element: (
            <RequireRole min="manager">
              <DiscrepanciesPage />
            </RequireRole>
          ),
        },
        { path: 'reports', element: <Navigate to="/reports/assets" replace /> },
        {
          path: 'reports/:kind',
          element: (
            <RequireRole min="manager">
              <ReportsPage />
            </RequireRole>
          ),
        },
        {
          path: 'analytics',
          element: (
            <RequireRole min="manager">
              <AnalyticsPage />
            </RequireRole>
          ),
        },
        { path: 'account', element: <AccountPage /> },
        { path: 'team', element: <TeamPage /> },
        { path: 'settings', element: <SettingsPage /> },
        { path: '*', element: <NotFoundPage /> },
      ],
    },
  ]);
}
