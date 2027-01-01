import { useEffect, useState } from 'react';
import type { GuestApi } from '../../desk/api';
import type { GuestView } from '../../desk/types';
import { guestApi, guestToken, isDemo } from '../../desk/guestApi';
import { readDraft } from './draft';
import { Problem } from './Problem';
import { problemOf, type ProblemKind } from './problemKind';
import { Shell } from './Shell';
import { SignForm } from './SignForm';
import { Signed } from './Signed';
import type { ReceiptData } from './receipt';
import './guest.css';

type State =
  | { step: 'loading' }
  | { step: 'problem'; kind: ProblemKind }
  | { step: 'form'; view: GuestView }
  | { step: 'signed'; receipt: ReceiptData; fresh: boolean };

/**
 * /s/<token>: someone without an account checks an item and signs for it. It needs no router, no
 * sign-in and none of the Desk, so it opens fast on a phone.
 */
export default function GuestPage({
  api = guestApi,
  path = window.location.pathname,
}: {
  api?: GuestApi;
  path?: string;
}) {
  const token = guestToken(path);
  const [state, setState] = useState<State>(
    token ? { step: 'loading' } : { step: 'problem', kind: 'invalid' },
  );
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const meta = document.createElement('meta');
    meta.name = 'robots';
    meta.content = 'noindex, nofollow';
    document.head.appendChild(meta);
    return () => meta.remove();
  }, []);

  useEffect(() => {
    if (!token) return;
    let active = true;
    api.view(token).then(
      (view) => {
        if (!active) return;
        setState(
          view.signedAt
            ? {
                step: 'signed',
                receipt: { view, signedAt: view.signedAt, own: null },
                fresh: false,
              }
            : { step: 'form', view },
        );
      },
      (error: unknown) => active && setState({ step: 'problem', kind: problemOf(error) }),
    );
    return () => {
      active = false;
    };
  }, [api, token, attempt]);

  const retry = () => {
    setState({ step: 'loading' });
    setAttempt((n) => n + 1);
  };

  const title =
    state.step === 'form'
      ? `${state.view.kind === 'out' ? 'Take over' : 'Give back'} ${state.view.itemName}`
      : state.step === 'signed'
        ? 'On record'
        : 'Sign for an item';
  useEffect(() => {
    document.title = `${title} · Handover`;
  }, [title]);

  switch (state.step) {
    case 'loading':
      return (
        <Shell demo={isDemo}>
          <div role="status" className="grid flex-1 place-items-center py-24">
            <span
              aria-hidden="true"
              className="size-12 animate-spin rounded-full border-4 border-blue-100 border-t-blue"
            />
            <span className="sr-only">Loading</span>
          </div>
        </Shell>
      );
    case 'problem':
      return (
        <Shell demo={isDemo}>
          <Problem kind={state.kind} onRetry={retry} />
        </Shell>
      );
    case 'form':
      return (
        <SignForm
          key={token}
          token={token ?? ''}
          view={state.view}
          api={api}
          demo={isDemo}
          initial={readDraft(token ?? '', state.view)}
          onSigned={(receipt) => {
            setState({ step: 'signed', receipt, fresh: receipt.own !== null });
          }}
          onProblem={(kind) => setState({ step: 'problem', kind })}
        />
      );
    case 'signed':
      return <Signed receipt={state.receipt} fresh={state.fresh} demo={isDemo} />;
  }
}
