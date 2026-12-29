import MathText from '../components/MathText';
import axios from 'axios';
import { useEffect, useRef, useState, type FormEvent } from 'react';
import {
  exportErrorReportExcel,
  exportErrorReportPdf,
  getErrorReport,
  getErrorReportManuscripts,
  type ErrorReportManuscriptSummary,
  type ErrorReportRow,
} from '../api/errorReport';
import { listPrograms, type ProgramMaster } from '../api/programs';
import { listSubjects, type SubjectMaster } from '../api/subjects';
import ManuscriptDocumentViewer, {
  type ManuscriptDocumentViewerHandle,
} from '../components/ManuscriptDocumentViewer';
import Pager from '../components/Pager';
import './ErrorReportPage.css';

type ColumnKey =
  | 'level'
  | 'questionNumber'
  | 'language'
  | 'ruleName'
  | 'category'
  | 'severity'
  | 'description'
  | 'originalText'
  | 'suggestedCorrection'
  | 'status';

const DETAIL_COLUMNS: { key: ColumnKey; label: string }[] = [
  { key: 'level', label: 'Level' },
  { key: 'questionNumber', label: 'Q#' },
  { key: 'language', label: 'Language' },
  { key: 'ruleName', label: 'Rule' },
  { key: 'category', label: 'Category' },
  { key: 'severity', label: 'Severity' },
  { key: 'description', label: 'Description' },
  { key: 'originalText', label: 'Original text' },
  { key: 'suggestedCorrection', label: 'Suggested correction' },
  { key: 'status', label: 'Status' },
];

/**
 * Reports → "Error Report" (Administrator-only) — two-step search, same "search → manuscript
 * list → click one → detail" pattern already used by Error Processing and Manuscript QC. A search
 * matching exactly one manuscript skips the list and goes straight to its error detail; matching
 * more than one shows a summary row per manuscript (with an error count and severity breakdown)
 * so Program/Subject/Manuscript/Code/Run date aren't repeated on every single error row.
 */
