import { PLAN_CHANGE_TEXT, siteUrl } from '../../lib/contact';

/** How to get a bigger plan. There is no purchase screen in the app or on the web. */
export function PlanHelp({ url = siteUrl }: { url?: string | null }) {
  if (!url) return <>{PLAN_CHANGE_TEXT}</>;
  return (
    <>
      To change your plan, write to us through the form on{' '}
      <a href={url} target="_blank" rel="noreferrer" className="font-medium underline">
        the Handover website
      </a>
      .
    </>
  );
}
