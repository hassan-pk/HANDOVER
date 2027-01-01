import { DeskProvider } from '../desk/DeskProvider';
import { ToastProvider } from '../desk/ui/Toast';
import { useOrg } from '../org/OrgContext';
import { AppShell } from './AppShell';

/** The frame of every signed-in page, with the data of the chosen organization. */
export function DeskShell() {
  const { current } = useOrg();
  const { id } = current.organization;
  return (
    <ToastProvider>
      {/* A new key: no open dialog or message may survive the change to another organization. */}
      <DeskProvider key={id} organizationId={id}>
        <AppShell />
      </DeskProvider>
    </ToastProvider>
  );
}
