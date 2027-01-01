import { useDesk } from '../../../desk/deskContext';
import { ManagerToday } from './ManagerToday';
import { MemberToday } from './MemberToday';
import { Welcome } from './Welcome';

/** The start of the day: what needs a decision for managers, what they hold for members. */
export default function TodayPage() {
  const { data, canManage } = useDesk();
  if (!canManage) return <MemberToday />;
  return data.items.length === 0 && data.companies.length === 0 && data.journeys.length === 0 ? (
    <Welcome />
  ) : (
    <ManagerToday />
  );
}
