import { useState, type SubmitEvent } from 'react';
import { Link } from 'react-router';
import { Button } from '../components/Button';
import { TextField } from '../components/Field';
import { ErrorAlert } from '../components/Alert';
import { validateLogin, type LoginErrors } from '../lib/validation';

export function LoginForm({
  onSubmit,
}: {
  onSubmit: (email: string, password: string) => Promise<void>;
}) {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [errors, setErrors] = useState<LoginErrors>({});
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);

  async function handleSubmit(event: SubmitEvent) {
    event.preventDefault();
    const found = validateLogin(email, password);
    setErrors(found);
    setSubmitError(null);
    if (found.email || found.password) {
      document.getElementById(found.email ? 'login-email' : 'login-password')?.focus();
      return;
    }
    setBusy(true);
    try {
      await onSubmit(email, password);
    } catch (error) {
      setSubmitError(error);
    } finally {
      setBusy(false);
    }
  }

  return (
    <form noValidate onSubmit={handleSubmit} className="space-y-5" aria-label="Sign in">
      {submitError != null && <ErrorAlert error={submitError} />}
      <TextField
        id="login-email"
        label="Email"
        type="email"
        autoComplete="email"
        inputMode="email"
        required
        value={email}
        onChange={(e) => setEmail(e.target.value)}
        error={errors.email}
      />
      <div>
        <TextField
          id="login-password"
          label="Password"
          type="password"
          autoComplete="current-password"
          required
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          error={errors.password}
        />
        <div className="mt-2 text-right">
          <Link to="/reset-password" className="text-sm font-medium text-brand-700 hover:underline">
            Forgot password?
          </Link>
        </div>
      </div>
      <Button type="submit" className="w-full" loading={busy}>
        {busy ? 'Signing in…' : 'Sign in'}
      </Button>
    </form>
  );
}
