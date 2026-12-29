import axios from 'axios';
import { type ReactNode, useEffect, useMemo, useRef, useState } from 'react';
import { Document, Page, pdfjs } from 'react-pdf';
import workerSrc from 'pdfjs-dist/build/pdf.worker.min.mjs?url';
import { useSearchParams } from 'react-router-dom';
import apiClient from '../api/client';
import {
  detectPageOrientation,
  getManuscriptPreview,
  getPreviewQueue,
  saveManuscriptPreview,
  type ManuscriptPreview,
  type ManuscriptProcessingTransaction,
  type OrientationSuggestions,
} from '../api/manuscriptProcessing';
import Pager from '../components/Pager';
import './PreviewManuscriptPage.css';

pdfjs.GlobalWorkerOptions.workerSrc = workerSrc;

const THUMB_WIDTH = 170;

type Turns = Record<number, number>;

const norm = (deg: number) => ((deg % 360) + 360) % 360;

function errorMessage(err: unknown, fallback: string): string {
  return axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : fallback;
}

/**
 * Preview Manuscript — between Receiving Manuscript and Digital Typing. Shows every page so the
 * user can turn the ones scanned the wrong way (90° at a time); saving writes a turned copy that
 * extraction uses, and releases the manuscript to Digital Typing (which refuses it until then).
 * The AI checks the pages when a manuscript is opened and marks the ones that look turned.
 */
