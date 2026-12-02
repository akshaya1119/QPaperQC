import { useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { listPrograms, type ProgramMaster } from '../api/programs';
import { listSubjects, type SubjectMaster } from '../api/subjects';
import { getEligibleForReview, getLiveStatus, type EligibleForReview, type EligibleForReviewFilters } from '../api/manuscriptQc';
import { downloadCorrectedQuestions } from '../api/manuscriptProcessing';
import { useAuth } from '../auth/AuthContext';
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
      setSearched(filters);
      setUpdatedAt(new Date());
    } catch {
      setSearchError('Could not load manuscripts');
    } finally {
      setSearching(false);
    }
  };

  // After a search, the rows' live status (Working on it, QC Done) refreshes every 30 seconds while
  // the page is in view — a cheap call, not the whole search. Search again (which restarts the 30 s)
  // to refresh everything, including the question counts in Paper status.
  const shownIds = (results ?? []).map((m) => m.transactionId).join(',');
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
            <table className="group-table">
              <thead>
                <tr>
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
                {results.map((m) => (
                  <tr key={m.transactionId}>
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
                        className="manuscript-qc-page__review-btn"
                        onClick={() => downloadCorrected(m, 'excel')}
                        disabled={downloading !== null}
                        title="Download the questions as corrected in Paper QC and Question QC"
                      >
                        {downloading === `${m.transactionId}:excel` ? 'Preparing…' : '↓ Excel'}
                      </button>
                      <button
                        type="button"
                        className="manuscript-qc-page__review-btn"
                        onClick={() => downloadCorrected(m, 'pdf')}
                        disabled={downloading !== null}
                        title="Download the questions as corrected in Paper QC and Question QC"
                      >
                        {downloading === `${m.transactionId}:pdf` ? 'Preparing…' : '↓ PDF'}
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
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
