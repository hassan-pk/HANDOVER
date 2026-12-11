import { lazy } from 'react';
import { createBrowserRouter } from 'react-router';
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
const NotFoundPage = lazy(() => import('../pages/NotFoundPage'));

export function createAppRouter() {
  return createBrowserRouter([
    { path: '/login', element: <LoginPage />, errorElement: <RouteError /> },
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
        { path: 'team', element: <TeamPage /> },
        { path: 'settings', element: <SettingsPage /> },
        { path: '*', element: <NotFoundPage /> },
      ],
    },
  ]);
}
