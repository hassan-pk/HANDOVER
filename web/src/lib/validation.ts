export const EMAIL_RE = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;
export const MIN_PASSWORD_LENGTH = 8;

export type LoginErrors = { email?: string; password?: string };

export function validateEmail(email: string): string | undefined {
  const trimmed = email.trim();
  if (!trimmed) return 'Enter your email address.';
  if (!EMAIL_RE.test(trimmed) || trimmed.length > 254) {
    return 'Enter a valid email address, like name@company.com.';
  }
  return undefined;
}

export function validateLogin(email: string, password: string): LoginErrors {
  const errors: LoginErrors = {};
  const emailError = validateEmail(email);
  if (emailError) errors.email = emailError;
  if (!password) errors.password = 'Enter your password.';
  return errors;
}

export type NamedItem = { id: string; name: string };
export const NAME_MAX = 80;
export const ADDRESS_MAX = 240;

/** Department / location names: 1–80 characters, unique (case-insensitive) among active rows. */
export function validateName(
  name: string,
  existing: readonly NamedItem[],
  selfId?: string,
): string | undefined {
  const trimmed = name.trim();
  if (!trimmed) return 'Enter a name.';
  if (trimmed.length > NAME_MAX) return `Use at most ${NAME_MAX} characters.`;
  if (existing.some((i) => i.id !== selfId && i.name.toLowerCase() === trimmed.toLowerCase())) {
    return 'That name is already used.';
  }
  return undefined;
}