export default function PreviewManuscriptPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const openId = searchParams.get('tx');

  const [queue, setQueue] = useState<ManuscriptProcessingTransaction[] | null>(null);
  const [queueLoading, setQueueLoading] = useState(false);
  const [queueError, setQueueError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState<'all' | 'pending' | 'saved'>('all');
  const [page, setPage] = useState(0); // 0-based
  const [pageSize, setPageSize] = useState(25);

  const loadQueue = async () => {
    setQueueError(null);
    setQueueLoading(true);
    try {
      setQueue(await getPreviewQueue());
      setPage(0);
    } catch {
      setQueueError('Could not load the manuscripts waiting for preview');
    } finally {
      setQueueLoading(false);
    }
  };

  useEffect(() => {
    if (!openId) loadQueue();
  }, [openId]);

  const open = (transactionId: string) => {
    setNotice(null);
    setSearchParams({ tx: transactionId });
  };

  const close = (message?: string) => {
    setNotice(message ?? null);
    setSearchParams({});
  };

  if (openId) {
    return <PreviewEditor key={openId} transactionId={openId} onClose={close} />;
  }

  const waiting = queue?.filter((t) => !t.previewConfirmed).length ?? 0;
  const normalizedQuery = search.trim().toLowerCase();
  const filteredQueue = (queue ?? []).filter((t) => {
    if (statusFilter === 'pending' && t.previewConfirmed) return false;
    if (statusFilter === 'saved' && !t.previewConfirmed) return false;
    if (!normalizedQuery) return true;
    return [t.transactionId, t.code, t.subjectName, t.originalFileName, t.uploadedBy, t.previewConfirmedBy]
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
      disabled={queueLoading}
      onPageChange={(p) => setPage(Math.min(Math.max(0, p), Math.max(0, totalPages - 1)))}
      onPageSizeChange={(size) => {
        setPageSize(size);
        setPage(0);
      }}
    />
  );

  return (
    <div className="preview-page">
      <div className="preview-page__toolbar">
        <p className="preview-page__hint">
          Manuscripts waiting for Digital Typing. Open one, check that every page is upright, turn any that
          are not, and save — Digital Typing takes a manuscript only after its preview is saved.
        </p>
        <button
          type="button"
          className={`preview-page__refresh-btn${queueLoading ? ' is-spinning' : ''}`}
          onClick={loadQueue}
          disabled={queueLoading}
          title={queueLoading ? 'Refreshing…' : 'Refresh'}
          aria-label="Refresh"
        >
          <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <path d="M21 12a9 9 0 1 1-2.64-6.36L21 8" />
            <polyline points="21 3 21 8 16 8" />
          </svg>
          <span>{queueLoading ? 'Refreshing…' : 'Refresh'}</span>
        </button>
      </div>

      {notice && <p className="preview-page__notice">{notice}</p>}
      {queueError && <p className="login-form__error">{queueError}</p>}

      {queue && (
        <div className="preview-page__list">
          {queue.length === 0 ? (
            <p className="group-search-results__empty">No manuscripts are waiting.</p>
          ) : (
            <>
              <p className="preview-page__count">
                {waiting === 0 ? 'All previewed.' : `${waiting} of ${queue.length} still to preview.`}
              </p>
              <div className="preview-page__filter-bar">
                <div className="preview-page__search-wrap">
                  <svg className="preview-page__search-icon" viewBox="0 0 24 24" aria-hidden="true">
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
                    className="preview-page__search"
                    value={search}
                    onChange={(e) => {
                      setSearch(e.target.value);
                      setPage(0);
                    }}
                    placeholder="Search (ID, code, subject, file, user)…"
                  />
                </div>
                <select
                  className="preview-page__status-filter"
                  value={statusFilter}
                  onChange={(e) => {
                    setStatusFilter(e.target.value as 'all' | 'pending' | 'saved');
                    setPage(0);
                  }}
                  aria-label="Filter by preview status"
                >
                  <option value="all">All statuses</option>
                  <option value="pending">Not previewed</option>
                  <option value="saved">Saved</option>
                </select>
                {(search || statusFilter !== 'all') && (
                  <button
                    type="button"
                    className="login-form__toggle-password preview-page__clear-btn"
                    onClick={() => {
                      setSearch('');
                      setStatusFilter('all');
                      setPage(0);
                    }}
                  >
                    Clear
                  </button>
                )}
              </div>
              {filteredQueue.length === 0 ? (
                <p className="group-search-results__empty">No manuscripts match the current filter.</p>
              ) : (
                <>
                  {pager}
              <table className="group-table preview-page__table">
                <thead>
                  <tr>
                    <th>S.N.</th>
                    <th>Transaction ID</th>
                    <th>Code</th>
                    <th>Subject</th>
                    <th>File</th>
                    <th>Received by</th>
                    <th>Received at</th>
                    <th>Preview</th>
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
                        {t.previewConfirmed ? (
                          <span className="preview-page__status preview-page__status--done">
                            Saved{t.previewConfirmedBy ? ` by ${t.previewConfirmedBy}` : ''}
                          </span>
                        ) : (
                          <span className="preview-page__status">Not previewed</span>
                        )}
                      </td>
                      <td>
                        <button
                          type="button"
                          className="preview-page__action-icon-btn"
                          title={t.previewConfirmed ? 'Preview again' : 'Preview'}
                          aria-label={t.previewConfirmed ? 'Preview again' : 'Preview'}
                          onClick={() => open(t.transactionId)}
                        >
                          <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                            <path d="M1 12s4-7 11-7 11 7 11 7-4 7-11 7-11-7-11-7z" />
                            <circle cx="12" cy="12" r="3" />
                          </svg>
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

type CheckState = 'idle' | 'checking' | 'done' | 'failed';

function PreviewEditor({ transactionId, onClose }: { transactionId: string; onClose: (message?: string) => void }) {
  const [preview, setPreview] = useState<ManuscriptPreview | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [fileUrl, setFileUrl] = useState<string | null>(null);
  const [isPdf, setIsPdf] = useState(true);
  const [numPages, setNumPages] = useState(0);
  /** Each page's own /Rotate (react-pdf's rotate prop is absolute, so a turn is added to it). */
  const [baseRotation, setBaseRotation] = useState<Record<number, number>>({});
  const [turns, setTurns] = useState<Turns>({});
  const [suggestions, setSuggestions] = useState<OrientationSuggestions | null>(null);
  const [check, setCheck] = useState<CheckState>('idle');
  const [checkError, setCheckError] = useState<string | null>(null);
  const [enlarged, setEnlarged] = useState<number | null>(null);
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    let objectUrl: string | null = null;

    getManuscriptPreview(transactionId)
      .then((p) => {
        if (cancelled) return;
        setPreview(p);
        setSuggestions(p.suggestions);
      })
      .catch((err) => !cancelled && setLoadError(errorMessage(err, 'Could not load this manuscript')));

    apiClient
      .get(`/api/v1/tenant/manuscript-transactions/${transactionId}/file`, { responseType: 'blob' })
      .then((response) => {
        if (cancelled) return;
        const blob = response.data as Blob;
        setIsPdf(blob.type === 'application/pdf');
        if (blob.type !== 'application/pdf') setNumPages(1);
        objectUrl = URL.createObjectURL(blob);
        setFileUrl(objectUrl);
      })
      .catch(() => !cancelled && setLoadError('Could not load the manuscript file'));

    return () => {
      cancelled = true;
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [transactionId]);

  const runCheck = async () => {
    setCheck('checking');
    setCheckError(null);
    try {
      setSuggestions(await detectPageOrientation(transactionId));
      setCheck('done');
    } catch (err) {
      setCheck('failed');
      setCheckError(errorMessage(err, 'The automatic orientation check did not work'));
    }
  };

  // Checks automatically the first time a manuscript is opened; the result is kept for this file.
  useEffect(() => {
    if (preview && preview.manuscript.status === 'PENDING_PROCESSING' && preview.suggestions === null && check === 'idle') {
      runCheck();
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [preview]);

  const turnOf = (page: number) => turns[page] ?? 0;
  const setTurn = (page: number, delta: number) =>
    setTurns((prev) => ({ ...prev, [page]: norm((prev[page] ?? 0) + delta) }));
  const turnAll = (delta: number) =>
    setTurns((prev) => {
      const next: Turns = {};
      for (let p = 1; p <= numPages; p++) next[p] = norm((prev[p] ?? 0) + delta);
      return next;
    });

  /** The turn the AI still suggests for a page, after the turn already set on screen (0 = looks upright). */
  const remainingSuggestion = (page: number): number | null => {
    const s = suggestions?.[page - 1];
    return s === null || s === undefined ? null : norm(s - turnOf(page));
  };

  const flagged = useMemo(() => {
    const pages: number[] = [];
    for (let p = 1; p <= numPages; p++) {
      const r = remainingSuggestion(p);
      if (r !== null && r !== 0) pages.push(p);
    }
    return pages;
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [suggestions, turns, numPages]);

  const unsure = useMemo(() => (suggestions ?? []).filter((s) => s === null).length, [suggestions]);

  const applySuggestions = () =>
    setTurns((prev) => {
      const next = { ...prev };
      flagged.forEach((p) => {
        next[p] = norm(suggestions?.[p - 1] ?? 0);
      });
      return next;
    });

  const changed = Object.entries(turns).filter(([, d]) => d !== 0);

  const handleBack = () => {
    if (changed.length > 0 && !window.confirm('Your page turns are not saved. Leave without saving?')) return;
    onClose();
  };

  const handleSave = async () => {
    setSaving(true);
    setSaveError(null);
    try {
      await saveManuscriptPreview(
        transactionId,
        changed.map(([page, degrees]) => ({ page: Number(page), degrees })),
      );
      onClose(
        `${transactionId} saved${changed.length > 0 ? ` — ${changed.length} page${changed.length === 1 ? '' : 's'} turned` : ''}. It is ready for Digital Typing.`,
      );
    } catch (err) {
      setSaveError(errorMessage(err, 'Could not save the preview'));
    } finally {
      setSaving(false);
    }
  };

  // Warn before closing the tab with unsaved turns.
  useEffect(() => {
    if (changed.length === 0) return;
    const warn = (e: BeforeUnloadEvent) => e.preventDefault();
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, [changed.length]);

  if (loadError) {
    return (
      <div className="preview-page">
        <p className="login-form__error">{loadError}</p>
        <button type="button" className="login-form__toggle-password preview-page__back" onClick={() => onClose()}>
          Back to list
        </button>
      </div>
    );
  }

  const manuscript = preview?.manuscript;
  const editable = manuscript?.status === 'PENDING_PROCESSING';

  const rotateFor = (page: number) => {
    const base = baseRotation[page];
    return base === undefined && turnOf(page) === 0 ? undefined : norm((base ?? 0) + turnOf(page));
  };

  const pageCard = (page: number) => {
    const suggestion = remainingSuggestion(page);
    return (
      <div key={page} className={`preview-thumb${turnOf(page) ? ' preview-thumb--turned' : ''}`}>
        <button type="button" className="preview-thumb__image" onClick={() => setEnlarged(page)} title="Enlarge">
          {isPdf ? (
            <LazyPdfPage
              pageNumber={page}
              width={THUMB_WIDTH}
              rotate={rotateFor(page)}
              onBaseRotation={(r) => setBaseRotation((prev) => (prev[page] === r ? prev : { ...prev, [page]: r }))}
            />
          ) : (
            fileUrl && <TurnedImage src={fileUrl} turn={turnOf(page)} size={THUMB_WIDTH} />
          )}
        </button>
        <div className="preview-thumb__footer">
          <span className="preview-thumb__label">Page {page}</span>
          {editable && (
            <span className="preview-thumb__buttons">
              <button type="button" onClick={() => setTurn(page, -90)} title="Turn left 90°" aria-label={`Turn page ${page} left`}>
                ⟲
              </button>
              <button type="button" onClick={() => setTurn(page, 90)} title="Turn right 90°" aria-label={`Turn page ${page} right`}>
                ⟳
              </button>
            </span>
          )}
        </div>
        {turnOf(page) !== 0 && <span className="preview-thumb__tag">Turned {turnOf(page)}°</span>}
        {suggestion !== null && suggestion !== 0 && (
          <button
            type="button"
            className="preview-thumb__tag preview-thumb__tag--warn"
            onClick={() => editable && setTurn(page, suggestion)}
            title="Apply this suggestion"
          >
            Looks turned — {suggestion === 180 ? 'upside down' : suggestion === 90 ? 'turn right' : 'turn left'}
          </button>
        )}
      </div>
    );
  };

  return (
    <div className="preview-page">
      <div className="preview-page__header">
        <div className="preview-page__title">
          <span className="dashboard-page__mono">{transactionId}</span>
          {manuscript && (
            <span className="preview-page__meta">
              {[manuscript.code, manuscript.subjectName, manuscript.originalFileName].filter(Boolean).join(' · ')}
              {numPages > 0 && ` · ${numPages} page${numPages === 1 ? '' : 's'}`}
            </span>
          )}
        </div>
        <div className="preview-page__actions">
          <button type="button" className="login-form__toggle-password" onClick={handleBack}>
            Back to list
          </button>
          {editable && (
            <>
              <button type="button" className="login-form__toggle-password" onClick={() => turnAll(-90)} disabled={!numPages}>
                ⟲ Turn all left
              </button>
              <button type="button" className="login-form__toggle-password" onClick={() => turnAll(90)} disabled={!numPages}>
                Turn all right ⟳
              </button>
              <button type="button" className="login-form__toggle-password" onClick={() => setTurns({})} disabled={changed.length === 0}>
                Undo turns
              </button>
              <button type="button" className="login-form__submit" onClick={handleSave} disabled={saving || !numPages}>
                {saving ? 'Saving…' : 'Save manuscript'}
              </button>
            </>
          )}
        </div>
      </div>

      {manuscript && !editable && (
        <p className="preview-page__notice">
          This manuscript has already gone to Digital Typing ({manuscript.status}) — its pages can be viewed but not turned.
        </p>
      )}
      {saveError && <p className="login-form__error">{saveError}</p>}

      {editable && (
        <div className={`preview-page__check${flagged.length > 0 ? ' preview-page__check--warn' : ''}`}>
          {check === 'checking' && <span>Checking page orientation… you can turn pages meanwhile.</span>}
          {check === 'failed' && (
            <>
              <span>{checkError} — check the pages yourself, or</span>
              <button type="button" className="login-form__toggle-password" onClick={runCheck}>
                Try again
              </button>
            </>
          )}
          {check !== 'checking' && check !== 'failed' && suggestions && (
            <>
              <span>
                {flagged.length === 0
                  ? 'All pages look upright.'
                  : `${flagged.length} page${flagged.length === 1 ? '' : 's'} look${flagged.length === 1 ? 's' : ''} turned: ${flagged.join(', ')}.`}
                {unsure > 0 && ` ${unsure} page${unsure === 1 ? '' : 's'} could not be checked — look at ${unsure === 1 ? 'it' : 'them'} yourself.`}
                {' '}Please still glance through every page.
              </span>
              {flagged.length > 0 && (
                <button type="button" className="login-form__submit" onClick={applySuggestions}>
                  Apply all suggestions
                </button>
              )}
            </>
          )}
        </div>
      )}

      {fileUrl &&
        (isPdf ? (
          <Document
            file={fileUrl}
            onLoadSuccess={({ numPages: n }) => setNumPages(n)}
            onLoadError={() => setLoadError('Could not open the manuscript PDF')}
            loading={<p className="preview-page__hint">Opening the manuscript…</p>}
            className="preview-page__document"
          >
            <div className="preview-page__grid">{Array.from({ length: numPages }, (_, i) => pageCard(i + 1))}</div>
            {enlarged !== null && (
              <EnlargedPage
                page={enlarged}
                numPages={numPages}
                editable={!!editable}
                turn={turnOf(enlarged)}
                onTurn={(d) => setTurn(enlarged, d)}
                onNavigate={setEnlarged}
                onClose={() => setEnlarged(null)}
              >
                {(width) => <Page pageNumber={enlarged} width={width} rotate={rotateFor(enlarged)} renderTextLayer={false} renderAnnotationLayer={false} />}
              </EnlargedPage>
            )}
          </Document>
        ) : (
          <>
            <div className="preview-page__grid">{pageCard(1)}</div>
            {enlarged !== null && (
              <EnlargedPage
                page={1}
                numPages={1}
                editable={!!editable}
                turn={turnOf(1)}
                onTurn={(d) => setTurn(1, d)}
                onNavigate={setEnlarged}
                onClose={() => setEnlarged(null)}
              >
                {(width) => <TurnedImage src={fileUrl} turn={turnOf(1)} size={width} />}
              </EnlargedPage>
            )}
          </>
        ))}
    </div>
  );
}

/** Renders a page only once it scrolls near the view — a 100-page paper would otherwise draw every page at once. */
function LazyPdfPage({
  pageNumber,
  width,
  rotate,
  onBaseRotation,
}: {
  pageNumber: number;
  width: number;
  rotate: number | undefined;
  onBaseRotation: (rotation: number) => void;
}) {
  const ref = useRef<HTMLDivElement>(null);
  const [visible, setVisible] = useState(false);

  useEffect(() => {
    const node = ref.current;
    if (!node || visible) return;
    const observer = new IntersectionObserver(
      (entries) => {
        if (entries.some((e) => e.isIntersecting)) setVisible(true);
      },
      { rootMargin: '600px 0px' },
    );
    observer.observe(node);
    return () => observer.disconnect();
  }, [visible]);

  return (
    <div ref={ref} className="preview-thumb__canvas" style={{ minHeight: visible ? undefined : width * 1.3 }}>
      {visible && (
        <Page
          pageNumber={pageNumber}
          width={width}
          rotate={rotate}
          renderTextLayer={false}
          renderAnnotationLayer={false}
          onLoadSuccess={(page) => onBaseRotation(page.rotate)}
          loading={<span className="preview-thumb__loading">…</span>}
        />
      )}
    </div>
  );
}

/** A single-image manuscript, turned in a square box so a quarter turn never overflows. */
function TurnedImage({ src, turn, size }: { src: string; turn: number; size: number }) {
  return (
    <div className="preview-image" style={{ width: size, height: size }}>
      <img src={src} alt="Manuscript page" style={{ transform: `rotate(${turn}deg)` }} />
    </div>
  );
}

function EnlargedPage({
  page,
  numPages,
  editable,
  turn,
  onTurn,
  onNavigate,
  onClose,
  children,
}: {
  page: number;
  numPages: number;
  editable: boolean;
  turn: number;
  onTurn: (delta: number) => void;
  onNavigate: (page: number) => void;
  onClose: () => void;
  children: (width: number) => ReactNode;
}) {
  const width = Math.min(820, Math.max(280, window.innerWidth - 120));

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
      if (e.key === 'ArrowRight' && page < numPages) onNavigate(page + 1);
      if (e.key === 'ArrowLeft' && page > 1) onNavigate(page - 1);
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [page, numPages, onClose, onNavigate]);

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal preview-enlarged" onClick={(e) => e.stopPropagation()}>
        <div className="modal__header">
          <h2>
            Page {page} of {numPages}
            {turn !== 0 && <span className="preview-enlarged__turn"> · turned {turn}°</span>}
          </h2>
          <div className="preview-enlarged__controls">
            <button type="button" onClick={() => onNavigate(page - 1)} disabled={page <= 1} aria-label="Previous page">
              ‹
            </button>
            <button type="button" onClick={() => onNavigate(page + 1)} disabled={page >= numPages} aria-label="Next page">
              ›
            </button>
            {editable && (
              <>
                <button type="button" onClick={() => onTurn(-90)} title="Turn left 90°">
                  ⟲ Left
                </button>
                <button type="button" onClick={() => onTurn(90)} title="Turn right 90°">
                  Right ⟳
                </button>
              </>
            )}
            <button type="button" className="modal__close" onClick={onClose} aria-label="Close">
              ×
            </button>
          </div>
        </div>
        <div className="preview-enlarged__page">{children(width)}</div>
      </div>
    </div>
  );
}
