import { ButtonLink, EmptyState, Panel } from '../../desk/ui';

/** Pages that only make sense with a real organization. */
export default function DemoElsewhere() {
  return (
    <Panel bare>
      <EmptyState
        title="This page is not part of the sample"
        art="box"
        action={
          <ButtonLink to="/" look="soft">
            Back to Today
          </ButtonLink>
        }
      >
        It works with the items, people and handovers of your own organization.
      </EmptyState>
    </Panel>
  );
}
