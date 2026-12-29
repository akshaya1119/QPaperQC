import { useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { listPrograms, type ProgramMaster } from '../api/programs';
import { listSubjects, type SubjectMaster } from '../api/subjects';
import { getEligibleForReview, getLiveStatus, type EligibleForReview, type EligibleForReviewFilters } from '../api/manuscriptQc';
import { downloadCorrectedQuestions } from '../api/manuscriptProcessing';
import { useAuth } from '../auth/AuthContext';
import Pager from '../components/Pager';
import './ManuscriptQcPage.css';

/** How often the results table refreshes itself after a search. */
const REFRESH_MS = 30_000;

const formatTime = (iso: string) =>
  new Date(iso).toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit' });

/**
 * Manuscript QC — finds manuscripts with a completed error check and opens them for review:
 * Paper QC (is every question there?) or Question QC (the errors in each question).
 */
export default function ManuscriptQcPage() {
  const [programs, setPrograms] = useState<ProgramMaster[]>([]);
  const [subjects, setSubjects] = useState<SubjectMaster[]>([]);
  const [programId, setProgramId] = useState('');
  const [subjectId, setSubjectId] = useState('');
  const [code, setCode] = useState('');
  const [fileName, setFileName] = useState('');

  const [results, setResults] = useState<EligibleForReview[] | null>(null);
  const [tableSearch, setTableSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState<'all' | 'done' | 'warn' | 'ok' | 'none'>('all');
  const [page, setPage] = useState(0); // 0-based
  const [pageSize, setPageSize] = useState(25);
  const [searchError, setSearchError] = useState<string | null>(null);
  const [searching, setSearching] = useState(false);
  /** The search on screen — each new search (even the same one again) restarts the 30 s refresh. */
  const [searched, setSearched] = useState<EligibleForReviewFilters | null>(null);
  const [updatedAt, setUpdatedAt] = useState<Date | null>(null);

  const [downloading, setDownloading] = useState<string | null>(null);
  const [downloadError, setDownloadError] = useState<string | null>(null);

  const navigate = useNavigate();
  const { user } = useAuth();
  const [searchParams] = useSearchParams();

  // Older links (?open=…) went to the in-page error review — now Question QC.
  useEffect(() => {
    const openId = searchParams.get('open');
    if (openId) navigate(`/question-qc?transaction=${encodeURIComponent(openId)}`, { replace: true });
  }, [searchParams, navigate]);

  useEffect(() => {
    listPrograms().then(setPrograms).catch(() => setPrograms([]));
    listSubjects().then(setSubjects).catch(() => setSubjects([]));
  }, []);

  const handleSearch = async () => {
    setSearchError(null);
    setSearching(true);
    const filters: EligibleForReviewFilters = {
      programId: programId || undefined,
      subjectId: subjectId || undefined,
      code: code || undefined,
      fileName: fileName || undefined,
    };
    try {
      setResults(await getEligibleForReview(filters));
      setTableSearch('');
      setStatusFilter('all');
      setPage(0);
      setSearched(filters);
      setUpdatedAt(new Date());
    } catch {
      setSearchError('Could not load manuscripts');
    } finally {
      setSearching(false);
    }
  };

  const normalizedQuery = tableSearch.trim().toLowerCase();
  const filteredResults = (results ?? []).filter((m) => {
    if (statusFilter === 'done' && !m.qcDoneAt) return false;
    if (statusFilter === 'warn' && (m.qcDoneAt || m.missingQuestions == null || m.missingQuestions <= 0)) return false;
    if (statusFilter === 'ok' && (m.qcDoneAt || m.missingQuestions == null || m.missingQuestions > 0)) return false;
    if (statusFilter === 'none' && (m.qcDoneAt || m.missingQuestions != null)) return false;
    if (!normalizedQuery) return true;
    return [m.programName, m.subjectName, m.code, m.manuscriptName, m.qcOpenBy]
      .some((v) => (v ?? '').toLowerCase().includes(normalizedQuery));
  });

  const totalElements = filteredResults.length;
  const totalPages = totalElements === 0 ? 0 : Math.ceil(totalElements / pageSize);
  const currentPage = totalPages === 0 ? 0 : Math.min(page, totalPages - 1);
  const pagedResults = filteredResults.slice(currentPage * pageSize, currentPage * pageSize + pageSize);

  const goToPage = (pageIndex: number) => {
    const clamped = Math.min(Math.max(0, pageIndex), Math.max(0, totalPages - 1));
    setPage(clamped);
  };

  const pager = (
    <Pager
      page={currentPage}
      pageSize={pageSize}
      totalElements={totalElements}
      totalPages={totalPages}
      shown={pagedResults.length}
      disabled={searching}
      onPageChange={goToPage}
      onPageSizeChange={(size) => {
        setPageSize(size);
        setPage(0);
      }}
    />
  );

  // After a search, the visible rows' live status (Working on it, QC Done) refreshes every 30 seconds while
  // the page is in view — a cheap call, not the whole search. Search again (which restarts the 30 s)
  // to refresh everything, including the question counts in Paper status.
  const shownIds = pagedResults.map((m) => m.transactionId).join(',');
  useEffect(() => {
    if (!shownIds) return;
    let cancelled = false;
    const refresh = () => {
      if (document.hidden) return;
      getLiveStatus(shownIds.split(','))
        .then((live) => {
          if (cancelled) return;
          const byId = new Map(live.map((l) => [l.transactionId, l]));
          setResults((rows) => rows && rows.map((m) => {
            const l = byId.get(m.transactionId);
            return l ? { ...m, qcOpenBy: l.qcOpenBy, qcOpenScreen: l.qcOpenScreen, qcOpenSince: l.qcOpenSince, qcDoneAt: l.qcDoneAt } : m;
          }));
          setUpdatedAt(new Date());
        })
        .catch(() => {});
    };
    const timer = window.setInterval(refresh, REFRESH_MS);
    document.addEventListener('visibilitychange', refresh);
    return () => {
      cancelled = true;
      window.clearInterval(timer);
      document.removeEventListener('visibilitychange', refresh);
    };
  }, [shownIds, searched]);

  /** The corrected copy: the questions as saved now, after Paper QC and Question QC. */
  const downloadCorrected = async (manuscript: EligibleForReview, format: 'excel' | 'pdf') => {
    const key = `${manuscript.transactionId}:${format}`;
    setDownloading(key);
    setDownloadError(null);
    const base = (manuscript.manuscriptName || manuscript.transactionId).replace(/\.[^.]+$/, '');
    try {
      await downloadCorrectedQuestions(manuscript.transactionId, format, `${base}-corrected.${format === 'excel' ? 'xlsx' : 'pdf'}`);
    } catch {
      setDownloadError(`Could not download the corrected ${format === 'excel' ? 'Excel' : 'PDF'} for ${manuscript.manuscriptName}.`);
    } finally {
      setDownloading(null);
    }
  };

  const openPaperQc = (manuscript: EligibleForReview) =>
    navigate(`/paper-qc?transaction=${encodeURIComponent(manuscript.transactionId)}`);
  const openQuestionQc = (manuscript: EligibleForReview) =>
    navigate(`/question-qc?transaction=${encodeURIComponent(manuscript.transactionId)}`);

  return (
    <div className="manuscript-qc-page">
      <div className="manuscript-qc-page__filters">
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
          <span>Code</span>
          <input value={code} onChange={(e) => setCode(e.target.value)} placeholder="Any code" />
        </label>
        <label className="login-form__field">
          <span>Manuscript Name</span>
          <input value={fileName} onChange={(e) => setFileName(e.target.value)} placeholder="Any file" />
        </label>
        <div className="error-processing-page__actions">
          <button type="button" className="login-form__submit" onClick={handleSearch} disabled={searching}>
            {searching ? 'Searching…' : 'Search'}
          </button>
        </div>
      </div>

      {searchError && <p className="login-form__error">{searchError}</p>}

      {results && (
        <div className="error-processing-page__results">
          {updatedAt && (
            <p className="manuscript-qc-page__updated">
              “Working on it” and “QC Done” update every 30 seconds · last updated {updatedAt.toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit', second: '2-digit' })}
            </p>
          )}
          {results.length === 0 ? (
            <p className="group-search-results__empty">No manuscripts with completed error checks match this search.</p>
          ) : (
            <>
            <div className="manuscript-qc-page__table-toolbar">
              <div className="manuscript-qc-page__table-search-wrap">
                <svg className="manuscript-qc-page__search-icon" viewBox="0 0 24 24" aria-hidden="true">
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
                  className="manuscript-qc-page__table-search"
                  value={tableSearch}
                  onChange={(e) => {
                    setTableSearch(e.target.value);
                    setPage(0);
                  }}
                  placeholder="Search in table (program, subject, code, file, user)…"
                />
              </div>
              <select
                className="manuscript-qc-page__table-status"
                value={statusFilter}
                onChange={(e) => {
                  setStatusFilter(e.target.value as 'all' | 'done' | 'warn' | 'ok' | 'none');
                  setPage(0);
                }}
                aria-label="Filter by paper status"
              >
                <option value="all">All statuses</option>
                <option value="done">QC Done</option>
                <option value="warn">To fix in Paper QC</option>
                <option value="ok">Numbering OK</option>
                <option value="none">No status</option>
              </select>
              {(tableSearch || statusFilter !== 'all') && (
                <button
                  type="button"
                  className="manuscript-qc-page__review-btn manuscript-qc-page__clear-btn"
                  onClick={() => {
                    setTableSearch('');
                    setStatusFilter('all');
                    setPage(0);
                  }}
                >
                  Clear
                </button>
              )}
            </div>
            {filteredResults.length === 0 ? (
              <p className="group-search-results__empty">No rows match the current table filter.</p>
            ) : (
            <>
            {pager}
            <table className="group-table">
              <thead>
                <tr>
                  <th>S.N.</th>
                  <th>Program</th>
                  <th>Subject</th>
                  <th>Code</th>
                  <th>Manuscript Name</th>
                  <th>Paper status</th>
                  <th>Working on it</th>
                  <th className="manuscript-qc-page__review-head">Review</th>
                  <th className="manuscript-qc-page__review-head">Corrected copy</th>
                </tr>
              </thead>
              <tbody>
                {pagedResults.map((m, index) => (
                  <tr key={m.transactionId}>
                    <td>{currentPage * pageSize + index + 1}</td>
                    <td>{m.programName ?? '—'}</td>
                    <td>{m.subjectName ?? '—'}</td>
                    <td>{m.code}</td>
                    <td>{m.manuscriptName}</td>
                    <td>
                      {m.qcDoneAt ? (
                        <span className="manuscript-qc-page__pill manuscript-qc-page__pill--done"
                              title={`Question QC completed ${new Date(m.qcDoneAt).toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' })}`}>
                          ✓ QC Done
                        </span>
                      ) : m.missingQuestions == null ? (
                        '—'
                      ) : m.missingQuestions > 0 ? (
                        <span className="manuscript-qc-page__pill manuscript-qc-page__pill--warn">
                          {m.missingQuestions} to fix in Paper QC
                        </span>
                      ) : (
                        <span className="manuscript-qc-page__pill">Numbering OK</span>
                      )}
                    </td>
                    <td>
                      {m.qcOpenBy ? (
                        <span className="manuscript-qc-page__open-by" title={m.qcOpenSince ? `Open since ${formatTime(m.qcOpenSince)}` : undefined}>
                          <span className="manuscript-qc-page__open-dot" aria-hidden="true" />
                          {m.qcOpenBy === user?.username ? 'You' : m.qcOpenBy}
                          <span className="manuscript-qc-page__open-screen">{m.qcOpenScreen}</span>
                        </span>
                      ) : (
                        <span className="manuscript-qc-page__open-none">—</span>
                      )}
                    </td>
                    <td className="manuscript-qc-page__review">
                      <button type="button" className="manuscript-qc-page__review-btn manuscript-qc-page__review-btn--primary" onClick={() => openPaperQc(m)}>
                        Paper QC
                      </button>
                      <button
                        type="button"
                        className="manuscript-qc-page__review-btn"
                        onClick={() => openQuestionQc(m)}
                        disabled={!!m.questionQcBlockedReason}
                        title={m.questionQcBlockedReason ?? undefined}
                      >
                        Question QC
                      </button>
                      {m.questionQcBlockedReason && (
                        <span className="manuscript-qc-page__blocked">{m.questionQcBlockedReason}</span>
                      )}
                    </td>
                    <td className="manuscript-qc-page__review">
                      <button
                        type="button"
                        className="manuscript-qc-page__review-btn manuscript-qc-page__file-btn manuscript-qc-page__file-btn--excel"
                        onClick={() => downloadCorrected(m, 'excel')}
                        disabled={downloading !== null}
                        title={downloading === `${m.transactionId}:excel` ? 'Preparing Excel…' : 'Download corrected Excel'}
                        aria-label="Download corrected Excel"
                      >
                        {downloading === `${m.transactionId}:excel` ? (
                          '…'
                        ) : (
                          <svg className="manuscript-qc-page__file-icon" viewBox="0 0 24 24" aria-hidden="true">
                            <path fill="#1D6F42" d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8l-6-6z" />
                            <path fill="#10492B" d="M14 2v6h6l-6-6z" />
                            <path fill="#FFFFFF" d="M8.2 18l2.1-3.3L8.3 11.5h1.8l1.2 2.1 1.2-2.1h1.7l-2 3.2 2.1 3.3h-1.8l-1.3-2.2-1.3 2.2H8.2z" />
                          </svg>
                        )}
                      </button>
                      <button
                        type="button"
                        className="manuscript-qc-page__review-btn manuscript-qc-page__file-btn manuscript-qc-page__file-btn--pdf"
                        onClick={() => downloadCorrected(m, 'pdf')}
                        disabled={downloading !== null}
                        title={downloading === `${m.transactionId}:pdf` ? 'Preparing PDF…' : 'Download corrected PDF'}
                        aria-label="Download corrected PDF"
                      >
                        {downloading === `${m.transactionId}:pdf` ? (
                          '…'
                        ) : (
                          <svg className="manuscript-qc-page__file-icon" viewBox="0 0 24 24" aria-hidden="true">
                            <path fill="#D32F2F" d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8l-6-6z" />
                            <path fill="#9A1C1C" d="M14 2v6h6l-6-6z" />
                            <text x="12" y="17.2" textAnchor="middle" fill="#FFFFFF" fontSize="6.5" fontWeight="700" fontFamily="Arial, sans-serif">PDF</text>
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
            {downloadError && <p className="login-form__error">{downloadError}</p>}
            <div className="manuscript-qc-page__ways">
              <p><strong>Paper QC</strong> — the whole paper: is every question there? Add any the extraction missed, then re-check the count.</p>
              <p><strong>Question QC</strong> — the errors found in each question (grammar, wrong answer, duplicates…), one by one.
                It opens once Paper QC is complete and, if Paper QC added or renumbered questions, after Error Processing has
                been run again so they are checked too.</p>
              <p><strong>Working on it</strong> — who has the manuscript open in Paper QC or Question QC; it updates every 30 seconds (Search again to refresh the whole table).
                Only one person works on a manuscript&apos;s QC at a time; anyone else who opens it sees who has it. An
                Administrator can take over a manuscript someone left open.</p>
              <p><strong>Corrected copy</strong> — the questions as they stand now, with every Paper QC addition and Question QC correction, as Excel or PDF.</p>
            </div>
            </>
          )}
        </div>
      )}
    </div>
  );
}
