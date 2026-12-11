import { Link } from 'react-router';
import { EmptyState } from '../components/Card';
import { buttonClasses } from '../components/buttonStyles';

export default function NotFoundPage() {
  return (
    <EmptyState
      title="Page not found"
      action={
        <Link to="/" className={buttonClasses('secondary')}>
          Go to overview
        </Link>
      }
    >
      The link may be broken, or the page may have moved.
    </EmptyState>
  );
}
