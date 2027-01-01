import { Link } from 'react-router';
import { useDesk } from '../../../desk/deskContext';
import { firstName } from '../../../desk/people';
import { PageTitle, Thread } from '../../../desk/ui';

const STEPS = [
  {
    to: '/items/new',
    title: 'Add your first item',
    text: 'A laptop, a drill or a key: anything that changes hands. A list from a spreadsheet works too.',
  },
  {
    to: '/team',
    title: 'Invite your team',
    text: 'Colleagues confirm in the Handover app what they get and give back.',
  },
  {
    to: '/people?new=company',
    title: 'Add who you lend to',
    text: 'Contractors and clients sign for an item with a link, without an account.',
  },
] as const;

/** Today for an organization that has nothing in it yet. */
export function Welcome() {
  const { data } = useDesk();
  const me = firstName(data.me.name);
  return (
    <>
      <div className="contents max-lg:-mx-(--page-pad) max-lg:-mt-3 max-lg:block max-lg:rounded-b-[32px] max-lg:bg-blue max-lg:p-(--page-pad) max-lg:text-white">
        <PageTitle
          tab="Today"
          title={`Welcome, ${me}`}
          sub={
            <span className="max-lg:text-white">
              Three steps, then this page shows what needs you each day.
            </span>
          }
        />
      </div>
      <div className="grid gap-5 lg:grid-cols-2">
        <section className="flex flex-col justify-between gap-6 rounded-panel bg-blue p-6 text-white max-lg:hidden">
          <Thread from={{ name: data.me.name, me: true }} to={{ name: '?' }} item="First item" />
          <p className="text-[28px] leading-[1.15] font-bold tracking-[-0.02em] text-balance">
            Each handover links two people and an item. Both confirm, and you both have the record.
          </p>
        </section>
        <ol className="flex flex-col gap-3">
          {STEPS.map((step, i) => (
            <li key={step.to}>
              <Link
                to={step.to}
                className="flex min-h-24 items-center gap-5 rounded-panel bg-white px-5 py-5 text-ink transition-colors hover:bg-blue-50"
              >
                <span
                  aria-hidden="true"
                  className="grid size-12 shrink-0 place-items-center rounded-full bg-blue-100 text-lg font-bold"
                >
                  {i + 1}
                </span>
                <span>
                  <strong className="block text-lg font-semibold">{step.title}</strong>
                  <span className="text-ink-soft">{step.text}</span>
                </span>
              </Link>
            </li>
          ))}
        </ol>
      </div>
    </>
  );
}
