import { createContext, useContext } from 'react';

export interface ToastMessage {
  text: string;
  /** More detail under the first line. */
  detail?: string | undefined;
  tone?: 'ok' | 'error';
  /** For example Undo. The toast closes when it is used. */
  action?: { label: string; run: () => void } | undefined;
}

export const ToastContext = createContext<((message: ToastMessage) => void) | null>(null);

/** `const toast = useToast(); toast({ text: 'Saved' })`. `useDesk().run` already does this for changes. */
export function useToast(): (message: ToastMessage) => void {
  const toast = useContext(ToastContext);
  if (!toast) throw new Error('useToast must be used inside <ToastProvider>.');
  return toast;
}
