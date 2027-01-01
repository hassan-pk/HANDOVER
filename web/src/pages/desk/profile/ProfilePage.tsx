import { useEffect, useMemo, useState, type ReactNode } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { useDesk } from '../../../desk/deskContext';
import {
  directory,
  holdingsOf,
  pastLoans,
  reliability,
  timeline,
  type Holding,
} from '../../../desk/derive';
import { isErased, profileHref } from '../../../desk/people';
import { shortDay } from '../../../desk/schedule';
import { loanMessage } from '../../../desk/scheduleMessages';
import type { Contact, Loan } from '../../../desk/types';
import {
  Avatar,
  Button,
  ButtonLink,
  cx,
  EmptyState,
  ExtendDialog,
  Glyph,
  ItemArt,
  MessageDialog,
} from '../../../desk/ui';
import { CONDITION_LABEL } from '../../../lib/format';
import { CompanyDialog, ContactDialog } from '../people/forms';
import { EraseContact } from './EraseContact';
import { aboutRow, plainMessage } from './about';
import { findSubject, headlineOf, introOf, type Subject } from './subject';
import { Timeline } from './Timeline';

export default function ProfilePage() {
  const { kind, id } = useParams();
  const { data } = useDesk();
  const subject = findSubject(data, kind, id);
  if (!subject) {
    return (
      <EmptyState
        title="This person or company is not here"
        action={
          <ButtonLink to="/people" look="soft">
            People and companies
          </ButtonLink>
        }
      >
        The link may be old, or the entry was removed.
      </EmptyState>
    );
  }
  // The key: notes and open dialogs belong to one person.
  return <Profile key={`${kind}-${id}`} subject={subject} id={id ?? ''} />;
}

const nameOf = (subject: Subject) =>
  subject.kind === 'company'
    ? subject.company.name
    : subject.kind === 'contact'
      ? subject.contact.name
      : subject.staff.name;

