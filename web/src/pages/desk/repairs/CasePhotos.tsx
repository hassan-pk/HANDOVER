import { useAssetPhotos } from '../../../data/assets';
import { useDesk } from '../../../desk/deskContext';
import type { Case } from '../../../desk/types';

/**
 * The newest photo from before the problem and the first one since. Only what exists is shown: an
 * empty frame would look like missing proof.
 */
export function CasePhotos({ item }: { item: Case }) {
  const { organizationId } = useDesk();
  const { data: photos = [] } = useAssetPhotos(organizationId, item.assetId);
  const inOrder = photos
    .filter((p) => p.url)
    .sort((a, b) => a.createdAt.localeCompare(b.createdAt));
  const shown = [
    { label: 'Before', photo: inOrder.filter((p) => p.createdAt < item.openedAt).at(-1) },
    { label: 'After', photo: inOrder.find((p) => p.createdAt >= item.openedAt) },
  ];
  if (!shown.some(({ photo }) => photo)) return null;
  return (
    <div className="grid grid-cols-2 gap-2.5">
      {shown.map(
        ({ label, photo }) =>
          photo?.url && (
            <figure key={label}>
              <img
                src={photo.url}
                alt={`The item ${label.toLowerCase()} the problem`}
                className="aspect-[4/3] w-full rounded-[18px] bg-mist object-cover"
              />
              <figcaption className="mt-1.5 text-[15px] text-ink-soft">{label}</figcaption>
            </figure>
          ),
      )}
    </div>
  );
}
