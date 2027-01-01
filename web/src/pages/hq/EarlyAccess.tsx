import { useMutation, useQueryClient } from '@tanstack/react-query';
import type { EarlyAccessRequest, HqData } from '../../desk/types';
import { friendly } from '../../lib/errors';
import { buttonLook } from '../../desk/ui/buttonLook';
import { inviteMail } from './accounts';

type Status = EarlyAccessRequest['status'];

const DONE_LABEL: Record<Exclude<Status, 'new'>, string> = {
  invited: 'Invited',
  joined: 'Joined',
  declined: 'Declined',
};

/** "Invite" opens the owner's own mail program; the status is a note to self, nothing is sent. */
export function EarlyAccess({
  requests,
  setStatus,
}: {
  requests: EarlyAccessRequest[];
  setStatus: (id: string, status: Status) => Promise<void>;
}) {
  const queryClient = useQueryClient();
  const change = useMutation({
    mutationFn: ({ id, status }: { id: string; status: Status }) => setStatus(id, status),
    onSuccess: (_, { id, status }) => {
      queryClient.setQueryData<HqData>(['hq', 'data'], (old) =>
        old
          ? { ...old, requests: old.requests.map((r) => (r.id === id ? { ...r, status } : r)) }
          : old,
      );
      void queryClient.invalidateQueries({ queryKey: ['hq', 'data'] });
    },
  });
  const waiting = requests.filter((r) => r.status === 'new').length;
  // The order stays while statuses change, so a row never jumps away under the pointer.
  const open = requests.filter((r) => r.status === 'new' || r.status === 'invited');
  const done = requests.filter((r) => r.status === 'joined' || r.status === 'declined');

  const row = (r: EarlyAccessRequest) => {
    const busy = change.isPending && change.variables.id === r.id;
    const set = (status: Status) => change.mutate({ id: r.id, status });
    return (
      <li
        key={r.id}
        className="flex flex-wrap items-center justify-between gap-x-3.5 gap-y-2 border-t border-[#b9952f] py-3"
      >
        <span className="min-w-0 flex-[1_1_180px] break-words">
          <strong className="block font-semibold">{r.company}</strong>
          <span className="block text-[15px]">
            {r.name}, {r.teamSize} people
          </span>
          {r.handsOver.length > 0 && (
            <span className="block text-[15px]">{r.handsOver.join(', ')}</span>
          )}
        </span>
        {r.status === 'new' ? (
          <span className="flex gap-1">
            <button
              type="button"
              disabled={busy}
              onClick={() => set('declined')}
              aria-label={`Decline ${r.company}`}
              className="min-h-11 rounded-[14px] px-3 font-semibold hover:bg-white/60 disabled:opacity-60"
            >
              Decline
            </button>
            <a
              href={inviteMail(r)}
              onClick={() => set('invited')}
              aria-label={`Write an invitation to ${r.company}`}
              className={buttonLook('dark', 'sm')}
            >
              Invite
            </a>
          </span>
        ) : (
          <span className="flex items-center gap-1">
            <span className="font-semibold">{DONE_LABEL[r.status]}</span>
            {r.status !== 'joined' && (
              <button
                type="button"
                disabled={busy}
                onClick={() => set('new')}
                aria-label={`Put ${r.company} back on the waiting list`}
                className="min-h-11 rounded-[14px] px-3 font-semibold underline underline-offset-4 hover:bg-white/60 disabled:opacity-60"
              >
                Undo
              </button>
            )}
          </span>
        )}
      </li>
    );
  };

  return (
    <section
      id="early"
      aria-labelledby="hq-early"
      className="bg-yellow-100 px-[clamp(20px,3vw,44px)] pt-8 pb-10"
    >
      <h2 id="hq-early" aria-live="polite" className="mb-3.5 text-[22px] leading-tight font-bold">
        {waiting > 0
          ? `${waiting} waiting for early access`
          : requests.length > 0
            ? 'Everyone has an answer'
            : 'Nobody is waiting for early access'}
      </h2>
      {change.isError && (
        <p role="alert" className="mb-3 font-semibold text-error-700">
          {friendly(change.error).title} The status was not saved.
        </p>
      )}
      {requests.length === 0 && (
        <p className="border-t border-[#b9952f] pt-3">Requests from the website appear here.</p>
      )}
      <ul className="max-h-[420px] overflow-y-auto">{open.map(row)}</ul>
      {done.length > 0 && (
        <details className="border-t border-[#b9952f]">
          <summary className="flex min-h-12 cursor-pointer items-center font-semibold">
            Joined or declined: {done.length}
          </summary>
          <ul className="max-h-[300px] overflow-y-auto">{done.map(row)}</ul>
        </details>
      )}
    </section>
  );
}
