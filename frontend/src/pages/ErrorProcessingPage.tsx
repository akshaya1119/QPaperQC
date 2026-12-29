import MathText from '../components/MathText';
import axios from 'axios';
import { useEffect, useRef, useState } from 'react';
import { listErrorRules, type ErrorRuleMaster } from '../api/errorRuleMasters';
import {
  downloadQcRunExcel,
  downloadQcRunPdf,
  getEligibleManuscripts,
  getLatestQcRun,
  getQcRunProgress,
  runQcCheck,
  type EligibleManuscript,
  type QcRun,
  type QcRunProgress,
  type QcVerdict,
} from '../api/manuscriptQc';
import { listPaperConfigs, type PaperConfigMaster } from '../api/paperConfigs';
import PaperConfigPickerModal from '../components/PaperConfigPickerModal';
import RuleDescriptionModal from '../components/RuleDescriptionModal';
import Pager from '../components/Pager';
import './ErrorProcessingPage.css';

// A double-click's first click fires a real "click" event before "dblclick" does — so toggling
// selection immediately on click would flip the checkbox on every double-click too. Delaying the
// toggle lets a second click within this window cancel it and open the description modal instead.
const CARD_CLICK_DELAY_MS = 220;

const PROGRESS_POLL_INTERVAL_MS = 3000;

function verdictLabel(verdict: QcVerdict): string {
  switch (verdict) {
    case 'PASS':
      return 'Pass';
    case 'FAIL':
      return 'Fail';
    default:
      return 'not yet automated';
  }
}

/** "HINDI" → "Hindi" — a language listed with 0 was checked and came back clean. */
function displayLanguage(language: string): string {
  return language.charAt(0) + language.slice(1).toLowerCase();
}

/** Must match SubjectMatchProcessor.RULE_NAME / MULTIPLE_SUBJECTS on the backend. */
const RELEVANCE_RULE_NAME = 'Relevant Questions';
const MULTIPLE_SUBJECTS = 'multiple';

function verdictClass(verdict: QcVerdict): string {
  switch (verdict) {
    case 'PASS':
      return 'error-processing-page__pill--pass';
    case 'FAIL':
      return 'error-processing-page__pill--fail';
    default:
      return 'error-processing-page__pill--pending';
  }
}

/**
 * Error Processing screen (Error Rule Master plan, piece 2) — 5th child under "Manuscript" nav.
 * Operator/Administrator pick a fully-typed manuscript, pick catalog rules to run against it, and
 * view/download the persisted results. A rule with no matching QcRuleProcessor still shows up in
 * the run (flagged "not yet automated") — it just detects nothing, since logic is added one rule
 * at a time per the plan.
 */
