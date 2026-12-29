import { useState, type FormEvent } from 'react';
import {
  searchManuscriptLogsPage,
  type ManuscriptLogFilters,
  type ManuscriptProcessingTransaction,
} from '../api/manuscriptProcessing';
import { useAuth } from '../auth/AuthContext';
import ManuscriptLogDetailModal from '../components/ManuscriptLogDetailModal';
import Pager from '../components/Pager';
import './ManuscriptLogPage.css';

export default function ManuscriptLogPage() {
  const { user } = useAuth();
  const isOperator = user?.role === 'OPERATOR';

  const [uploadedBy, setUploadedBy] = useState('');
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const [fileName, setFileName] = useState('');
  const [code, setCode] = useState('');

  const [results, setResults] = useState<ManuscriptProcessingTransaction[] | null>(null);
  const [tableSearch, setTableSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState('all');
  const [subjectFilter, setSubjectFilter] = useState('all');
  const [userFilter, setUserFilter] = useState('all');
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [selected, setSelected] = useState<ManuscriptProcessingTransaction | null>(null);

  // Paging: the search that was run is remembered, so editing a filter box does not change which
  // records "next page" shows until Search is pressed again.
  const [applied, setApplied] = useState<ManuscriptLogFilters>({});
  const [page, setPage] = useState(0); // 0-based
  const [pageSize, setPageSize] = useState(50);
  const [totalElements, setTotalElements] = useState(0);
  const [totalPages, setTotalPages] = useState(0);

  const loadPage = async (filters: ManuscriptLogFilters, pageIndex: number, size: number) => {
    setError(null);
    setLoading(true);
    try {
      const data = await searchManuscriptLogsPage(filters, pageIndex, size);
      setResults(data.items);
      setTableSearch('');
      setStatusFilter('all');
      setSubjectFilter('all');
      setUserFilter('all');
      setPage(data.page);
      setPageSize(data.size);
      setTotalElements(data.totalElements);
      setTotalPages(data.totalPages);
    } catch {
      setError('Could not load the manuscript processing log');
    } finally {
      setLoading(false);
    }
  };

  const handleSearch = async (event: FormEvent) => {
    event.preventDefault();
    const filters: ManuscriptLogFilters = {
      uploadedBy: isOperator ? undefined : uploadedBy || undefined,
      fromDate: fromDate || undefined,
      toDate: toDate || undefined,
      fileName: fileName || undefined,
      code: code || undefined,
    };
    setApplied(filters);
    await loadPage(filters, 0, pageSize);
  };

  const goToPage = (pageIndex: number) => {
    const clamped = Math.min(Math.max(0, pageIndex), Math.max(0, totalPages - 1));
    if (clamped !== page) loadPage(applied, clamped, pageSize);
  };

  const pager = (
    <Pager
      page={page}
      pageSize={pageSize}
      totalElements={totalElements}
      totalPages={totalPages}
      shown={results?.length ?? 0}
      disabled={loading}
      onPageChange={goToPage}
      onPageSizeChange={(size) => loadPage(applied, 0, size)}
    />
  );

  const handleReset = () => {
    setUploadedBy('');
    setFromDate('');
    setToDate('');
    setFileName('');
    setCode('');
    setResults(null);
    setTableSearch('');
    setStatusFilter('all');
    setSubjectFilter('all');
    setUserFilter('all');
    setApplied({});
    setPage(0);
    setTotalElements(0);
    setTotalPages(0);
    setError(null);
  };

  const statuses = Array.from(new Set((results ?? []).map((t) => t.status).filter(Boolean))).sort();
  const subjects = Array.from(new Set((results ?? []).map((t) => t.subjectName).filter(Boolean))).sort();
  const users = Array.from(new Set((results ?? []).map((t) => t.uploadedBy).filter(Boolean))).sort();
  const normalizedTableQuery = tableSearch.trim().toLowerCase();
  const filteredResults = (results ?? []).filter((t) => {
    if (statusFilter !== 'all' && t.status !== statusFilter) return false;
    if (subjectFilter !== 'all' && t.subjectName !== subjectFilter) return false;
    if (userFilter !== 'all' && t.uploadedBy !== userFilter) return false;
    if (!normalizedTableQuery) return true;
    return [t.transactionId, t.code, t.subjectName, t.originalFileName, t.status, t.uploadedBy]
      .some((v) => (v ?? '').toLowerCase().includes(normalizedTableQuery));
  });

  return (
    <div className="manuscript-log-page">
      <form className="manuscript-log-page__filters" onSubmit={handleSearch}>
        {!isOperator && (
          <label className="login-form__field">
            <span>Processed by</span>
            <input value={uploadedBy} onChange={(e) => setUploadedBy(e.target.value)} placeholder="Any user" />
          </label>
        )}

        <label className="login-form__field">
          <span>From date</span>
          <input type="date" value={fromDate} onChange={(e) => setFromDate(e.target.value)} />
        </label>

        <label className="login-form__field">
          <span>To date</span>
          <input type="date" value={toDate} onChange={(e) => setToDate(e.target.value)} />
        </label>

        <label className="login-form__field">
          <span>File name</span>
          <input value={fileName} onChange={(e) => setFileName(e.target.value)} placeholder="Any file" />
        </label>

        <label className="login-form__field">
          <span>Code</span>
          <input value={code} onChange={(e) => setCode(e.target.value)} placeholder="Any code" />
        </label>

        <div className="manuscript-log-page__actions">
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
        <div className="manuscript-log-page__results">
          {results.length === 0 ? (
            <p className="group-search-results__empty">No matching manuscripts found.</p>
          ) : (
            <>
            <div className="manuscript-log-page__table-toolbar">
              <div className="manuscript-log-page__search-wrap">
                <svg className="manuscript-log-page__search-icon" viewBox="0 0 24 24" aria-hidden="true">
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
                  className="manuscript-log-page__table-search"
                  value={tableSearch}
                  onChange={(e) => setTableSearch(e.target.value)}
                  placeholder="Search in page (ID, code, subject, file, user)…"
                />
              </div>
              <select
                className="manuscript-log-page__status-filter"
                value={statusFilter}
                onChange={(e) => setStatusFilter(e.target.value)}
                aria-label="Filter by status"
              >
                <option value="all">All statuses</option>
                {statuses.map((status) => (
                  <option key={status} value={status}>
                    {status}
                  </option>
                ))}
              </select>
              <select
                className="manuscript-log-page__status-filter"
                value={subjectFilter}
                onChange={(e) => setSubjectFilter(e.target.value)}
                aria-label="Filter by subject"
              >
                <option value="all">All subjects</option>
                {subjects.map((subject) => (
                  <option key={subject} value={subject}>
                    {subject}
                  </option>
                ))}
              </select>
              {!isOperator && (
                <select
                  className="manuscript-log-page__status-filter"
                  value={userFilter}
                  onChange={(e) => setUserFilter(e.target.value)}
                  aria-label="Filter by user"
                >
                  <option value="all">All users</option>
                  {users.map((u) => (
                    <option key={u} value={u}>
                      {u}
                    </option>
                  ))}
                </select>
              )}
              {(tableSearch || statusFilter !== 'all' || subjectFilter !== 'all' || userFilter !== 'all') && (
                <button
                  type="button"
                  className="login-form__toggle-password manuscript-log-page__clear-btn"
                  onClick={() => {
                    setTableSearch('');
                    setStatusFilter('all');
                    setSubjectFilter('all');
                    setUserFilter('all');
                  }}
                >
                  Clear
                </button>
              )}
            </div>
            {pager}
            {filteredResults.length === 0 ? (
              <p className="group-search-results__empty">No rows on this page match the current filter.</p>
            ) : (
              <table className="group-table manuscript-log-page__table">
                <thead>
                  <tr>
                    <th>S.N.</th>
                    <th>Transaction ID</th>
                    <th>Code</th>
                    <th>Subject</th>
                    <th>File</th>
                    <th>Status</th>
                    <th>Processed by</th>
                    <th>Processed at</th>
                  </tr>
                </thead>
                <tbody>
                  {filteredResults.map((t, index) => (
                    <tr
                      key={t.transactionId}
                      className="group-table__row--clickable"
                      onClick={() => setSelected(t)}
                    >
                      <td>{page * pageSize + index + 1}</td>
                      <td className="dashboard-page__mono">{t.transactionId}</td>
                      <td>{t.code}</td>
                      <td>{t.subjectName}</td>
                      <td>{t.originalFileName}</td>
                      <td>{t.status}</td>
                      <td>{t.uploadedBy}</td>
                      <td>{new Date(t.createdAt).toLocaleString()}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
            {pager}
            </>
          )}
        </div>
      )}

      {selected && <ManuscriptLogDetailModal
          transaction={selected}
          onClose={() => setSelected(null)}
          onDeleted={(id) => {
            // The page now has one row fewer, and the totals changed: reload this page of the same search.
            setResults((current) => current && current.filter((t) => t.transactionId !== id));
            loadPage(applied, page, pageSize);
          }}
        />}
    </div>
  );
}