function Profile({ subject, id }: { subject: Subject; id: string }) {
  const { data } = useDesk();
  const name = nameOf(subject);
  const companyId = subject.kind === 'company' ? subject.company.id : undefined;
  const [writing, setWriting] = useState(false);
  const [extending, setExtending] = useState<Loan | null>(null);
  const [editing, setEditing] = useState(false);
  const [person, setPerson] = useState<Contact | 'new' | null>(null);

  useEffect(() => {
    document.title = `${name} · Handover Desk`;
  }, [name]);

  const row = useMemo(
    () => directory(data).find((r) => r.kind === subject.kind && r.id === id),
    [data, subject.kind, id],
  );
  const holding = row?.holding ?? holdingsOf(data, subject.ids, companyId);
  const events = timeline(data, subject.ids, companyId);
  const past = pastLoans(data, subject.ids);
  const record = reliability(past, data.today);
  const late = holding.find((h) => h.late);
  const lateLoan = late?.loan ?? null;
  const loan = lateLoan ?? holding.find((h) => h.loan)?.loan ?? null;

  // The person a message goes to: whoever has the late item, else the first with an address.
  const receiver: { name: string; email: string | null } =
    subject.kind === 'company'
      ? (subject.people.find((p) => p.id === lateLoan?.contactId && p.email) ??
        subject.people.find((p) => p.email) ??
        subject.people.find((p) => !isErased(p)) ?? { name, email: null })
      : subject.kind === 'contact'
        ? subject.contact
        : subject.staff;
  const me = subject.kind === 'staff' && subject.staff.memberId === data.me.memberId;
  const journey =
    subject.kind === 'staff'
      ? data.journeys.find((j) => j.memberId === subject.staff.memberId && !j.doneAt)
      : undefined;
  const people = subject.kind === 'company' ? subject.people.filter((p) => !isErased(p)) : [];
  const archived = subject.kind === 'company' && subject.company.archivedAt !== null;
  const tone = late ? 'bg-orange text-on-orange on-orange' : 'bg-blue text-white';

  return (
    <>
      <header
        className={cx(
          '-mx-(--page-pad) -mt-3 flex flex-col gap-6 p-(--page-pad) max-lg:rounded-b-[32px] lg:-mt-(--page-pad)',
          tone,
        )}
      >
        <div className="-mt-2 flex items-center justify-between gap-3">
          <Link
            to="/people"
            className="-ml-2 inline-flex min-h-11 items-center gap-1 rounded-xl px-2 font-semibold text-current hover:underline"
          >
            <Glyph name="back" className="size-5" weight={2.2} />
            People and companies
          </Link>
          {subject.kind !== 'staff' && (
            <button
              type="button"
              onClick={() => setEditing(true)}
              className="inline-flex min-h-11 items-center gap-2 rounded-xl px-3 font-semibold hover:bg-ink/10"
            >
              <Glyph name="edit" className="size-5" />
              Edit
            </button>
          )}
        </div>
        <div className="flex flex-wrap items-end justify-between gap-x-12 gap-y-6">
          <div className="flex min-w-0 flex-[1_1_400px] items-center gap-4 max-sm:flex-[1_1_100%] sm:gap-[22px]">
            <Avatar
              name={name}
              size={92}
              face="#FFFFFF"
              className="max-sm:size-16! max-sm:text-xl!"
            />
            <div className="min-w-0">
              <h1
                className={cx(
                  'leading-none font-extrabold text-balance [overflow-wrap:anywhere]',
                  name.length > 24
                    ? 'text-[clamp(26px,3vw,42px)] tracking-[-0.025em]'
                    : 'text-[clamp(30px,4.2vw,60px)] tracking-[-0.035em]',
                )}
              >
                {name}
              </h1>
              <p className="mt-2 text-lg leading-snug">
                {archived ? 'Archived' : introOf(subject)}
              </p>
            </div>
          </div>
          <div className="flex min-w-0 flex-[0_1_440px] flex-col gap-3.5 max-sm:flex-[1_1_100%]">
            <strong className="text-[23px] leading-[1.2] font-bold text-balance [overflow-wrap:anywhere]">
              {headlineOf(data, { holding, note: row?.note ?? '' })}
            </strong>
            <div className="flex flex-wrap gap-2.5">
              {!me && (
                <Button look={late ? 'dark' : 'white'} onClick={() => setWriting(true)}>
                  {late ? 'Send a reminder' : 'Write a message'}
                </Button>
              )}
              {journey ? (
                <ButtonLink to={`/journeys?journey=${journey.id}`} look={late ? 'white' : 'deep'}>
                  {journey.kind === 'leaver' ? 'Plan the return' : 'Finish the kit'}
                </ButtonLink>
              ) : loan ? (
                <Button look={late ? 'white' : 'deep'} onClick={() => setExtending(loan)}>
                  Extend the loan
                </Button>
              ) : (
                <ButtonLink to="/loans?new=1" look="deep">
                  Lend an item
                </ButtonLink>
              )}
            </div>
          </div>
        </div>
      </header>

      <div className="flex flex-wrap items-start gap-x-12 gap-y-9 pt-2">
        <div className="flex min-w-0 flex-[1_1_320px] flex-col gap-[34px] lg:order-2">
          <section className="flex flex-col gap-2.5">
            <h2 className="mb-1 text-[21px] font-bold">
              {me
                ? 'With you now'
                : subject.kind === 'company'
                  ? 'With them now'
                  : `With ${name.split(' ')[0] ?? name} now`}
            </h2>
            {holding.length === 0 ? (
              <p className="rounded-[22px] bg-white px-5 py-5 text-ink-soft">Nothing right now.</p>
            ) : (
              <ul className="flex flex-col gap-2.5">
                {holding.map((h) => (
                  <HeldItem key={h.item.id} holding={h} />
                ))}
              </ul>
            )}
          </section>

          {record && (
            <section className="flex flex-col gap-3.5">
              <h2 className="text-[28px] leading-[1.15] font-bold tracking-[-0.02em] text-balance">
                {record.title}
              </h2>
              <div
                role="img"
                aria-label={`The last ${past.slice(-12).length} loans, in order: ${past
                  .slice(-12)
                  .map((p) => (p.lateBy ? 'late' : 'on time'))
                  .join(', ')}`}
                className="flex gap-[7px]"
              >
                {past.slice(-12).map((p) => (
                  <span
                    key={p.loan.id}
                    className={cx(
                      'h-[42px] max-w-16 flex-1 rounded-xl',
                      p.lateBy ? 'border-4 border-orange' : 'bg-green',
                    )}
                  />
                ))}
              </div>
              <p className="text-ink-soft">{record.text}</p>
            </section>
          )}

          {subject.kind === 'company' && (
            <section>
              <div className="mb-1 flex items-center justify-between">
                <h2 className="text-[21px] font-bold">People there</h2>
                <Button look="soft" size="sm" onClick={() => setPerson('new')}>
                  Add person
                </Button>
              </div>
              {people.length === 0 && (
                <p className="py-3 text-ink-soft">
                  Nobody yet. Add the person who picks items up, so you can lend to this company.
                </p>
              )}
              <ul className="divide-y divide-line-strong">
                {people.map((p) => (
                  <li key={p.id} className="flex items-center gap-3.5 py-3.5">
                    <Avatar name={p.name} size={48} />
                    <div className="min-w-0 flex-1">
                      <p className="break-words">
                        <Link
                          to={profileHref('contact', p.id)}
                          className="font-semibold text-ink hover:underline"
                        >
                          {p.name}
                        </Link>
                        {p.title && `, ${p.title.toLowerCase()}`}
                      </p>
                      <ContactLines email={p.email} phone={p.phone} />
                    </div>
                    <button
                      type="button"
                      aria-label={`Edit ${p.name}`}
                      title={`Edit ${p.name}`}
                      onClick={() => setPerson(p)}
                      className="grid size-11 shrink-0 place-items-center rounded-[14px] text-ink-soft hover:bg-white"
                    >
                      <Glyph name="edit" className="size-5" />
                    </button>
                  </li>
                ))}
              </ul>
            </section>
          )}
          {subject.kind !== 'company' && (
            <section>
              <h2 className="mb-2 text-[21px] font-bold">Contact</h2>
              {subject.kind === 'contact' && subject.company && (
                <Link
                  to={profileHref('company', subject.company.id)}
                  className="mb-1 inline-flex min-h-11 items-center font-semibold text-blue hover:text-blue-deep"
                >
                  {subject.company.name}
                </Link>
              )}
              <ContactLines
                email={receiver.email}
                phone={subject.kind === 'contact' ? subject.contact.phone : null}
                none="No address or phone number is saved."
              />
            </section>
          )}
          {subject.kind === 'contact' && !isErased(subject.contact) && (
            <EraseContact contact={subject.contact} holds={holding.length > 0} />
          )}
          {subject.kind === 'company' && <ArchiveCompany subject={subject} holding={holding} />}
        </div>

        <Timeline events={events} about={aboutRow({ kind: subject.kind, id })} />
      </div>

      <MessageDialog
        open={writing}
        onClose={() => setWriting(false)}
        name={receiver.name}
        reminder={lateLoan !== null}
        message={
          lateLoan
            ? { ...loanMessage(data, lateLoan), to: receiver.email }
            : plainMessage(data, receiver.name, receiver.email)
        }
        about={aboutRow({ kind: subject.kind, id })}
      />
      <ExtendDialog loan={extending} onClose={() => setExtending(null)} />
      <CompanyDialog
        open={editing && subject.kind === 'company'}
        company={subject.kind === 'company' ? subject.company : undefined}
        onClose={() => setEditing(false)}
      />
      <ContactDialog
        open={(editing && subject.kind === 'contact') || person !== null}
        contact={
          subject.kind === 'contact'
            ? subject.contact
            : person && person !== 'new'
              ? person
              : undefined
        }
        companyId={companyId}
        onClose={() => {
          setEditing(false);
          setPerson(null);
        }}
      />
    </>
  );
}

