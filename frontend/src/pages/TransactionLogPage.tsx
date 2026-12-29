import { useState, type FormEvent } from 'react';
import {
  searchTransactionLogsPage,
  type TransactionLog,
  type TransactionLogSearchParams,
} from '../api/transactionLogs';
import Pager from '../components/Pager';
import './TransactionLogPage.css';

const ENTITY_TYPES = [
  'Group',
  'User',
  'Session',
  'Exam Type Name',
  'Examination Type',
  'Program',
  'Extraction Configuration',
  'Jumbling Configuration',
  'Template Configuration',
  'Subject',
  'Template',
  'ManuscriptQc',
  'ManuscriptQcSecondPass',
  'MasterContentTransfer',
];

function formatJson(raw: string | null): string {
  if (!raw) return '—';
  try {
    return JSON.stringify(JSON.parse(raw), null, 2);
  } catch {
    return raw;
  }
}

export default function TransactionLogPage() {
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const [username, setUsername] = useState('');
  const [entityType, setEntityType] = useState('');
  const [beforeText, setBeforeText] = useState('');
  const [afterText, setAfterText] = useState('');

  const [results, setResults] = useState<TransactionLog[] | null>(null);
  const [tableSearch, setTableSearch] = useState('');
  const [typeFilter, setTypeFilter] = useState('all');
  const [entityFilter, setEntityFilter] = useState('all');
  const [userFilter, setUserFilter] = useState('all');
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  // Paging: the search that was run is remembered, so changing a filter box does not change which
  // records "next page" shows until Search is pressed again.
  const [applied, setApplied] = useState<TransactionLogSearchParams>({});
  const [page, setPage] = useState(0); // 0-based
  const [pageSize, setPageSize] = useState(50);
  const [totalElements, setTotalElements] = useState(0);
  const [totalPages, setTotalPages] = useState(0);

  const loadPage = async (params: TransactionLogSearchParams, pageIndex: number, size: number) => {
    setError(null);
    setLoading(true);
    try {
      const data = await searchTransactionLogsPage(params, pageIndex, size);
      setResults(data.items);
      setTableSearch('');
      setTypeFilter('all');
      setEntityFilter('all');
      setUserFilter('all');
      setPage(data.page);
      setPageSize(data.size);
      setTotalElements(data.totalElements);
      setTotalPages(data.totalPages);
    } catch {
      setError('Could not load transaction log');
    } finally {
      setLoading(false);
    }
  };

  const handleSearch = async (event: FormEvent) => {
    event.preventDefault();
    const params: TransactionLogSearchParams = {
      fromDate: fromDate || undefined,
      toDate: toDate || undefined,
      username: username || undefined,
      entityType: entityType || undefined,
      beforeText: beforeText || undefined,
      afterText: afterText || undefined,
    };
    setApplied(params);
    await loadPage(params, 0, pageSize);
  };

  const goToPage = (pageIndex: number) => {
    const clamped = Math.min(Math.max(0, pageIndex), Math.max(0, totalPages - 1));
    if (clamped !== page) loadPage(applied, clamped, pageSize);
  };

  const changePageSize = (size: number) => loadPage(applied, 0, size);

  const pager = (
    <Pager
      page={page}
      pageSize={pageSize}
      totalElements={totalElements}
      totalPages={totalPages}
      shown={results?.length ?? 0}
      disabled={loading}
      onPageChange={goToPage}
      onPageSizeChange={changePageSize}
    />
  );

  const handleReset = () => {
    setFromDate('');
    setToDate('');
    setUsername('');
    setEntityType('');
    setBeforeText('');
    setAfterText('');
    setResults(null);
    setTableSearch('');
    setTypeFilter('all');
    setEntityFilter('all');
    setUserFilter('all');
    setApplied({});
    setPage(0);
    setTotalElements(0);
    setTotalPages(0);
    setError(null);
  };

  const types = Array.from(new Set((results ?? []).map((r) => r.changeType).filter(Boolean))).sort();
  const entities = Array.from(new Set((results ?? []).map((r) => r.entityType).filter(Boolean))).sort();
  const users = Array.from(new Set((results ?? []).map((r) => r.changedByUsername).filter(Boolean))).sort();
  const normalizedTableQuery = tableSearch.trim().toLowerCase();
  const filteredResults = (results ?? []).filter((log) => {
    if (typeFilter !== 'all' && log.changeType !== typeFilter) return false;
    if (entityFilter !== 'all' && log.entityType !== entityFilter) return false;
    if (userFilter !== 'all' && log.changedByUsername !== userFilter) return false;
    if (!normalizedTableQuery) return true;
    return [log.changeType, log.entityType, log.recordId, log.changedByUsername, log.beforeData, log.afterData]
      .some((v) => (v ?? '').toLowerCase().includes(normalizedTableQuery));
  });

  return (
    <div className="transaction-log-page">
      <form className="transaction-log-page__filters" onSubmit={handleSearch}>
        <label className="login-form__field">
          <span>From date</span>
          <input type="date" value={fromDate} onChange={(e) => setFromDate(e.target.value)} />
        </label>

        <label className="login-form__field">
          <span>To date</span>
          <input type="date" value={toDate} onChange={(e) => setToDate(e.target.value)} />
        </label>

        <label className="login-form__field">
          <span>Username</span>
          <input value={username} onChange={(e) => setUsername(e.target.value)} placeholder="Any username" />
        </label>

        <label className="login-form__field">
          <span>What was changed</span>
          <select value={entityType} onChange={(e) => setEntityType(e.target.value)}>
            <option value="">All</option>
            {ENTITY_TYPES.map((type) => (
              <option key={type} value={type}>
                {type}
              </option>
            ))}
          </select>
        </label>

        <label className="login-form__field">
          <span>Text that was edited</span>
          <input value={beforeText} onChange={(e) => setBeforeText(e.target.value)} placeholder="Search old values" />
        </label>

        <label className="login-form__field">
          <span>Text that was updated</span>
          <input value={afterText} onChange={(e) => setAfterText(e.target.value)} placeholder="Search new values" />
        </label>

        <div className="transaction-log-page__actions">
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
        <div className="transaction-log-page__results">
          {results.length === 0 ? (
            <p className="group-search-results__empty">No matching transactions found.</p>
          ) : (
            <>
            <div className="transaction-log-page__table-toolbar">
              <div className="transaction-log-page__search-wrap">
                <svg className="transaction-log-page__search-icon" viewBox="0 0 24 24" aria-hidden="true">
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
                  className="transaction-log-page__table-search"
                  value={tableSearch}
                  onChange={(e) => setTableSearch(e.target.value)}
                  placeholder="Search in page (type, changed, record ID, user, data)…"
                />
              </div>
              <select
                className="transaction-log-page__filter-select"
                value={typeFilter}
                onChange={(e) => setTypeFilter(e.target.value)}
                aria-label="Filter by change type"
              >
                <option value="all">All types</option>
                {types.map((t) => (
                  <option key={t} value={t}>
                    {t}
                  </option>
                ))}
              </select>
              <select
                className="transaction-log-page__filter-select"
                value={entityFilter}
                onChange={(e) => setEntityFilter(e.target.value)}
                aria-label="Filter by entity"
              >
                <option value="all">All changed</option>
                {entities.map((ent) => (
                  <option key={ent} value={ent}>
                    {ent}
                  </option>
                ))}
              </select>
              <select
                className="transaction-log-page__filter-select"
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
              {(tableSearch || typeFilter !== 'all' || entityFilter !== 'all' || userFilter !== 'all') && (
                <button
                  type="button"
                  className="login-form__toggle-password transaction-log-page__clear-btn"
                  onClick={() => {
                    setTableSearch('');
                    setTypeFilter('all');
                    setEntityFilter('all');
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
              <table className="group-table transaction-log-page__table">
                <thead>
                  <tr>
                    <th>S.N.</th>
                    <th>Changed at</th>
                    <th>Type</th>
                    <th>Changed</th>
                    <th>Record ID</th>
                    <th>Changed by</th>
                    <th>Earlier data</th>
                    <th>Changed data</th>
                  </tr>
                </thead>
                <tbody>
                  {filteredResults.map((log, index) => (
                    <tr key={log.id}>
                      <td>{page * pageSize + index + 1}</td>
                      <td>{new Date(log.changedAt).toLocaleString()}</td>
                      <td>{log.changeType}</td>
                      <td>{log.entityType}</td>
                      <td className="transaction-log-page__record-id">{log.recordId}</td>
                      <td>{log.changedByUsername}</td>
                      <td>
                        <pre className="transaction-log-page__json">{formatJson(log.beforeData)}</pre>
                      </td>
                      <td>
                        <pre className="transaction-log-page__json">{formatJson(log.afterData)}</pre>
                      </td>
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
    </div>
  );
}
