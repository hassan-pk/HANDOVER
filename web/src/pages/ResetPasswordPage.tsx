import { useState, type SubmitEvent } from 'react';
import { Link } from 'react-router';
import { useAuth } from '../auth/AuthContext';
import { Button } from '../components/Button';
import { TextField } from '../components/Field';
import { Alert, ErrorAlert } from '../components/Alert';
import { AuthLayout } from './AuthLayout';
import { validateEmail } from '../lib/validation';

export default function ResetPasswordPage() {
  const { requestPasswordReset } = useAuth();
  const [email, setEmail] = useState('');
  const [error, setError] = useState<string | undefined>();
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [sent, setSent] = useState(false);
  const [busy, setBusy] = useState(false);

  async function handleSubmit(event: SubmitEvent) {
    event.preventDefault();
    const found = validateEmail(email);
    setError(found);
    setSubmitError(null);
    if (found) return;
    setBusy(true);
    try {
      await requestPasswordReset(email);
      setSent(true);
    } catch (e) {
      setSubmitError(e);
    } finally {
      setBusy(false);
    }
  }

  return (
    <AuthLayout
      title="Reset your password"
      subtitle="We’ll email you a link to choose a new password."
      footer={
        <Link to="/login" className="font-medium text-brand-700 hover:underline">
          ← Back to sign in
        </Link>
      }
    >
      {sent ? (
        <Alert tone="success" title="Check your inbox">
          If an account exists for {email.trim()}, a reset link is on its way. The link opens this
          dashboard so you can choose a new password.
        </Alert>
      ) : (
        <form noValidate onSubmit={handleSubmit} className="space-y-5">
          {submitError != null && <ErrorAlert error={submitError} />}
          <TextField
            label="Email"
            type="email"
            autoComplete="email"
            required
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            error={error}
          />
          <Button type="submit" className="w-full" loading={busy}>
            Send reset link
          </Button>
        </form>
      )}
    </AuthLayout>
  );
}
