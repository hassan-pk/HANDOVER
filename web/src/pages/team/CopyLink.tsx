import { useId, useState } from 'react';
import { Button } from '../../components/Button';
import { Icon } from '../../components/Icon';

/** A read-only link with a Copy button (the share-link fallback for invitations). */
export function CopyLink({ label, link, hint }: { label: string; link: string; hint?: string }) {
  const id = useId();
  const [copied, setCopied] = useState(false);
  return (
    <div>
      <label htmlFor={id} className="mb-1.5 block text-[15px] font-medium text-ink">
        {label}
      </label>
      <div className="flex gap-2">
        <input
          id={id}
          readOnly
          value={link}
          onFocus={(e) => e.target.select()}
          className="h-12 min-w-0 flex-1 rounded-lg border border-outline bg-surface-variant px-3 font-mono text-[15px] text-ink"
        />
        <Button
          variant="secondary"
          onClick={() => {
            navigator.clipboard.writeText(link).then(
              () => setCopied(true),
              () => setCopied(false),
            );
          }}
        >
          <Icon name={copied ? 'check' : 'copy'} className="size-4" />
          {copied ? 'Copied' : 'Copy'}
        </Button>
      </div>
      <p className="mt-1.5 text-sm text-ink-muted" aria-live="polite">
        {copied ? 'Link copied to the clipboard. ' : ''}
        {hint}
      </p>
    </div>
  );
}
