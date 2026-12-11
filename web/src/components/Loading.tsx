import { Spinner } from './Spinner';

export function LoadingBlock({ label, padding = 'py-12' }: { label: string; padding?: string }) {
  return (
    <div className={`flex justify-center ${padding} text-brand-600`}>
      <Spinner label={label} />
    </div>
  );
}
