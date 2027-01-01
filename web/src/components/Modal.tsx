import type { ReactNode } from 'react';
import { Dialog } from '../desk/ui/Dialog';

/** A modal with free content that brings its own buttons. */
export function Modal({
  open,
  title,
  description,
  onClose,
  children,
  busy = false,
}: {
  open: boolean;
  title: ReactNode;
  description?: ReactNode;
  onClose: () => void;
  children: ReactNode;
  busy?: boolean;
}) {
  return (
    <Dialog open={open} onClose={onClose} title={title} description={description} locked={busy}>
      {children}
    </Dialog>
  );
}
