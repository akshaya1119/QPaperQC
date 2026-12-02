import type { TransactionLog } from '../api/transactionLogs';
import { relativeTime } from '../utils/relativeTime';

interface Props {
  title: string;
  history: TransactionLog[];
  onClose: () => void;
}

export default function VersionHistoryModal({ title, history, onClose }: Props) {
  const totalVersions = history.length;

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal modal--wide" onClick={(e) => e.stopPropagation()}>
        <div className="modal__header">
          <h2>{title}</h2>
          <button type="button" className="modal__close" onClick={onClose} aria-label="Close">
            ×
          </button>
        </div>

        <p className="modal__hint">Never deleted — every edit created a new version.</p>

        <div>
          {history.map((entry, index) => {
            const version = totalVersions - index;
            return (
              <div key={entry.id} className="version-history__entry">
                <div className="version-history__entry-top">
                  <span className="version-pill">v{version}</span>
                  <strong>{entry.changeType === 'ADD' ? 'Created' : 'Edited'}</strong>
                  <span className="version-history__entry-meta">by {entry.changedByUsername}</span>
                </div>
                <span className="version-history__entry-meta">
                  {new Date(entry.changedAt).toLocaleString()} · {relativeTime(entry.changedAt)}
                </span>
              </div>
            );
          })}
        </div>
      </div>
    </div>
  );
}
