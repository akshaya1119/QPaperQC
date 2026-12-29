import axios from 'axios';
import { useEffect, useState } from 'react';
import { getPendingQueue, updatePriority, type ManuscriptProcessingTransaction } from '../api/manuscriptProcessing';
import Pager from '../components/Pager';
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
  const [search, setSearch] = useState('');
  const [subjectFilter, setSubjectFilter] = useState('all');
  const [priorityFilter, setPriorityFilter] = useState<'all' | 'high' | 'default' | 'low'>('all');
  const [page, setPage] = useState(0); // 0-based
  const [pageSize, setPageSize] = useState(25);

  const loadQueue = async () => {
    setError(null);
    setLoading(true);
    try {
      const data = await getPendingQueue();
      setQueue(data);
      setDrafts(Object.fromEntries(data.map((t) => [t.transactionId, String(t.priority)])));
      setPage(0);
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

  const subjects = Array.from(new Set((queue ?? []).map((t) => t.subjectName).filter(Boolean))).sort();
  const normalizedQuery = search.trim().toLowerCase();
  const filteredQueue = (queue ?? []).filter((t) => {
    if (subjectFilter !== 'all' && t.subjectName !== subjectFilter) return false;
    if (priorityFilter === 'high' && t.priority >= 100) return false;
    if (priorityFilter === 'default' && t.priority !== 100) return false;
    if (priorityFilter === 'low' && t.priority <= 100) return false;
    if (!normalizedQuery) return true;
    return [t.transactionId, t.code, t.subjectName, t.originalFileName, t.uploadedBy, String(t.priority)]
      .some((v) => (v ?? '').toLowerCase().includes(normalizedQuery));
  });

  const totalElements = filteredQueue.length;
  const totalPages = totalElements === 0 ? 0 : Math.ceil(totalElements / pageSize);
  const currentPage = totalPages === 0 ? 0 : Math.min(page, totalPages - 1);
  const pagedQueue = filteredQueue.slice(currentPage * pageSize, currentPage * pageSize + pageSize);

  const pager = (
    <Pager
      page={currentPage}
      pageSize={pageSize}
      totalElements={totalElements}
      totalPages={totalPages}
      shown={pagedQueue.length}
      disabled={loading}
      onPageChange={(p) => setPage(Math.min(Math.max(0, p), Math.max(0, totalPages - 1)))}
      onPageSizeChange={(size) => {
        setPageSize(size);
        setPage(0);
      }}
    />
  );

  return (
    <div className="defining-priority-page">
      <div className="defining-priority-page__toolbar">
        <p className="defining-priority-page__hint">
          Every manuscript starts at priority 100. Lower the number to move it earlier in Digital
          Typing's processing order — the queue always works from the lowest number up.
        </p>
        <button
          type="button"
          className={`defining-priority-page__refresh-btn${loading ? ' is-spinning' : ''}`}
          onClick={loadQueue}
          disabled={loading}
          title={loading ? 'Refreshing…' : 'Refresh'}
          aria-label="Refresh"
        >
          <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <path d="M21 12a9 9 0 1 1-2.64-6.36L21 8" />
            <polyline points="21 3 21 8 16 8" />
          </svg>
          <span>{loading ? 'Refreshing…' : 'Refresh'}</span>
        </button>
      </div>

      {error && <p className="login-form__error">{error}</p>}

      {queue && (
        <div className="defining-priority-page__results">
          {queue.length === 0 ? (
            <p className="group-search-results__empty">No manuscripts are waiting to be processed.</p>
          ) : (
            <>
              <div className="defining-priority-page__filter-bar">
                <div className="defining-priority-page__search-wrap">
                  <svg className="defining-priority-page__search-icon" viewBox="0 0 24 24" aria-hidden="true">
                    <path
                      fill="none"
                      stroke="currentColor"
                      strokeWidth="2"
                      strokeLinecap="round"
                      strokeLinejoin="round"
                      d="M21 21l-4.35-4.35M10.5 18a7.5 7.5 0 1 1 0-15 7.5 7.5 0 0 1 0 15z"
                    />
                  </svg>
                  <input
                    type="search"
                    className="defining-priority-page__search"
                    value={search}
                    onChange={(e) => {
                      setSearch(e.target.value);
                      setPage(0);
                    }}
                    placeholder="Search (ID, code, subject, file, user, priority)…"
                  />
                </div>
                <select
                  className="defining-priority-page__filter-select"
                  value={subjectFilter}
                  onChange={(e) => {
                    setSubjectFilter(e.target.value);
                    setPage(0);
                  }}
                  aria-label="Filter by subject"
                >
                  <option value="all">All subjects</option>
                  {subjects.map((subject) => (
                    <option key={subject} value={subject}>
                      {subject}
                    </option>
                  ))}
                </select>
                <select
                  className="defining-priority-page__filter-select"
                  value={priorityFilter}
                  onChange={(e) => {
                    setPriorityFilter(e.target.value as 'all' | 'high' | 'default' | 'low');
                    setPage(0);
                  }}
                  aria-label="Filter by priority"
                >
                  <option value="all">All priorities</option>
                  <option value="high">High (&lt; 100)</option>
                  <option value="default">Default (100)</option>
                  <option value="low">Low (&gt; 100)</option>
                </select>
                {(search || subjectFilter !== 'all' || priorityFilter !== 'all') && (
                  <button
                    type="button"
                    className="login-form__toggle-password defining-priority-page__clear-btn"
                    onClick={() => {
                      setSearch('');
                      setSubjectFilter('all');
                      setPriorityFilter('all');
                      setPage(0);
                    }}
                  >
                    Clear
                  </button>
                )}
              </div>
              {filteredQueue.length === 0 ? (
                <p className="group-search-results__empty">No manuscripts match the current search.</p>
              ) : (
                <>
                  {pager}
                  <table className="group-table defining-priority-page__table">
                    <thead>
                      <tr>
                        <th>S.N.</th>
                        <th>Transaction ID</th>
                        <th>Code</th>
                        <th>Subject</th>
                        <th>File</th>
                        <th>Received by</th>
                        <th>Received at</th>
                        <th>Priority</th>
                        <th>Action</th>
                      </tr>
                    </thead>
                    <tbody>
                      {pagedQueue.map((t, index) => (
                        <tr key={t.transactionId}>
                          <td>{currentPage * pageSize + index + 1}</td>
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
                              className="defining-priority-page__action-icon-btn"
                              onClick={() => handleSave(t.transactionId)}
                              disabled={savingId === t.transactionId}
                              title={savingId === t.transactionId ? 'Saving…' : 'Save priority'}
                              aria-label="Save priority"
                            >
                              {savingId === t.transactionId ? (
                                '…'
                              ) : (
                                <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                                  <path d="M19 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h11l5 5v11a2 2 0 0 1-2 2z" />
                                  <polyline points="17 21 17 13 7 13 7 21" />
                                  <polyline points="7 3 7 8 15 8" />
                                </svg>
                              )}
                            </button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                  {pager}
                </>
              )}
            </>
          )}
        </div>
      )}
    </div>
  );
}
