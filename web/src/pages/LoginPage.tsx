import { Navigate, useLocation, useNavigate } from 'react-router';
import { useAuth } from '../auth/AuthContext';
import { AuthLayout } from './AuthLayout';
import { LoginForm } from './LoginForm';

export default function LoginPage() {
  const auth = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const from = (location.state as { from?: string } | null)?.from ?? '/';

  if (auth.status === 'signedIn' && !auth.recovering) return <Navigate to={from} replace />;

  return (
    <AuthLayout
      title="Sign in to Handover"
      subtitle="Use the email and password from your Handover account."
      footer={
        <div className="rounded-lg border border-outline-variant bg-surface px-4 py-3">
          <p className="font-medium text-ink">New to Handover?</p>
          <p className="mt-1">
            You can’t sign up on the web yet. Create your account in the Handover Android app, or
            accept an invitation from your organization, then sign in here with the same details.
          </p>
          <p className="mt-3 flex items-start gap-2 border-t border-outline-variant pt-3">
            <svg
              className="mt-0.5 size-4 shrink-0 text-ink"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              strokeWidth="1.8"
              strokeLinecap="round"
              aria-hidden="true"
            >
              <rect x="6" y="2.5" width="12" height="19" rx="2.5" />
              <path d="M11 18.5h2" />
            </svg>
            <span>
              <span className="font-medium text-ink">Get the Android app</span>
              <span className="text-ink-muted"> — download link coming soon.</span>
            </span>
          </p>
        </div>
      }
    >
      <LoginForm
        onSubmit={async (email, password) => {
          await auth.signIn(email, password);
          void navigate(from, { replace: true });
        }}
      />
    </AuthLayout>
  );
}
