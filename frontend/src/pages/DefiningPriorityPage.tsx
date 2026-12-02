import axios from 'axios';
import { useEffect, useState } from 'react';
import { getPendingQueue, updatePriority, type ManuscriptProcessingTransaction } from '../api/manuscriptProcessing';
import './DefiningPriorityPage.css';

/**
 * Step 3 of 4 (Defining Priority) — Administrator ranks the pending queue. Every manuscript
 * starts at priority 100; a lower number moves it earlier in Digital Typing's processing order.
 */
export default function DefiningPriorityPage() {
  const [queue, setQueue] = useState<ManuscriptProcessingTransaction[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [drafts, setDrafts] = useState<Record<string, string>>({});
  const [savingId, setSavingId] = useState<string | null>(null);
  const [rowError, setRowError] = useState<Record<string, string>>({});

  const loadQueue = async () => {
    setError(null);
    setLoading(true);
    try {
      const data = await getPendingQueue();
      setQueue(data);
      setDrafts(Object.fromEntries(data.map((t) => [t.transactionId, String(t.priority)])));
    } catch {
      setError('Could not load the pending manuscript queue');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadQueue();
  }, []);

  const handleSave = async (transactionId: string) => {
    const draft = drafts[transactionId];
    const parsed = Number(draft);
    if (!draft || Number.isNaN(parsed) || !Number.isInteger(parsed)) {
      setRowError((prev) => ({ ...prev, [transactionId]: 'Enter a whole number' }));
      return;
    }

    setRowError((prev) => ({ ...prev, [transactionId]: '' }));
    setSavingId(transactionId);
    try {
      const updated = await updatePriority(transactionId, parsed);
      setQueue((prev) =>
        (prev ?? [])
          .map((t) => (t.transactionId === transactionId ? updated : t))
          .sort((a, b) => a.priority - b.priority || a.createdAt.localeCompare(b.createdAt)),
      );
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not save priority';
      setRowError((prev) => ({ ...prev, [transactionId]: message }));
    } finally {
      setSavingId(null);
    }
  };

  return (
    <div className="defining-priority-page">
      <div className="defining-priority-page__toolbar">
        <p className="defining-priority-page__hint">
          Every manuscript starts at priority 100. Lower the number to move it earlier in Digital
          Typing's processing order — the queue always works from the lowest number up.
        </p>
        <button type="button" className="login-form__toggle-password" onClick={loadQueue} disabled={loading}>
          {loading ? 'Refreshing…' : 'Refresh'}
        </button>
      </div>

      {error && <p className="login-form__error">{error}</p>}

      {queue && (
        <div className="defining-priority-page__results">
          {queue.length === 0 ? (
            <p className="group-search-results__empty">No manuscripts are waiting to be processed.</p>
          ) : (
            <table className="group-table defining-priority-page__table">
              <thead>
                <tr>
                  <th>Transaction ID</th>
                  <th>Code</th>
                  <th>Subject</th>
                  <th>File</th>
                  <th>Received by</th>
                  <th>Received at</th>
                  <th>Priority</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {queue.map((t) => (
                  <tr key={t.transactionId}>
                    <td className="dashboard-page__mono">{t.transactionId}</td>
                    <td>{t.code}</td>
                    <td>{t.subjectName}</td>
                    <td>{t.originalFileName}</td>
                    <td>{t.uploadedBy}</td>
                    <td>{new Date(t.createdAt).toLocaleString()}</td>
                    <td>
                      <input
                        type="number"
                        className="defining-priority-page__priority-input"
                        value={drafts[t.transactionId] ?? ''}
                        onChange={(e) =>
                          setDrafts((prev) => ({ ...prev, [t.transactionId]: e.target.value }))
                        }
                      />
                      {rowError[t.transactionId] && (
                        <div className="defining-priority-page__row-error">{rowError[t.transactionId]}</div>
                      )}
                    </td>
                    <td>
                      <button
                        type="button"
                        onClick={() => handleSave(t.transactionId)}
                        disabled={savingId === t.transactionId}
                      >
                        {savingId === t.transactionId ? 'Saving…' : 'Save'}
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      )}
    </div>
  );
}
