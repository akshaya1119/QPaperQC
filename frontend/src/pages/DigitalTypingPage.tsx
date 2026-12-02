import axios from 'axios';
import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  downloadExtractionExcel,
  getExtractionResult,
  getManuscriptTransaction,
  getFailedManuscripts,
  getPendingQueue,
  retryExtraction,
  startProcessing,
  type ExtractionResult,
  type ManuscriptProcessingTransaction,
} from '../api/manuscriptProcessing';
import QuestionGroupsEditor from '../components/QuestionGroupsEditor';
import QuestionsTable from '../components/QuestionsTable';
import './DigitalTypingPage.css';

// 1s rather than 3s: on a short paper Gemini streams every page back within ~10–15 seconds, and a
// slower poll would skip most of the page-by-page steps.
const POLL_INTERVAL_MS = 1000;

/**
 * Step 4 of 4 (Digital Typing) — an Operator claims the next file off the priority-ordered
 * pending queue. Claiming it (start-processing) is the concurrency guard: the backend rejects a
 * second claim on the same file with 409, so two Operators can't end up processing the same one.
 */
export default function DigitalTypingPage() {
  const [queue, setQueue] = useState<ManuscriptProcessingTransaction[] | null>(null);
  const [queueError, setQueueError] = useState<string | null>(null);
  const [queueLoading, setQueueLoading] = useState(false);
  const [startingId, setStartingId] = useState<string | null>(null);
  const [startError, setStartError] = useState<string | null>(null);
  const [failed, setFailed] = useState<ManuscriptProcessingTransaction[]>([]);
  const [retryingId, setRetryingId] = useState<string | null>(null);

  const [active, setActive] = useState<ManuscriptProcessingTransaction | null>(null);
  const [extraction, setExtraction] = useState<ExtractionResult | null>(null);
  const [viewLoading, setViewLoading] = useState(false);
  const [viewError, setViewError] = useState<string | null>(null);
  const [downloading, setDownloading] = useState(false);

  const loadQueue = async () => {
    setQueueError(null);
    setQueueLoading(true);
    getFailedManuscripts().then(setFailed).catch(() => setFailed([]));
    try {
      setQueue(await getPendingQueue());
    } catch {
      setQueueError('Could not load the pending manuscript queue');
    } finally {
      setQueueLoading(false);
    }
  };

  useEffect(() => {
    loadQueue();
  }, []);

  useEffect(() => {
    if (!active || active.status === 'PROCESSED' || active.status === 'FAILED') {
      return;
    }
    const timer = setTimeout(async () => {
      try {
        setActive(await getManuscriptTransaction(active.transactionId));
      } catch {
        // Transient poll failure — the next interval tick will retry.
      }
    }, POLL_INTERVAL_MS);
    return () => clearTimeout(timer);
  }, [active]);

  const handleStart = async (transactionId: string) => {
    setStartError(null);
    setStartingId(transactionId);
    try {
      const started = await startProcessing(transactionId);
      setActive(started);
      setExtraction(null);
      setViewError(null);
      setQueue((prev) => (prev ?? []).filter((t) => t.transactionId !== transactionId));
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error
          ? err.response.data.error
          : 'Could not start processing this manuscript — someone may have already claimed it.';
      setStartError(message);
      loadQueue();
    } finally {
      setStartingId(null);
    }
  };

  /** "Retry extraction" on a failed manuscript — it is typed again from the start, shown as it runs. */
  const handleRetry = async (transactionId: string) => {
    setStartError(null);
    setRetryingId(transactionId);
    try {
      const restarted = await retryExtraction(transactionId);
      setActive(restarted);
      setExtraction(null);
      setViewError(null);
      setFailed((list) => list.filter((t) => t.transactionId !== transactionId));
    } catch (err) {
      setStartError(
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not retry this manuscript.',
      );
    } finally {
      setRetryingId(null);
    }
  };

  const handleView = async () => {
    if (!active) return;
    setViewError(null);
    setViewLoading(true);
    try {
      setExtraction(await getExtractionResult(active.transactionId));
    } catch {
      setViewError('Could not load the extracted questions');
    } finally {
      setViewLoading(false);
    }
  };

  const handleDownload = async () => {
    if (!active) return;
    setViewError(null);
    setDownloading(true);
    try {
      await downloadExtractionExcel(active.transactionId);
    } catch {
      setViewError('Could not download the Excel file');
    } finally {
      setDownloading(false);
    }
  };

  const backToQueue = () => {
    setActive(null);
    setExtraction(null);
    setViewError(null);
    loadQueue();
  };

  if (active) {
    return (
      <div className="digital-typing-page">
        <div className={extraction ? 'digital-typing-page__result digital-typing-page__result--wide' : 'digital-typing-page__result'}>
          <h2>{statusHeading(active.status)}</h2>
          {active.status === 'FAILED' && active.failureReason && (
            <p className="login-form__error">{active.failureReason}</p>
          )}
          {(active.status === 'PENDING_PROCESSING' || active.status === 'UNDER_PROCESSING') && (
            <p className="digital-typing-page__result-hint">
              This page checks automatically every few seconds — large papers can take a few
              minutes since each batch of pages is a separate extraction call.
            </p>
          )}

          {(active.status === 'PENDING_PROCESSING' || active.status === 'UNDER_PROCESSING') && (
            <div className="digital-typing-page__progress">
              {active.totalPages ? (
                <PageProgress transaction={active} />
              ) : (
                <IndeterminateProgress label="Preparing…" startedAt={active.processingStartedAt} />
              )}
            </div>
          )}

          <div className="digital-typing-page__transaction-id">{active.transactionId}</div>
          <dl className="digital-typing-page__summary">
            <div>
              <dt>Subject</dt>
              <dd>{active.subjectName}</dd>
            </div>
            <div>
              <dt>Code</dt>
              <dd>{active.code}</dd>
            </div>
            <div>
              <dt>File</dt>
              <dd>{active.originalFileName}</dd>
            </div>
            <div>
              <dt>Priority</dt>
              <dd>{active.priority}</dd>
            </div>
            <div>
              <dt>Status</dt>
              <dd>{active.status}</dd>
            </div>
          </dl>

          {active.status === 'PROCESSED' && (
            <div className="group-form__actions digital-typing-page__actions">
              <button type="button" className="login-form__submit" onClick={handleView} disabled={viewLoading}>
                {viewLoading ? 'Loading…' : 'View'}
              </button>
              <button
                type="button"
                className="login-form__toggle-password"
                onClick={handleDownload}
                disabled={downloading}
              >
                {downloading ? 'Downloading…' : 'Download'}
              </button>
            </div>
          )}

          {viewError && <p className="login-form__error">{viewError}</p>}

          {extraction && (
            <div className="digital-typing-page__questions">
              <h3>
                {extraction.questionCount} question{extraction.questionCount === 1 ? '' : 's'} extracted
              </h3>
              {extraction.reviewNotes.length > 0 && (
                <div className="digital-typing-page__review-notes">
                  <strong>Please check — the extraction found:</strong>
                  <ul>
                    {extraction.reviewNotes.map((note) => (
                      <li key={note}>{note}</li>
                    ))}
                  </ul>
                </div>
              )}
              <QuestionGroupsEditor transactionId={active.transactionId} result={extraction} onSaved={setExtraction} />
              <div className="digital-typing-page__table-scroll">
                <QuestionsTable
                  questions={extraction.questions}
                  groups={extraction.groups}
                  transactionId={active.transactionId}
                />
              </div>
            </div>
          )}

          {startError && <p className="login-form__error">{startError}</p>}
          {active.status === 'FAILED' && (
            <button
              type="button"
              className="login-form__submit"
              onClick={() => handleRetry(active.transactionId)}
              disabled={retryingId === active.transactionId}
            >
              {retryingId === active.transactionId ? 'Retrying…' : 'Retry extraction'}
            </button>
          )}
          {(active.status === 'PROCESSED' || active.status === 'FAILED') && (
            <button type="button" className={active.status === 'FAILED' ? 'login-form__toggle-password' : 'login-form__submit'} onClick={backToQueue}>
              Back to queue
            </button>
          )}
        </div>
      </div>
    );
  }

  return (
    <div className="digital-typing-page">
      <div className="digital-typing-page__toolbar">
        <p className="digital-typing-page__hint">
          Files are listed in processing order — lowest priority number first, then by when they
          were received. Claim one to begin. A file must be previewed (Preview Manuscript) before it
          can be claimed.
        </p>
        <button type="button" className="login-form__toggle-password" onClick={loadQueue} disabled={queueLoading}>
          {queueLoading ? 'Refreshing…' : 'Refresh'}
        </button>
      </div>

      {queueError && <p className="login-form__error">{queueError}</p>}
      {startError && <p className="login-form__error">{startError}</p>}

      {queue && (
        <div className="digital-typing-page__list">
          {queue.length === 0 ? (
            <p className="group-search-results__empty">Nothing waiting in the queue right now.</p>
          ) : (
            <table className="group-table digital-typing-page__table">
              <thead>
                <tr>
                  <th>Priority</th>
                  <th>Transaction ID</th>
                  <th>Code</th>
                  <th>Subject</th>
                  <th>File</th>
                  <th>Received by</th>
                  <th>Received at</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {queue.map((t) => (
                  <tr key={t.transactionId}>
                    <td className="dashboard-page__mono">{t.priority}</td>
                    <td className="dashboard-page__mono">{t.transactionId}</td>
                    <td>{t.code}</td>
                    <td>{t.subjectName}</td>
                    <td>{t.originalFileName}</td>
                    <td>{t.uploadedBy}</td>
                    <td>{new Date(t.createdAt).toLocaleString()}</td>
                    <td>
                      {t.previewConfirmed ? (
                        <button
                          type="button"
                          onClick={() => handleStart(t.transactionId)}
                          disabled={startingId === t.transactionId}
                        >
                          {startingId === t.transactionId ? 'Starting…' : 'Start Processing'}
                        </button>
                      ) : (
                        <Link
                          to={`/preview-manuscript?tx=${encodeURIComponent(t.transactionId)}`}
                          className="digital-typing-page__preview-link"
                          title="Its pages haven't been checked yet — preview and save it first"
                        >
                          Preview first
                        </Link>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      )}

      {failed.length > 0 && (
        <div className="digital-typing-page__list">
          <h3 className="digital-typing-page__failed-title">Extraction failed ({failed.length})</h3>
          <p className="digital-typing-page__hint">
            Usually a temporary problem with the AI service. Retry runs the whole extraction again from the start.
          </p>
          <table className="group-table digital-typing-page__table">
            <thead>
              <tr>
                <th>Transaction ID</th>
                <th>Code</th>
                <th>File</th>
                <th>Started by</th>
                <th>Reason</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {failed.map((t) => (
                <tr key={t.transactionId}>
                  <td className="dashboard-page__mono">{t.transactionId}</td>
                  <td>{t.code}</td>
                  <td>{t.originalFileName}</td>
                  <td>{t.processingStartedBy ?? '—'}</td>
                  <td className="digital-typing-page__reason">{t.failureReason ?? '—'}</td>
                  <td>
                    <button type="button" onClick={() => handleRetry(t.transactionId)} disabled={retryingId === t.transactionId}>
                      {retryingId === t.transactionId ? 'Retrying…' : 'Retry extraction'}
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}

/**
 * Pages are counted live as Gemini streams each batch back, so the bar moves page by page rather
 * than jumping when a whole multi-page batch finishes. Once every page is read the job is still
 * UNDER_PROCESSING while questions are saved (and diagrams cropped), so the label says so instead
 * of sitting silently at 100%.
 */
function PageProgress({ transaction }: { transaction: ManuscriptProcessingTransaction }) {
  const total = transaction.totalPages ?? 0;
  const found = transaction.questionsFound;

  // Before the first page completes, Gemini is still analysing the pages and streams nothing
  // back — often half the run on a short paper — so an empty, unmoving 0% bar would look frozen.
  if (transaction.pagesProcessed === 0) {
    return <IndeterminateProgress label="Reading the manuscript…" startedAt={transaction.processingStartedAt} />;
  }

  const done = Math.min(transaction.pagesProcessed, total);
  const percent = total > 0 ? Math.round((done / total) * 100) : 0;
  const allRead = done >= total;

  return (
    <>
      <div className="digital-typing-page__progress-bar">
        <div className="digital-typing-page__progress-fill" style={{ width: `${percent}%` }} />
      </div>
      <span className="digital-typing-page__progress-label">
        {allRead
          ? `All ${total} pages read — saving questions…`
          : `${done} of ${total} pages read (${percent}%)`}
        {found > 0 && ` · ${found} question${found === 1 ? '' : 's'} found so far`}
      </span>
    </>
  );
}

function IndeterminateProgress({ label, startedAt }: { label: string; startedAt: string | null }) {
  const now = useNow(1000);
  const elapsedSeconds = startedAt ? Math.max(0, Math.floor((now - new Date(startedAt).getTime()) / 1000)) : null;

  return (
    <>
      <div className="digital-typing-page__progress-bar digital-typing-page__progress-bar--indeterminate">
        <div className="digital-typing-page__progress-fill" />
      </div>
      <span className="digital-typing-page__progress-label">
        {label}
        {elapsedSeconds !== null && ` ${formatElapsed(elapsedSeconds)} elapsed`}
      </span>
    </>
  );
}

/** Re-renders on its own tick so the elapsed timer keeps counting even if a poll is slow or fails. */
function useNow(intervalMs: number): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), intervalMs);
    return () => clearInterval(timer);
  }, [intervalMs]);
  return now;
}

function formatElapsed(totalSeconds: number): string {
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;
  return `${minutes}:${String(seconds).padStart(2, '0')}`;
}

function statusHeading(status: ManuscriptProcessingTransaction['status']): string {
  switch (status) {
    case 'PENDING_PROCESSING':
      return 'Starting extraction…';
    case 'UNDER_PROCESSING':
      return 'Extracting questions…';
    case 'PROCESSED':
      return 'Extraction complete';
    case 'FAILED':
      return 'Extraction failed';
    default:
      return status;
  }
}