export default function ErrorReportPage() {
  const [programs, setPrograms] = useState<ProgramMaster[]>([]);
  const [subjects, setSubjects] = useState<SubjectMaster[]>([]);

  const [programId, setProgramId] = useState('');
  const [subjectId, setSubjectId] = useState('');
  const [manuscriptName, setManuscriptName] = useState('');
  const [runFromDate, setRunFromDate] = useState('');
  const [runToDate, setRunToDate] = useState('');

  const [manuscripts, setManuscripts] = useState<ErrorReportManuscriptSummary[] | null>(null);
  const [tableSearch, setTableSearch] = useState('');
  const [severityFilter, setSeverityFilter] = useState<'all' | 'critical' | 'high' | 'medium' | 'low'>('all');
  const [page, setPage] = useState(0); // 0-based
  const [pageSize, setPageSize] = useState(25);
  const [selected, setSelected] = useState<ErrorReportManuscriptSummary | null>(null);
  const [detailRows, setDetailRows] = useState<ErrorReportRow[] | null>(null);

  const [searching, setSearching] = useState(false);
  const [detailLoading, setDetailLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Detail-table-only controls — which columns show, and narrowing to one rule's errors. Kept
  // client-side: a single manuscript's error set is small enough that filtering an already-loaded
  // array is instant, no extra round trip needed.
  const [ruleFilter, setRuleFilter] = useState('');
  const [visibleColumns, setVisibleColumns] = useState<Set<ColumnKey>>(
    () => new Set(DETAIL_COLUMNS.map((c) => c.key)),
  );
  const [columnsMenuOpen, setColumnsMenuOpen] = useState(false);
  const columnsMenuRef = useRef<HTMLDivElement>(null);
  const [exporting, setExporting] = useState<'excel' | 'pdf' | null>(null);
  const viewerRef = useRef<ManuscriptDocumentViewerHandle>(null);

  useEffect(() => {
    listPrograms().then(setPrograms).catch(() => setPrograms([]));
    listSubjects().then(setSubjects).catch(() => setSubjects([]));
  }, []);

  useEffect(() => {
    if (!columnsMenuOpen) return;
    const handleClickOutside = (event: MouseEvent) => {
      if (columnsMenuRef.current && !columnsMenuRef.current.contains(event.target as Node)) {
        setColumnsMenuOpen(false);
      }
    };
    document.addEventListener('mousedown', handleClickOutside);
    return () => document.removeEventListener('mousedown', handleClickOutside);
  }, [columnsMenuOpen]);

  const currentFilters = () => ({
    programId: programId || undefined,
    subjectId: subjectId || undefined,
    fileName: manuscriptName || undefined,
    runFromDate: runFromDate || undefined,
    runToDate: runToDate || undefined,
  });

  const openManuscript = async (manuscript: ErrorReportManuscriptSummary) => {
    setSelected(manuscript);
    setError(null);
    setRuleFilter('');
    setDetailLoading(true);
    try {
      setDetailRows(await getErrorReport({ ...currentFilters(), transactionId: manuscript.transactionId }));
    } catch {
      setError('Could not load this manuscript\'s errors');
      setDetailRows(null);
    } finally {
      setDetailLoading(false);
    }
  };

  const handleSearch = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSelected(null);
    setDetailRows(null);
    setRuleFilter('');
    setSearching(true);
    try {
      const found = await getErrorReportManuscripts(currentFilters());
      setManuscripts(found);
      setTableSearch('');
      setSeverityFilter('all');
      setPage(0);
      if (found.length === 1) {
        await openManuscript(found[0]);
      }
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not load the error report';
      setError(message);
      setManuscripts(null);
    } finally {
      setSearching(false);
    }
  };

  const handleReset = () => {
    setProgramId('');
    setSubjectId('');
    setManuscriptName('');
    setRunFromDate('');
    setRunToDate('');
    setManuscripts(null);
    setTableSearch('');
    setSeverityFilter('all');
    setPage(0);
    setSelected(null);
    setDetailRows(null);
    setRuleFilter('');
    setError(null);
  };

  const backToResults = () => {
    setSelected(null);
    setDetailRows(null);
    setRuleFilter('');
    setError(null);
  };

  const toggleColumn = (key: ColumnKey) => {
    setVisibleColumns((prev) => {
      const next = new Set(prev);
      if (next.has(key)) {
        next.delete(key);
      } else {
        next.add(key);
      }
      return next;
    });
  };

  const showingList = manuscripts !== null && manuscripts.length > 1 && !selected;
  const normalizedTableQuery = tableSearch.trim().toLowerCase();
  const filteredManuscripts = (manuscripts ?? []).filter((m) => {
    if (
      severityFilter !== 'all' &&
      !m.severityBreakdown.some((sc) => sc.severity.toLowerCase() === severityFilter && sc.count > 0)
    ) {
      return false;
    }
    if (!normalizedTableQuery) return true;
    return [m.programName, m.subjectName, m.manuscriptName, m.code]
      .some((v) => (v ?? '').toLowerCase().includes(normalizedTableQuery));
  });

  const totalElements = filteredManuscripts.length;
  const totalPages = totalElements === 0 ? 0 : Math.ceil(totalElements / pageSize);
  const currentPage = totalPages === 0 ? 0 : Math.min(page, totalPages - 1);
  const pagedManuscripts = filteredManuscripts.slice(currentPage * pageSize, currentPage * pageSize + pageSize);

  const pager = (
    <Pager
      page={currentPage}
      pageSize={pageSize}
      totalElements={totalElements}
      totalPages={totalPages}
      shown={pagedManuscripts.length}
      disabled={searching}
      onPageChange={(p) => setPage(Math.min(Math.max(0, p), Math.max(0, totalPages - 1)))}
      onPageSizeChange={(size) => {
        setPageSize(size);
        setPage(0);
      }}
    />
  );

  // Exports exactly what's currently on screen for this one manuscript — the rule filter and
  // column-visibility toggle are both client-side, so whatever's filtered out/hidden here is left
  // out of the file too, rather than the backend silently exporting the full unfiltered set.
  const handleExport = async (format: 'excel' | 'pdf') => {
    if (!selected || !filteredRows || filteredRows.length === 0) return;
    setError(null);
    setExporting(format);
    try {
      const request = {
        manuscriptName: selected.manuscriptName,
        columns: DETAIL_COLUMNS.filter((c) => visibleColumns.has(c.key)).map((c) => c.key),
        rows: filteredRows.map((row) => ({
          level: row.level,
          questionNumber: row.questionNumber,
          language: row.language,
          ruleName: row.ruleName,
          category: row.category,
          severity: row.severity,
          description: row.description,
          originalText: row.originalText,
          suggestedCorrection: row.suggestedCorrection,
          status: row.status,
        })),
      };
      if (format === 'excel') {
        await exportErrorReportExcel(request);
      } else {
        await exportErrorReportPdf(request);
      }
    } catch {
      setError(`Could not export to ${format === 'excel' ? 'Excel' : 'PDF'}`);
    } finally {
      setExporting(null);
    }
  };

  const ruleNames = detailRows ? Array.from(new Set(detailRows.map((r) => r.ruleName))).sort() : [];
  const filteredRows = detailRows ? detailRows.filter((r) => !ruleFilter || r.ruleName === ruleFilter) : null;

  return (
    <div className="error-report-page">
      <form className="error-report-page__filters" onSubmit={handleSearch}>
        <label className="login-form__field">
          <span>Program</span>
          <select value={programId} onChange={(e) => setProgramId(e.target.value)}>
            <option value="">Any</option>
            {programs.map((p) => (
              <option key={p.programId} value={p.programId}>{p.programName}</option>
            ))}
          </select>
        </label>

        <label className="login-form__field">
          <span>Subject</span>
          <select value={subjectId} onChange={(e) => setSubjectId(e.target.value)}>
            <option value="">Any</option>
            {subjects.map((s) => (
              <option key={s.subjectId} value={s.subjectId}>{s.subjectName}</option>
            ))}
          </select>
        </label>

        <label className="login-form__field">
          <span>Manuscript name</span>
          <input value={manuscriptName} onChange={(e) => setManuscriptName(e.target.value)} placeholder="Any file" />
        </label>

        <label className="login-form__field">
          <span>Run from</span>
          <input type="date" value={runFromDate} onChange={(e) => setRunFromDate(e.target.value)} />
        </label>

        <label className="login-form__field">
          <span>Run to</span>
          <input type="date" value={runToDate} onChange={(e) => setRunToDate(e.target.value)} />
        </label>

        <div className="error-report-page__actions">
          <button type="submit" className="login-form__submit" disabled={searching}>
            {searching ? 'Searching…' : 'Search'}
          </button>
          <button type="button" className="login-form__toggle-password" onClick={handleReset}>
            Reset
          </button>
        </div>
      </form>

      {error && <p className="login-form__error">{error}</p>}

      {manuscripts !== null && manuscripts.length === 0 && (
        <p className="group-search-results__empty">No errors match this search.</p>
      )}

      {showingList && (
        <div className="error-report-page__results">
          <div className="error-report-page__results-header">
            <h3>Manuscripts</h3>
            <span className="error-report-page__count">
              {filteredManuscripts.length} of {manuscripts!.length} manuscripts — select one to see its errors
            </span>
          </div>
          <div className="error-report-page__table-toolbar">
            <div className="error-report-page__search-wrap">
              <svg className="error-report-page__search-icon" viewBox="0 0 24 24" aria-hidden="true">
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
                className="error-report-page__table-search"
                value={tableSearch}
                onChange={(e) => {
                  setTableSearch(e.target.value);
                  setPage(0);
                }}
                placeholder="Search in table (program, subject, file, code)…"
              />
            </div>
            <select
              className="error-report-page__filter-select"
              value={severityFilter}
              onChange={(e) => {
                setSeverityFilter(e.target.value as 'all' | 'critical' | 'high' | 'medium' | 'low');
                setPage(0);
              }}
              aria-label="Filter by severity"
            >
              <option value="all">All severities</option>
              <option value="critical">Has Critical</option>
              <option value="high">Has High</option>
              <option value="medium">Has Medium</option>
              <option value="low">Has Low</option>
            </select>
            {(tableSearch || severityFilter !== 'all') && (
              <button
                type="button"
                className="login-form__toggle-password error-report-page__clear-btn"
                onClick={() => {
                  setTableSearch('');
                  setSeverityFilter('all');
                  setPage(0);
                }}
              >
                Clear
              </button>
            )}
          </div>
          {filteredManuscripts.length === 0 ? (
            <p className="group-search-results__empty">No manuscripts match the current filter.</p>
          ) : (
            <>
              {pager}
              <div className="error-report-page__table-scroll">
                <table className="group-table error-report-page__list-table">
                  <thead>
                    <tr>
                      <th>S.N.</th>
                      <th>Program</th>
                      <th>Subject</th>
                      <th>Manuscript</th>
                      <th>Code</th>
                      <th>Run date</th>
                      <th>Errors</th>
                    </tr>
                  </thead>
                  <tbody>
                    {pagedManuscripts.map((m, index) => (
                      <tr
                        key={m.transactionId}
                        className="group-table__row--clickable"
                        onClick={() => openManuscript(m)}
                      >
                        <td>{currentPage * pageSize + index + 1}</td>
                        <td>{m.programName}</td>
                        <td>{m.subjectName}</td>
                        <td>{m.manuscriptName}</td>
                        <td>{m.code}</td>
                        <td>{new Date(m.runExecutedAt).toLocaleString()}</td>
                        <td>
                          <div className="error-report-page__severity-breakdown">
                            <span className="error-report-page__error-count">{m.errorCount}</span>
                            {m.severityBreakdown.map((sc) => (
                              <span
                                key={sc.severity}
                                className={`error-report-page__severity error-report-page__severity--${sc.severity.toLowerCase()}`}
                              >
                                {sc.severity}: {sc.count}
                              </span>
                            ))}
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              {pager}
            </>
          )}
        </div>
      )}

      {selected && (
        <div className="error-report-page__results">
          {manuscripts !== null && manuscripts.length > 1 && (
            <button
              type="button"
              className="login-form__toggle-password error-report-page__back"
              onClick={backToResults}
            >
              ← Back to results
            </button>
          )}
          <div className="error-report-page__results-header">
            <h3>{selected.manuscriptName}</h3>
            <span className="error-report-page__count">
              {selected.programName} · {selected.subjectName} · {selected.code} ·{' '}
              {new Date(selected.runExecutedAt).toLocaleString()}
            </span>
          </div>

          <div className="error-report-page__split">
            <div className="error-report-page__split-viewer">
              <ManuscriptDocumentViewer ref={viewerRef} transactionId={selected.transactionId} />
            </div>

            <div className="error-report-page__split-detail">
          {detailLoading ? (
            <p className="group-search-results__empty">Loading…</p>
          ) : detailRows && detailRows.length === 0 ? (
            <p className="group-search-results__empty">No errors match this search.</p>
          ) : detailRows && filteredRows ? (
            <>
              <div className="error-report-page__detail-toolbar">
                <label className="login-form__field error-report-page__rule-filter">
                  <span>Rule violated</span>
                  <select value={ruleFilter} onChange={(e) => setRuleFilter(e.target.value)}>
                    <option value="">Any rule ({detailRows.length})</option>
                    {ruleNames.map((name) => (
                      <option key={name} value={name}>
                        {name} ({detailRows.filter((r) => r.ruleName === name).length})
                      </option>
                    ))}
                  </select>
                </label>

                <div className="error-report-page__toolbar-right">
                  <div className="error-report-page__columns-picker" ref={columnsMenuRef}>
                    <button
                      type="button"
                      className="login-form__toggle-password"
                      onClick={() => setColumnsMenuOpen((prev) => !prev)}
                    >
                      Columns ▾
                    </button>
                    {columnsMenuOpen && (
                      <div className="error-report-page__columns-menu">
                        {DETAIL_COLUMNS.map((col) => (
                          <label key={col.key} className="error-report-page__columns-menu-item">
                            <input
                              type="checkbox"
                              checked={visibleColumns.has(col.key)}
                              onChange={() => toggleColumn(col.key)}
                            />
                            <span>{col.label}</span>
                          </label>
                        ))}
                      </div>
                    )}
                  </div>

                  <button
                    type="button"
                    className="login-form__toggle-password"
                    onClick={() => handleExport('excel')}
                    disabled={exporting !== null || filteredRows.length === 0}
                  >
                    {exporting === 'excel' ? 'Exporting…' : 'Export to Excel'}
                  </button>
                  <button
                    type="button"
                    className="login-form__toggle-password"
                    onClick={() => handleExport('pdf')}
                    disabled={exporting !== null || filteredRows.length === 0}
                  >
                    {exporting === 'pdf' ? 'Exporting…' : 'Export to PDF'}
                  </button>
                </div>
              </div>

              {filteredRows.length === 0 ? (
                <p className="group-search-results__empty">No errors match this rule filter.</p>
              ) : (
                <div className="error-report-page__table-scroll">
                  <table className="group-table error-report-page__table">
                    <thead>
                      <tr>
                        {visibleColumns.has('level') && <th>Level</th>}
                        {visibleColumns.has('questionNumber') && <th>Q#</th>}
                        {visibleColumns.has('language') && <th>Language</th>}
                        {visibleColumns.has('ruleName') && <th>Rule</th>}
                        {visibleColumns.has('category') && <th>Category</th>}
                        {visibleColumns.has('severity') && <th>Severity</th>}
                        {visibleColumns.has('description') && <th>Description</th>}
                        {visibleColumns.has('suggestedCorrection') && <th>Suggested correction</th>}
                        {visibleColumns.has('status') && <th>Status</th>}
                      </tr>
                    </thead>
                    <tbody>
                      {filteredRows.map((row, index) => (
                        <tr
                          key={`${row.transactionId}-${row.questionNumber ?? 'doc'}-${index}`}
                          className={row.pageNumber != null ? 'group-table__row--clickable' : undefined}
                          title={row.pageNumber != null ? `View page ${row.pageNumber} in the document` : undefined}
                          onClick={() => {
                            if (row.pageNumber != null) viewerRef.current?.jumpToPage(row.pageNumber);
                          }}
                        >
                          {visibleColumns.has('level') && (
                            <td>
                              <span
                                className={`error-report-page__level error-report-page__level--${row.level.toLowerCase()}`}
                              >
                                {row.level === 'DOCUMENT' ? 'Document' : 'Question'}
                              </span>
                            </td>
                          )}
                          {visibleColumns.has('questionNumber') && <td>{row.questionNumber ?? '—'}</td>}
                          {visibleColumns.has('language') && <td>{row.language ?? '—'}</td>}
                          {visibleColumns.has('ruleName') && <td>{row.ruleName}</td>}
                          {visibleColumns.has('category') && <td>{row.category}</td>}
                          {visibleColumns.has('severity') && (
                            <td>
                              <span className={`error-report-page__severity error-report-page__severity--${row.severity.toLowerCase()}`}>
                                {row.severity}
                              </span>
                            </td>
                          )}
                          {visibleColumns.has('description') && (
                            <td className="error-report-page__description">{row.description}</td>
                          )}
                          {visibleColumns.has('originalText') && (
                            <td>{row.originalText ? <MathText text={row.originalText} /> : '—'}</td>
                          )}
                          {visibleColumns.has('suggestedCorrection') && (
                            <td>{row.suggestedCorrection ? <MathText text={row.suggestedCorrection} /> : '—'}</td>
                          )}
                          {visibleColumns.has('status') && (
                            <td>
                              <span className={`error-report-page__status error-report-page__status--${row.status.toLowerCase()}`}>
                                {row.status}
                              </span>
                            </td>
                          )}
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </>
          ) : null}
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
