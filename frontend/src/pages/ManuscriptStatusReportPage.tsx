import { useState, type FormEvent } from 'react';
import {
  getManuscriptStatusReport,
  type ManuscriptProcessingTransaction,
} from '../api/manuscriptProcessing';
import { useAuth } from '../auth/AuthContext';
import ManuscriptLogDetailModal from '../components/ManuscriptLogDetailModal';
import Pager from '../components/Pager';
import './ManuscriptStatusReportPage.css';

/**
 * Reports → "Manuscript Status" — search across every manuscript's status by name, received
 * date range, processed date range, and who processed it; select a result to view its extracted
 * questions on screen or download the Excel (reuses the same detail modal as Manuscript Log).
 */
export default function ManuscriptStatusReportPage() {
  const { user } = useAuth();
  const isOperator = user?.role === 'OPERATOR';

  const [fileName, setFileName] = useState('');
  const [receivedFromDate, setReceivedFromDate] = useState('');
  const [receivedToDate, setReceivedToDate] = useState('');
  const [processedBy, setProcessedBy] = useState('');
  const [processedFromDate, setProcessedFromDate] = useState('');
  const [processedToDate, setProcessedToDate] = useState('');

  const [results, setResults] = useState<ManuscriptProcessingTransaction[] | null>(null);
  const [tableSearch, setTableSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('all');
  const [receivedByFilter, setReceivedByFilter] = useState('all');
  const [processedByFilter, setProcessedByFilter] = useState('all');
  const [page, setPage] = useState(0); // 0-based
  const [pageSize, setPageSize] = useState(25);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [selected, setSelected] = useState<ManuscriptProcessingTransaction | null>(null);

  const handleSearch = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setLoading(true);

    try {
      const data = await getManuscriptStatusReport({
        fileName: fileName || undefined,
        receivedFromDate: receivedFromDate || undefined,
        receivedToDate: receivedToDate || undefined,
        processedBy: isOperator ? undefined : processedBy || undefined,
        processedFromDate: processedFromDate || undefined,
        processedToDate: processedToDate || undefined,
      });
      setResults(data);
      setTableSearch('');
      setStatusFilter('all');
      setReceivedByFilter('all');
      setProcessedByFilter('all');
      setPage(0);
    } catch {
      setError('Could not load the manuscript status report');
    } finally {
      setLoading(false);
    }
  };

  const handleReset = () => {
    setFileName('');
    setReceivedFromDate('');
    setReceivedToDate('');
    setProcessedBy('');
    setProcessedFromDate('');
    setProcessedToDate('');
    setResults(null);
    setTableSearch('');
    setStatusFilter('all');
    setReceivedByFilter('all');
    setProcessedByFilter('all');
    setPage(0);
    setError(null);
  };

  const statuses = Array.from(new Set((results ?? []).map((t) => t.status).filter(Boolean))).sort();
  const receivedUsers = Array.from(new Set((results ?? []).map((t) => t.uploadedBy).filter(Boolean))).sort();
  const processedUsers = Array.from(new Set((results ?? []).map((t) => t.processingStartedBy).filter((v): v is string => !!v))).sort();
  const normalizedTableQuery = tableSearch.trim().toLowerCase();
  const filteredResults = (results ?? []).filter((t) => {
    if (statusFilter !== 'all' && t.status !== statusFilter) return false;
    if (receivedByFilter !== 'all' && t.uploadedBy !== receivedByFilter) return false;
    if (processedByFilter !== 'all' && t.processingStartedBy !== processedByFilter) return false;
    if (!normalizedTableQuery) return true;
    return [t.transactionId, t.originalFileName, t.code, t.status, t.uploadedBy, t.processingStartedBy]
      .some((v) => (v ?? '').toLowerCase().includes(normalizedTableQuery));
  });

  const totalElements = filteredResults.length;
  const totalPages = totalElements === 0 ? 0 : Math.ceil(totalElements / pageSize);
  const currentPage = totalPages === 0 ? 0 : Math.min(page, totalPages - 1);
  const pagedResults = filteredResults.slice(currentPage * pageSize, currentPage * pageSize + pageSize);

  const pager = (
    <Pager
      page={currentPage}
      pageSize={pageSize}
      totalElements={totalElements}
      totalPages={totalPages}
      shown={pagedResults.length}
      disabled={loading}
      onPageChange={(p) => setPage(Math.min(Math.max(0, p), Math.max(0, totalPages - 1)))}
      onPageSizeChange={(size) => {
        setPageSize(size);
        setPage(0);
      }}
    />
  );

  return (
    <div className="manuscript-status-report-page">
      <form className="manuscript-status-report-page__filters" onSubmit={handleSearch}>
        <label className="login-form__field">
          <span>Manuscript name</span>
          <input value={fileName} onChange={(e) => setFileName(e.target.value)} placeholder="Any file" />
        </label>

        <label className="login-form__field">
          <span>Received from</span>
          <input type="date" value={receivedFromDate} onChange={(e) => setReceivedFromDate(e.target.value)} />
        </label>

        <label className="login-form__field">
          <span>Received to</span>
          <input type="date" value={receivedToDate} onChange={(e) => setReceivedToDate(e.target.value)} />
        </label>

        <label className="login-form__field">
          <span>Processed from</span>
          <input type="date" value={processedFromDate} onChange={(e) => setProcessedFromDate(e.target.value)} />
        </label>

        <label className="login-form__field">
          <span>Processed to</span>
          <input type="date" value={processedToDate} onChange={(e) => setProcessedToDate(e.target.value)} />
        </label>

        {!isOperator && (
          <label className="login-form__field">
            <span>Processed by</span>
            <input value={processedBy} onChange={(e) => setProcessedBy(e.target.value)} placeholder="Any user" />
          </label>
        )}

        <div className="manuscript-status-report-page__actions">
          <button type="submit" className="login-form__submit" disabled={loading}>
            {loading ? 'Searching…' : 'Search'}
          </button>
          <button type="button" className="login-form__toggle-password" onClick={handleReset}>
            Reset
          </button>
        </div>
      </form>

      {error && <p className="login-form__error">{error}</p>}

      {results !== null && (
        <div className="manuscript-status-report-page__results">
          {results.length === 0 ? (
            <p className="group-search-results__empty">No matching manuscripts found.</p>
          ) : (
            <>
              <div className="manuscript-status-report-page__table-toolbar">
                <div className="manuscript-status-report-page__search-wrap">
                  <svg className="manuscript-status-report-page__search-icon" viewBox="0 0 24 24" aria-hidden="true">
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
                    className="manuscript-status-report-page__table-search"
                    value={tableSearch}
                    onChange={(e) => {
                      setTableSearch(e.target.value);
                      setPage(0);
                    }}
                    placeholder="Search in table (ID, file, code, status, user)…"
                  />
                </div>
                <select
                  className="manuscript-status-report-page__filter-select"
                  value={statusFilter}
                  onChange={(e) => {
                    setStatusFilter(e.target.value);
                    setPage(0);
                  }}
                  aria-label="Filter by status"
                >
                  <option value="all">All statuses</option>
                  {statuses.map((s) => (
                    <option key={s} value={s}>
                      {s}
                    </option>
                  ))}
                </select>
                {!isOperator && (
                  <>
                    <select
                      className="manuscript-status-report-page__filter-select"
                      value={receivedByFilter}
                      onChange={(e) => {
                        setReceivedByFilter(e.target.value);
                        setPage(0);
                      }}
                      aria-label="Filter by received by"
                    >
                      <option value="all">All received by</option>
                      {receivedUsers.map((u) => (
                        <option key={u} value={u}>
                          {u}
                        </option>
                      ))}
                    </select>
                    <select
                      className="manuscript-status-report-page__filter-select"
                      value={processedByFilter}
                      onChange={(e) => {
                        setProcessedByFilter(e.target.value);
                        setPage(0);
                      }}
                      aria-label="Filter by processed by"
                    >
                      <option value="all">All processed by</option>
                      {processedUsers.map((u) => (
                        <option key={u} value={u}>
                          {u}
                        </option>
                      ))}
                    </select>
                  </>
                )}
                {(tableSearch || statusFilter !== 'all' || receivedByFilter !== 'all' || processedByFilter !== 'all') && (
                  <button
                    type="button"
                    className="login-form__toggle-password manuscript-status-report-page__clear-btn"
                    onClick={() => {
                      setTableSearch('');
                      setStatusFilter('all');
                      setReceivedByFilter('all');
                      setProcessedByFilter('all');
                      setPage(0);
                    }}
                  >
                    Clear
                  </button>
                )}
              </div>
              {filteredResults.length === 0 ? (
                <p className="group-search-results__empty">No manuscripts match the current filter.</p>
              ) : (
                <>
                  {pager}
                  <table className="group-table manuscript-status-report-page__table">
                    <thead>
                      <tr>
                        <th>S.N.</th>
                        <th>Transaction ID</th>
                        <th>Manuscript Name</th>
                        <th>Code</th>
                        <th>Status</th>
                        <th>Received by</th>
                        <th>Received at</th>
                        <th>Processed by</th>
                        <th>Processed at</th>
                      </tr>
                    </thead>
                    <tbody>
                      {pagedResults.map((t, index) => (
                        <tr
                          key={t.transactionId}
                          className="group-table__row--clickable"
                          onClick={() => setSelected(t)}
                        >
                          <td>{currentPage * pageSize + index + 1}</td>
                          <td className="dashboard-page__mono">{t.transactionId}</td>
                          <td>{t.originalFileName}</td>
                          <td>{t.code}</td>
                          <td>{t.status}</td>
                          <td>{t.uploadedBy}</td>
                          <td>{new Date(t.createdAt).toLocaleString()}</td>
                          <td>{t.processingStartedBy ?? '—'}</td>
                          <td>{t.processingStartedAt ? new Date(t.processingStartedAt).toLocaleString() : '—'}</td>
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

      {selected && <ManuscriptLogDetailModal transaction={selected} onClose={() => setSelected(null)} />}
    </div>
  );
}
