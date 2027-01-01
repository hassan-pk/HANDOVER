import type { ReactElement } from 'react';
import { render } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter } from 'react-router';
import { DeskGate } from '../desk/DeskGate';
import { DeskProvider } from '../desk/DeskProvider';
import { createDemoApi } from '../desk/demoApi';
import { demoData } from '../desk/demoData';
import type { DeskData } from '../desk/types';
import { ToastProvider } from '../desk/ui/Toast';

/** Renders a page of the Desk on the sample company (or `data`), at the address `path`. */
export function renderDesk(ui: ReactElement, { data = demoData(), path = '/' } = {}) {
  const api = createDemoApi(data);
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const view = render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[path]}>
        <ToastProvider>
          <DeskProvider organizationId="demo" api={api}>
            <DeskGate>{ui}</DeskGate>
          </DeskProvider>
        </ToastProvider>
      </MemoryRouter>
    </QueryClientProvider>,
  );
  return { ...view, api, load: (): Promise<DeskData> => api.load('demo') };
}