export default function ErrorProcessingPage() {
  const [manuscripts, setManuscripts] = useState<EligibleManuscript[] | null>(null);
  const [listError, setListError] = useState<string | null>(null);
  const [listLoading, setListLoading] = useState(false);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState<'all' | 'DONE' | 'PARTIAL' | 'PENDING'>('all');
  const [page, setPage] = useState(0); // 0-based
  const [pageSize, setPageSize] = useState(25);

  const [active, setActive] = useState<EligibleManuscript | null>(null);
  const [rules, setRules] = useState<ErrorRuleMaster[]>([]);
  const [paperConfigs, setPaperConfigs] = useState<PaperConfigMaster[]>([]);
  const [selectedPaperConfig, setSelectedPaperConfig] = useState<PaperConfigMaster | null>(null);
  const [pickerOpen, setPickerOpen] = useState(false);
  // ruleId -> the operator's typed parameter value (kept as a string while editing; parsed to a
  // number only when the run is submitted). A rule appears here iff its checkbox is checked.
  const [selectedRules, setSelectedRules] = useState<Map<string, string>>(new Map());
  // ruleId -> whether "Include manuscript images" is checked, for rules that support it.
  const [visualRules, setVisualRules] = useState<Map<string, boolean>>(new Map());
  const [descriptionRule, setDescriptionRule] = useState<ErrorRuleMaster | null>(null);
  const cardClickTimers = useRef<Map<string, ReturnType<typeof setTimeout>>>(new Map());

  const [run, setRun] = useState<QcRun | null>(null);
  const [runLoading, setRunLoading] = useState(false);
  const [runError, setRunError] = useState<string | null>(null);
  const [downloading, setDownloading] = useState<'excel' | 'pdf' | null>(null);

  const [pollingRunId, setPollingRunId] = useState<string | null>(null);
  const [progress, setProgress] = useState<QcRunProgress | null>(null);
  const activeTransactionIdRef = useRef<string | null>(null);
  const progressSectionRef = useRef<HTMLDivElement>(null);

  // Brings the progress section (every rule with its time taken and errors found) fully into view
  // without the user scrolling: once when the run starts, and again when the rule list first
  // arrives — the section is only a one-line "Starting…" placeholder until then, so a scroll at
  // start alone leaves the real list running off the bottom of the screen.
  const hasProgress = progress !== null;
  useEffect(() => {
    if (pollingRunId) {
      progressSectionRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }
  }, [pollingRunId, hasProgress]);

  // On a list too long for the screen, keep the rule being checked right now visible as it moves down.
  const currentRuleName = progress?.currentRuleName ?? null;
  useEffect(() => {
    if (!pollingRunId || !currentRuleName) return;
    progressSectionRef.current
      ?.querySelector('.error-processing-page__progress-rule--current')
      ?.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
  }, [pollingRunId, currentRuleName]);

  const loadManuscripts = async () => {
    setListError(null);
    setListLoading(true);
    try {
      setManuscripts(await getEligibleManuscripts());
      setPage(0);
    } catch {
      setListError('Could not load manuscripts eligible for error processing');
    } finally {
      setListLoading(false);
    }
  };

  useEffect(() => {
    loadManuscripts();
    listErrorRules().then(setRules).catch(() => setRules([]));
    listPaperConfigs().then(setPaperConfigs).catch(() => setPaperConfigs([]));
    const timers = cardClickTimers.current;
    return () => {
      timers.forEach((t) => clearTimeout(t));
    };
  }, []);

  // Polls the run's progress every ~1s while it's executing in the background, then re-fetches the
  // finished result once the backend reports COMPLETED/FAILED — "Run Error Check" no longer blocks
  // on the request itself, since the LLM-based rules alone can take well past a minute.
  useEffect(() => {
    if (!pollingRunId) return;
    let cancelled = false;

    const finish = async (errorMessage?: string | null) => {
      if (errorMessage) setRunError(errorMessage);
      const transactionId = activeTransactionIdRef.current;
      if (transactionId) {
        setRun(await getLatestQcRun(transactionId));
      }
      // The final progress (each rule's time and errors, total time) stays on screen until the
      // next run or a different manuscript — it is the summary the user is looking at.
      if (!cancelled) {
        setPollingRunId(null);
        setRunLoading(false);
      }
    };

    const poll = async () => {
      // A hidden tab doesn't ask; it catches up the moment it's shown again.
      if (document.hidden) return;
      const p = await getQcRunProgress(pollingRunId);
      if (cancelled) return;
      if (!p) {
        await finish();
        return;
      }
      setProgress(p);
      if (p.status !== 'RUNNING') {
        await finish(p.status === 'FAILED' ? p.errorMessage ?? 'The error check failed' : null);
      }
    };

    poll();
    const interval = setInterval(poll, PROGRESS_POLL_INTERVAL_MS);
    document.addEventListener('visibilitychange', poll);
    return () => {
      cancelled = true;
      clearInterval(interval);
      document.removeEventListener('visibilitychange', poll);
    };
  }, [pollingRunId]);

  const openManuscript = async (manuscript: EligibleManuscript) => {
    setActive(manuscript);
    activeTransactionIdRef.current = manuscript.transactionId;
    setSelectedRules(new Map());
    setVisualRules(new Map());
    setSelectedPaperConfig(null);
    setRunError(null);
    setProgress(null);
    setPollingRunId(null);
    const latestRun = await getLatestQcRun(manuscript.transactionId);
    setRun(latestRun);
    // "Open" shows the Paper Config the manuscript's latest run was carried out against, if any —
    // an older run (or one started without picking one) simply leaves this unset.
    if (latestRun?.paperConfigId) {
      const matched = paperConfigs.find((c) => c.paperConfigId === latestRun.paperConfigId);
      if (matched) setSelectedPaperConfig(matched);
    }
  };

  const backToList = () => {
    setActive(null);
    activeTransactionIdRef.current = null;
    setRun(null);
    setSelectedPaperConfig(null);
    setPickerOpen(false);
    setRunError(null);
    setProgress(null);
    setPollingRunId(null);
    loadManuscripts();
  };

  // "Relevant Questions" has no single subject to judge against when the manuscript's subject is
  // "Multiple" — shown greyed out and can't be selected (the backend refuses it too).
  const ruleUnavailableReason = (rule: ErrorRuleMaster): string | null =>
    rule.ruleName === RELEVANCE_RULE_NAME && (active?.subjectName ?? '').trim().toLowerCase() === MULTIPLE_SUBJECTS
      ? `Not applicable: this manuscript's subject is "${active?.subjectName}", so there is no single subject to check relevance against.`
      : null;

  const toggleRule = (ruleId: string) => {
    const rule = rules.find((r) => r.ruleId === ruleId);
    if (rule && ruleUnavailableReason(rule)) return;
    setSelectedRules((prev) => {
      const next = new Map(prev);
      if (next.has(ruleId)) {
        next.delete(ruleId);
      } else {
        next.set(ruleId, '');
      }
      return next;
    });
  };

  // Every rule that applies to this manuscript — keeping any value already typed for a rule.
  const selectableRules = rules.filter((rule) => !ruleUnavailableReason(rule));
  const allSelected = selectableRules.length > 0 && selectableRules.every((rule) => selectedRules.has(rule.ruleId));
  const toggleAllRules = () => {
    setSelectedRules((prev) => {
      if (allSelected) return new Map();
      const next = new Map(prev);
      selectableRules.forEach((rule) => {
        if (!next.has(rule.ruleId)) next.set(rule.ruleId, '');
      });
      return next;
    });
  };

  // Single click (after the delay elapses) toggles selection; a second click within the delay
  // cancels the toggle and opens the description modal instead.
  const handleCardClick = (rule: ErrorRuleMaster) => {
    const timers = cardClickTimers.current;
    const pending = timers.get(rule.ruleId);
    if (pending) {
      clearTimeout(pending);
      timers.delete(rule.ruleId);
      setDescriptionRule(rule);
      return;
    }
    const timer = setTimeout(() => {
      timers.delete(rule.ruleId);
      toggleRule(rule.ruleId);
    }, CARD_CLICK_DELAY_MS);
    timers.set(rule.ruleId, timer);
  };

  const setRuleParameter = (ruleId: string, value: string) => {
    setSelectedRules((prev) => {
      const next = new Map(prev);
      next.set(ruleId, value);
      return next;
    });
  };

  const toggleVisual = (ruleId: string) => {
    setVisualRules((prev) => {
      const next = new Map(prev);
      next.set(ruleId, !next.get(ruleId));
      return next;
    });
  };

  const handleRun = async () => {
    if (!active || !selectedPaperConfig || selectedRules.size === 0) return;
    setRunError(null);
    setProgress(null);
    setRunLoading(true);
    try {
      const rules = Array.from(selectedRules.entries()).map(([ruleId, value]) => ({
        ruleId,
        parameter: value.trim() === '' ? null : Number(value),
        visual: visualRules.get(ruleId) ?? false,
      }));
      const started = await runQcCheck(active.transactionId, selectedPaperConfig.paperConfigId, rules);
      // Kicks off polling in the effect above — runLoading/run are updated once it detects completion.
      setPollingRunId(started.runId);
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not run the error check';
      setRunError(message);
      setRunLoading(false);
    }
  };

  const handleDownload = async (format: 'excel' | 'pdf') => {
    if (!run || !active) return;
    setDownloading(format);
    try {
      if (format === 'pdf') {
        await downloadQcRunPdf(run.runId, active.transactionId);
      } else {
        await downloadQcRunExcel(run.runId, active.transactionId);
      }
    } catch {
      setRunError(`Could not download the results as ${format === 'pdf' ? 'PDF' : 'Excel'}`);
    } finally {
      setDownloading(null);
    }
  };

  const filteredManuscripts = (manuscripts ?? []).filter((m) => {
    if (statusFilter !== 'all' && m.errorProcessingStatus !== statusFilter) return false;
    const query = search.trim().toLowerCase();
    if (!query) return true;
    return (
      m.code.toLowerCase().includes(query) ||
      m.manuscriptName.toLowerCase().includes(query) ||
      (m.groupName ?? '').toLowerCase().includes(query)
    );
  });

  const totalElements = filteredManuscripts.length;
  const totalPages = totalElements === 0 ? 0 : Math.ceil(totalElements / pageSize);
  const currentPage = totalPages === 0 ? 0 : Math.min(page, totalPages - 1);
  const pagedManuscripts = filteredManuscripts.slice(currentPage * pageSize, currentPage * pageSize + pageSize);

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
      shown={pagedManuscripts.length}
      disabled={listLoading}
      onPageChange={goToPage}
      onPageSizeChange={(size) => {
        setPageSize(size);
        setPage(0);
      }}
    />
  );

  if (active) {
    return (
      <div className="error-processing-page">
        <div className="error-processing-page__header">
          <button type="button" className="login-form__toggle-password" onClick={backToList}>
            ← Back to manuscripts
          </button>
          <div>
            <h2>{active.manuscriptName}</h2>
            <p className="error-processing-page__meta">
              {active.groupName ?? '—'} · {active.code}
            </p>
          </div>
        </div>

        <div className="error-processing-page__body">
          <div className="error-processing-page__rules">
            <div className="error-processing-page__paper-config">
              <h3>Paper Config</h3>
              {selectedPaperConfig ? (
                <button
                  type="button"
                  className="error-processing-page__paper-config-summary"
                  onClick={() => setPickerOpen(true)}
                  title="Click to change the selected Paper Config"
                >
                  <span className="error-processing-page__paper-config-code">{selectedPaperConfig.code}</span>
                  <dl className="error-processing-page__paper-config-fields">
                    <div>
                      <dt>Name</dt>
                      <dd>{selectedPaperConfig.configName}</dd>
                    </div>
                    <div>
                      <dt>Number of Questions</dt>
                      <dd>{selectedPaperConfig.numberOfQuestions}</dd>
                    </div>
                    <div>
                      <dt>Number of Options</dt>
                      <dd>{selectedPaperConfig.numberOfOptions}</dd>
                    </div>
                    <div>
                      <dt>Paper Type</dt>
                      <dd>
                        {selectedPaperConfig.paperType === 'SINGLE'
                          ? 'Single'
                          : selectedPaperConfig.paperType === 'MIXED'
                            ? 'Mixed (multiple languages)'
                            : 'Bilingual'}
                      </dd>
                    </div>
                    <div>
                      <dt>Field1</dt>
                      <dd>{selectedPaperConfig.field1 || '—'}</dd>
                    </div>
                    <div>
                      <dt>Field2</dt>
                      <dd>{selectedPaperConfig.field2 || '—'}</dd>
                    </div>
                  </dl>
                </button>
              ) : (
                <button type="button" className="login-form__toggle-password" onClick={() => setPickerOpen(true)}>
                  Select Paper Config…
                </button>
              )}
            </div>

            <div className="error-processing-page__rules-head">
              <h3>Select rules to run</h3>
              {selectableRules.length > 0 && (
                <button type="button" className="login-form__toggle-password" onClick={toggleAllRules}>
                  {allSelected ? 'Clear all' : `Select all (${selectableRules.length})`}
                </button>
              )}
            </div>
            {rules.length === 0 ? (
              <p className="group-search-results__empty">No error rules defined yet in Masters → Error Rules.</p>
            ) : (
              <div className="error-processing-page__rules-grid">
                {rules.map((rule) => {
                  const selected = selectedRules.has(rule.ruleId);
                  const unavailable = ruleUnavailableReason(rule);
                  return (
                    <div
                      key={rule.ruleId}
                      className={
                        'error-processing-page__rule-card' +
                        (selected ? ' error-processing-page__rule-card--selected' : '') +
                        (unavailable ? ' error-processing-page__rule-card--disabled' : '')
                      }
                      onClick={() => handleCardClick(rule)}
                      title={unavailable ?? undefined}
                      aria-disabled={unavailable ? true : undefined}
                    >
                      <div className="error-processing-page__rule-card-top">
                        <label
                          className="error-processing-page__rule-card-header"
                          onClick={(e) => e.stopPropagation()}
                        >
                          <input
                            type="checkbox"
                            checked={selected}
                            disabled={unavailable !== null}
                            onChange={() => toggleRule(rule.ruleId)}
                          />
                          <span className="error-processing-page__rule-card-name">{rule.ruleName}</span>
                        </label>
                        <button
                          type="button"
                          className="error-processing-page__rule-info"
                          title={`What does "${rule.ruleName}" check?`}
                          aria-label={`What does ${rule.ruleName} check?`}
                          onClick={(e) => {
                            e.stopPropagation();
                            setDescriptionRule(rule);
                          }}
                        >
                          i
                        </button>
                      </div>
                      {selected && rule.requiresParameter && (
                        <input
                          type="number"
                          className="error-processing-page__parameter-input"
                          placeholder="e.g. 100"
                          value={selectedRules.get(rule.ruleId) ?? ''}
                          onChange={(e) => setRuleParameter(rule.ruleId, e.target.value)}
                          onClick={(e) => e.stopPropagation()}
                        />
                      )}
                      {selected && rule.supportsVisualVerification && (
                        <label
                          className="error-processing-page__visual-toggle"
                          onClick={(e) => e.stopPropagation()}
                          title="Attaches the manuscript's original PDF so the check can tell apart questions that share wording but differ by diagram — slower and uses more AI quota than the default text-only check."
                        >
                          <input
                            type="checkbox"
                            checked={visualRules.get(rule.ruleId) ?? false}
                            onChange={() => toggleVisual(rule.ruleId)}
                          />
                          <span>Include manuscript images</span>
                        </label>
                      )}
                    </div>
                  );
                })}
              </div>
            )}

            {runError && <p className="login-form__error">{runError}</p>}

            <div className="error-processing-page__actions">
              <button
                type="button"
                className="login-form__submit"
                onClick={handleRun}
                disabled={!selectedPaperConfig || selectedRules.size === 0 || runLoading}
                title={!selectedPaperConfig ? 'Select a Paper Config first' : undefined}
              >
                {runLoading ? 'Running…' : 'Run Error Check'}
              </button>
              {run && (
                <>
                  <button
                    type="button"
                    className="login-form__toggle-password"
                    onClick={() => handleDownload('excel')}
                    disabled={downloading !== null}
                  >
                    {downloading === 'excel' ? 'Downloading…' : 'Download Excel'}
                  </button>
                  <button
                    type="button"
                    className="login-form__toggle-password"
                    onClick={() => handleDownload('pdf')}
                    disabled={downloading !== null}
                  >
                    {downloading === 'pdf' ? 'Downloading…' : 'Download PDF'}
                  </button>
                </>
              )}
            </div>

            {(pollingRunId || progress) && (
              <div ref={progressSectionRef} className="error-processing-page__progress-anchor">
                {progress ? (
                  <QcRunProgressBar progress={progress} />
                ) : (
                  <div className="error-processing-page__progress">
                    <p className="error-processing-page__progress-summary">Starting…</p>
                  </div>
                )}
              </div>
            )}
          </div>

          <div className="error-processing-page__results">
            <h3>{run ? `Results — run ${new Date(run.executedAt).toLocaleString()}` : 'Results'}</h3>
            {!run ? (
              <p className="group-search-results__empty">No error check has been run on this manuscript yet.</p>
            ) : (
              <>
                <div className="error-processing-page__rule-status">
                  {run.rules.map((r) => (
                    <span key={r.ruleId} className={`error-processing-page__pill ${verdictClass(r.verdict)}`}>
                      {r.ruleName}
                      {r.parameter != null ? ` (${r.parameter})` : ''}
                      {r.visual ? ' · Visual' : ''} · {verdictLabel(r.verdict)}
                      {r.languagesChecked &&
                        ` · ${r.languagesChecked
                          .map((lang) => {
                            const count = run.errors.filter((e) => e.ruleId === r.ruleId && e.language === lang).length;
                            return `${displayLanguage(lang)} ${count}`;
                          })
                          .join(' · ')}`}
                    </span>
                  ))}
                </div>

                {run.errors.length === 0 ? (
                  <p className="group-search-results__empty">No errors detected by the automated rules in this run.</p>
                ) : (
                  <table className="group-table">
                    <thead>
                      <tr>
                        <th>Rule</th>
                        <th>Q#</th>
                        <th>Language</th>
                        <th>Original Text</th>
                        <th>Suggested Correction</th>
                        <th>Description</th>
                        <th>Status</th>
                      </tr>
                    </thead>
                    <tbody>
                      {run.errors.map((e) => (
                        <tr key={e.errorId}>
                          <td>{e.ruleName}</td>
                          <td>{e.questionNumber ?? '—'}</td>
                          <td>{e.language ?? '—'}</td>
                          <td>{e.detectedText ? <MathText text={e.detectedText} /> : '—'}</td>
                          <td>{e.suggestedCorrection ? <MathText text={e.suggestedCorrection} /> : '—'}</td>
                          <td>{e.description ?? '—'}</td>
                          <td>{e.status}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </>
            )}
          </div>
        </div>

        {pickerOpen && (
          <PaperConfigPickerModal
            configs={paperConfigs}
            selectedId={selectedPaperConfig?.paperConfigId ?? null}
            onSelect={setSelectedPaperConfig}
            onClose={() => setPickerOpen(false)}
          />
        )}

        {descriptionRule && <RuleDescriptionModal rule={descriptionRule} onClose={() => setDescriptionRule(null)} />}
      </div>
    );
  }

  return (
    <div className="error-processing-page">
      <div className="error-processing-page__toolbar">
        <input
          className="error-processing-page__search"
          placeholder="Search by group, code, or manuscript name"
          value={search}
          onChange={(e) => {
            setSearch(e.target.value);
            setPage(0);
          }}
        />
        <select
          className="error-processing-page__status-filter"
          value={statusFilter}
          onChange={(e) => {
            setStatusFilter(e.target.value as 'all' | 'DONE' | 'PARTIAL' | 'PENDING');
            setPage(0);
          }}
          aria-label="Filter by error processing status"
        >
          <option value="all">All statuses</option>
          <option value="DONE">Done</option>
          <option value="PARTIAL">Partial</option>
          <option value="PENDING">Pending</option>
        </select>
        {(search || statusFilter !== 'all') && (
          <button
            type="button"
            className="login-form__toggle-password error-processing-page__clear-btn"
            onClick={() => {
              setSearch('');
              setStatusFilter('all');
              setPage(0);
            }}
          >
            Clear
          </button>
        )}
        <button type="button" className="login-form__toggle-password" onClick={loadManuscripts} disabled={listLoading}>
          {listLoading ? 'Refreshing…' : 'Refresh'}
        </button>
      </div>

      {listError && <p className="login-form__error">{listError}</p>}

      {manuscripts && (
        <div className="error-processing-page__results">
          {filteredManuscripts.length === 0 ? (
            <p className="group-search-results__empty">No manuscripts are ready for error processing yet.</p>
          ) : (
            <>
              {pager}
              <table className="group-table error-processing-page__list-table">
                <thead>
                  <tr>
                    <th>S.N.</th>
                    <th>Group</th>
                    <th>Code</th>
                    <th>Manuscript Name</th>
                    <th>Status</th>
                    <th>Action</th>
                  </tr>
                </thead>
                <tbody>
                  {pagedManuscripts.map((m, index) => {
                    const status = m.errorProcessingStatus ?? 'PENDING';
                    const counts = m.totalRulesCount > 0 ? ` (${m.rulesCheckedCount}/${m.totalRulesCount})` : '';
                    return (
                      <tr key={m.transactionId} className="group-table__row--clickable" onClick={() => openManuscript(m)}>
                        <td className="error-processing-page__cell-center">{currentPage * pageSize + index + 1}</td>
                        <td>{m.groupName ?? '—'}</td>
                        <td>{m.code}</td>
                        <td>{m.manuscriptName}</td>
                        <td className="error-processing-page__cell-center">
                          <span className={`error-processing-page__status-pill error-processing-page__status-pill--${status.toLowerCase()}`}>
                            {status === 'DONE' ? `✓ Done${counts}` : status === 'PARTIAL' ? `Partial${counts}` : `Pending${counts}`}
                          </span>
                        </td>
                        <td className="error-processing-page__cell-center">
                          <button
                            type="button"
                            className="error-processing-page__action-icon-btn"
                            title="Open"
                            aria-label="Open"
                            onClick={(e) => { e.stopPropagation(); openManuscript(m); }}
                          >
                            <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                              <path d="M1 12s4-7 11-7 11 7 11 7-4 7-11 7-11-7-11-7z" />
                              <circle cx="12" cy="12" r="3" />
                            </svg>
                          </button>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
              {pager}
            </>
          )}
        </div>
      )}
    </div>
  );
}

/** "3.4s" under a minute, "1m 12s" at or past it — no decimals once minutes are involved. */
function formatDuration(ms: number): string {
  const totalSeconds = ms / 1000;
  if (totalSeconds < 60) return `${totalSeconds.toFixed(1)}s`;
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = Math.round(totalSeconds % 60);
  return `${minutes}m ${seconds}s`;
}

/**
 * Shows exactly what's actually happening — which rules are done (with how many errors each found
 * and how long it took), which one is running right now and what phase it's in (a language group
 * being analyzed, or a specific second-pass candidate being re-checked), and which rules haven't
 * started yet. No simulated per-question ticking during a batched LLM call: rules like Grammar send
 * a whole language group to Gemini in one request, so there's no real per-question progress to
 * report until that call returns.
 */
function QcRunProgressBar({ progress }: { progress: QcRunProgress }) {
  const total = progress.allRuleNames.length || 1;
  const percent = (progress.completedRules.length / total) * 100;
  const failed = progress.status === 'FAILED';
  const completedByName = new Map(progress.completedRules.map((r) => [r.ruleName, r]));

  // While running, ticks up every poll (~1.2s) from the run's start time; once finished, freezes
  // on the backend's own measured total rather than drifting from client/server clock differences.
  const elapsedMs = progress.totalDurationMs ?? Date.now() - new Date(progress.startedAt).getTime();

  return (
    <div className="error-processing-page__progress">
      <div className="error-processing-page__progress-bar">
        <div
          className={`error-processing-page__progress-fill${failed ? ' error-processing-page__progress-fill--failed' : ''}`}
          style={{ width: `${percent}%` }}
        />
      </div>
      <p className="error-processing-page__progress-summary">
        {progress.completedRules.length} of {progress.allRuleNames.length} rules checked · Total time: {formatDuration(elapsedMs)}
      </p>
      {failed && progress.errorMessage && (
        <p className="error-processing-page__progress-error">{progress.errorMessage}</p>
      )}
      <ul className="error-processing-page__progress-rules">
        {progress.allRuleNames.map((name) => {
          const done = completedByName.get(name);
          const isCurrent = progress.currentRuleName === name;
          const stateClass = done
            ? 'error-processing-page__progress-rule--done'
            : isCurrent
              ? 'error-processing-page__progress-rule--current'
              : 'error-processing-page__progress-rule--pending';
          return (
            <li key={name} className={`error-processing-page__progress-rule ${stateClass}`}>
              <span className="error-processing-page__progress-rule-status">
                {done ? '✓' : isCurrent ? '…' : ''}
              </span>
              <span className="error-processing-page__progress-rule-name">{name}</span>
              {done && (
                <span className="error-processing-page__progress-rule-result">
                  ({done.errorCount} error{done.errorCount === 1 ? '' : 's'} · {formatDuration(done.durationMs)})
                </span>
              )}
              {isCurrent && progress.currentPhase && (
                <span className="error-processing-page__progress-rule-phase">{progress.currentPhase}</span>
              )}
            </li>
          );
        })}
      </ul>
    </div>
  );
}
