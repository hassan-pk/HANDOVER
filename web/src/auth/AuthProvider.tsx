import { useEffect, useMemo, useState, type ReactNode } from 'react';
import type { Session } from '@supabase/supabase-js';
import { useQueryClient } from '@tanstack/react-query';
import { getSupabase } from '../lib/supabase';
import { AppError } from '../lib/errors';
import { SignOutFailed } from './SignOutFailed';
import { AuthContext, type AuthState } from './AuthContext';

export function AuthProvider({ children }: { children: ReactNode }) {
  const supabase = getSupabase();
  const queryClient = useQueryClient();
  const [session, setSession] = useState<Session | null>(null);
  const [status, setStatus] = useState<AuthState['status']>('loading');
  const [recovering, setRecovering] = useState(false);
  const [signOutError, setSignOutError] = useState<unknown>(null);

  useEffect(() => {
    let active = true;
    void supabase.auth.getSession().then(({ data }) => {
      if (!active) return;
      setSession(data.session);
      setStatus(data.session ? 'signedIn' : 'signedOut');
    });
    const { data } = supabase.auth.onAuthStateChange((event, next) => {
      setSession(next);
      setStatus(next ? 'signedIn' : 'signedOut');
      if (event === 'PASSWORD_RECOVERY') setRecovering(true);
      if (event === 'SIGNED_OUT') {
        setRecovering(false);
        setSignOutError(null);
        queryClient.clear();
      }
    });
    return () => {
      active = false;
      data.subscription.unsubscribe();
    };
  }, [supabase, queryClient]);

  const value = useMemo<AuthState>(
    () => ({
      status,
      session,
      user: session?.user ?? null,
      recovering,
      async signIn(email, password) {
        const { error } = await supabase.auth.signInWithPassword({
          email: email.trim(),
          password,
        });
        if (error) throw new AppError(error);
      },
      async signOut() {
        setSignOutError(null);
        // Reported here, once, so no button that signs out can fail silently.
        try {
          const { error } = await supabase.auth.signOut();
          if (error) setSignOutError(error);
        } catch (error) {
          setSignOutError(error);
        }
      },
      async requestPasswordReset(email) {
        const redirectTo = `${window.location.origin}/reset-password/update`;
        const { error } = await supabase.auth.resetPasswordForEmail(email.trim(), {
          redirectTo,
        });
        if (error) throw new AppError(error);
      },
      async updatePassword(password) {
        const { error } = await supabase.auth.updateUser({ password });
        if (error) throw new AppError(error);
        setRecovering(false);
      },
    }),
    [status, session, recovering, supabase],
  );

  return (
    <AuthContext.Provider value={value}>
      {children}
      {signOutError != null && (
        <SignOutFailed
          error={signOutError}
          onRetry={value.signOut}
          onLocal={async () => {
            // Forgets the session on this device first, so it also works offline.
            await supabase.auth.signOut({ scope: 'local' }).catch(() => undefined);
          }}
          onClose={() => setSignOutError(null)}
        />
      )}
    </AuthContext.Provider>
  );
}
