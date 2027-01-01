import { Link } from 'react-router';
import { Dialog, Glyph, type GlyphName } from '../desk/ui';

const STARTS: readonly { to: string; icon: GlyphName; title: string; text: string }[] = [
  {
    to: '/loans?new=1',
    icon: 'loans',
    title: 'Lend or book an item',
    text: 'To a colleague, a contractor or a client, for certain days.',
  },
  {
    to: '/journeys?new=joiner',
    icon: 'journeys',
    title: 'Prepare someone’s first day',
    text: 'Put their items together before they start.',
  },
  {
    to: '/journeys?new=leaver',
    icon: 'handover',
    title: 'Plan someone’s last day',
    text: 'See what they hold and get it back in one meeting.',
  },
  {
    to: '/repairs?new=1',
    icon: 'repairs',
    title: 'Report a problem',
    text: 'Something is broken, missing or needs a repair.',
  },
];

/** What "New handover" leads to. The signing itself happens where the item is: on a phone. */
export function StartDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  return (
    <Dialog open={open} onClose={onClose} title="New handover">
      <div className="flex flex-col gap-2">
        {STARTS.map((start) => (
          <Link
            key={start.to}
            to={start.to}
            onClick={onClose}
            className="flex min-h-[72px] items-center gap-4 rounded-[20px] bg-canvas px-4 py-3 text-ink hover:bg-blue-50"
          >
            <span className="grid size-11 shrink-0 place-items-center rounded-[14px] bg-blue text-white">
              <Glyph name={start.icon} />
            </span>
            <span className="min-w-0">
              <strong className="block font-semibold">{start.title}</strong>
              <span className="text-[15px] text-ink-soft">{start.text}</span>
            </span>
          </Link>
        ))}
      </div>
      <p className="text-[15px] text-ink-soft">
        Is the item changing hands right now? Open the Handover app on your phone and scan its
        label. Both people confirm there.
      </p>
    </Dialog>
  );
}