function HeldItem({ holding: { item, loan, back, late } }: { holding: Holding }) {
  return (
    <li>
      <Link
        to={`/items/${item.id}`}
        className={cx(
          'flex items-center gap-4 rounded-[22px] px-5 py-[18px] text-ink transition-shadow hover:shadow-[0_0_0_2px_var(--color-blue)]',
          late ? 'bg-orange-50' : 'bg-white',
        )}
      >
        <ItemArt category={item.category} name={item.name} />
        <span className="min-w-0 flex-1">
          <strong className="block text-lg leading-tight font-semibold break-words">
            {item.name}
          </strong>
          <span className="text-ink-soft">
            {[item.tag, CONDITION_LABEL[item.condition].toLowerCase()].filter(Boolean).join(', ')}
          </span>
        </span>
        {(loan || back === 'In repair') && (
          <span
            className={cx(
              'max-w-24 text-right leading-tight',
              late ? 'font-bold text-orange-ink' : 'font-semibold',
            )}
          >
            {loan && !late && back !== 'Back today' ? (
              <>
                Back
                <br />
                {shortDay(loan.dueOn)}
              </>
            ) : (
              back
            )}
          </span>
        )}
      </Link>
    </li>
  );
}

function ContactLines({
  email,
  phone,
  none,
}: {
  email: string | null;
  phone: string | null;
  none?: string;
}): ReactNode {
  if (!email && !phone) return none ? <p className="text-ink-soft">{none}</p> : null;
  return (
    <div className="flex flex-col items-start">
      {email && (
        <a
          href={`mailto:${email}`}
          className="py-0.5 [overflow-wrap:anywhere] text-blue hover:text-blue-deep hover:underline"
        >
          {email}
        </a>
      )}
      {phone && (
        <a
          href={`tel:${phone.replace(/[^\d+]/g, '')}`}
          className="py-0.5 text-ink-soft hover:underline"
        >
          {phone}
        </a>
      )}
    </div>
  );
}

/** Hides a company from the lists. Its history stays, and it can come back. */
function ArchiveCompany({
  subject,
  holding,
}: {
  subject: Extract<Subject, { kind: 'company' }>;
  holding: Holding[];
}) {
  const { api, organizationId, run } = useDesk();
  const navigate = useNavigate();
  const [busy, setBusy] = useState(false);
  const { company } = subject;
  if (!company.archivedAt && holding.length > 0) return null;
  const save = (archivedAt: string | null) =>
    api.saveCompany(organizationId, {
      id: company.id,
      name: company.name,
      kind: company.kind,
      about: company.about,
      since: company.since,
      archivedAt,
    });
  return (
    <Button
      look="quiet"
      size="sm"
      className="self-start"
      busy={busy}
      onClick={() => {
        setBusy(true);
        const archive = !company.archivedAt;
        void run(() => save(archive ? new Date().toISOString() : null), {
          done: archive ? `${company.name} archived` : `${company.name} is back in your list`,
          ...(archive ? { undo: () => save(null) } : {}),
        }).then((result) => {
          setBusy(false);
          if (result.ok && archive) void navigate('/people');
        });
      }}
    >
      {company.archivedAt ? 'Bring this company back' : 'Archive this company'}
    </Button>
  );
}
