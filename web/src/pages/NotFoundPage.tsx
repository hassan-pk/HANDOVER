import { Link } from 'react-router';
import { EmptyState } from '../components/Card';
import { buttonClasses } from '../components/buttonStyles';

export default function NotFoundPage() {
  return (
    <EmptyState
      title={
        <span role="heading" aria-level={1}>
          Page not found
        </span>
      }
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
