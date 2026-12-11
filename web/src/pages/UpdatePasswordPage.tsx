import { useState, type SubmitEvent } from 'react';
import { Link, useNavigate } from 'react-router';
import { useAuth } from '../auth/AuthContext';
import { Button } from '../components/Button';
import { TextField } from '../components/Field';
import { Alert, ErrorAlert } from '../components/Alert';
import { FullPageSpinner } from '../components/FullPage';
import { AuthLayout } from './AuthLayout';
import { MIN_PASSWORD_LENGTH } from '../lib/validation';

export default function UpdatePasswordPage() {
  const auth = useAuth();
  const navigate = useNavigate();
  const [password, setPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [errors, setErrors] = useState<{ password?: string; confirm?: string }>({});
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  if (auth.status === 'loading') return <FullPageSpinner />;

  if (auth.status === 'signedOut') {
    return (
      <AuthLayout title="Link expired">
        <Alert tone="warning" title="This reset link is no longer valid">
          Reset links work once and expire after a short time.{' '}
          <Link to="/reset-password" className="font-medium underline">
            Request a new link
          </Link>
          .
        </Alert>
      </AuthLayout>
    );
  }

  async function handleSubmit(event: SubmitEvent) {
    event.preventDefault();
    const found: typeof errors = {};
    if (password.length < MIN_PASSWORD_LENGTH)
      found.password = `Use at least ${MIN_PASSWORD_LENGTH} characters.`;
    if (confirm !== password) found.confirm = 'The passwords don’t match.';
    setErrors(found);
    setSubmitError(null);
    if (found.password || found.confirm) return;
    setBusy(true);
    try {
      await auth.updatePassword(password);
      void navigate('/', { replace: true });
    } catch (e) {
      setSubmitError(e);
    } finally {
      setBusy(false);
    }
  }

  return (
    <AuthLayout title="Choose a new password" subtitle="You’ll use it in the app and on the web.">
      <form noValidate onSubmit={handleSubmit} className="space-y-5">
        {submitError != null && <ErrorAlert error={submitError} />}
        <TextField
          label="New password"
          type="password"
          autoComplete="new-password"
          required
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          error={errors.password}
          hint={`At least ${MIN_PASSWORD_LENGTH} characters.`}
        />
        <TextField
          label="Confirm new password"
          type="password"
          autoComplete="new-password"
          required
          value={confirm}
          onChange={(e) => setConfirm(e.target.value)}
          error={errors.confirm}
        />
        <Button type="submit" className="w-full" loading={busy}>
          Save password
        </Button>
      </form>
    </AuthLayout>
  );
}
