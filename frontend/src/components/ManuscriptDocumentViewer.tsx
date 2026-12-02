import { forwardRef, useEffect, useImperativeHandle, useRef, useState } from 'react';
import { Document, Page, pdfjs } from 'react-pdf';
import workerSrc from 'pdfjs-dist/build/pdf.worker.min.mjs?url';
import apiClient from '../api/client';
import './ManuscriptDocumentViewer.css';

pdfjs.GlobalWorkerOptions.workerSrc = workerSrc;

const MIN_SCALE = 0.5;
const MAX_SCALE = 3;
const SCALE_STEP = 0.2;

/** Pages turned for reading only (user's choice, 2026-11-07): the stored scan never changes — Preview
 * is where the file itself is turned. Kept per manuscript in this browser, so it stays turned on return. */
type Turns = Record<number, number>;
const turnsKey = (transactionId: string) => `manuscriptViewer.turns.${transactionId}`;

function readTurns(transactionId: string): Turns {
  try {
    const raw = localStorage.getItem(turnsKey(transactionId));
    return raw ? (JSON.parse(raw) as Turns) : {};
  } catch {
    return {};
  }
}

function writeTurns(transactionId: string, turns: Turns) {
  try {
    localStorage.setItem(turnsKey(transactionId), JSON.stringify(turns));
  } catch {
    // storage full or blocked — the turn still applies until the page is left
  }
}

export interface ManuscriptDocumentViewerHandle {
  /** Scrolls the given 1-indexed page into view — a no-op for a single-image manuscript. */
  jumpToPage: (page: number) => void;
}

interface Props {
  transactionId: string;
}

/**
 * Split-screen "View Original Document" pane for the Error Report — fetches the manuscript's
 * source file (authenticated, since it's just another tenant API route) and renders it with
 * zoom, continuous scroll, and page navigation. Most manuscripts are PDFs, but Receiving
 * Manuscript also accepts a single image upload directly, so this branches on the content type
 * the file endpoint itself reports rather than assuming a PDF.
 */
const ManuscriptDocumentViewer = forwardRef<ManuscriptDocumentViewerHandle, Props>(
  function ManuscriptDocumentViewer({ transactionId }, ref) {
    const [fileUrl, setFileUrl] = useState<string | null>(null);
    const [isPdf, setIsPdf] = useState(true);
    const [error, setError] = useState<string | null>(null);
    const [numPages, setNumPages] = useState(0);
    const [currentPage, setCurrentPage] = useState(1);
    const [scale, setScale] = useState(1);
    // 100% = the page fits the pane's width; zooming grows it past the pane (it then scrolls).
    const [paneWidth, setPaneWidth] = useState(0);
    const [turns, setTurns] = useState<Turns>(() => readTurns(transactionId));
    // Each page's own /Rotate — react-pdf's rotate is absolute, so a turn is added to it.
    const [baseRotation, setBaseRotation] = useState<Record<number, number>>({});

    const pageRefs = useRef<Map<number, HTMLDivElement>>(new Map());
    const canvasRef = useRef<HTMLDivElement>(null);

    useEffect(() => {
      let cancelled = false;
      let objectUrl: string | null = null;

      setFileUrl(null);
      setError(null);
      setNumPages(0);
      setCurrentPage(1);
      setTurns(readTurns(transactionId));
      setBaseRotation({});

      apiClient
        .get(`/api/v1/tenant/manuscript-transactions/${transactionId}/file`, { responseType: 'blob' })
        .then((response) => {
          if (cancelled) return;
          const blob = response.data as Blob;
          setIsPdf(blob.type === 'application/pdf');
          objectUrl = URL.createObjectURL(blob);
          setFileUrl(objectUrl);
        })
        .catch(() => {
          if (!cancelled) setError('Could not load the original document');
        });

      return () => {
        cancelled = true;
        if (objectUrl) URL.revokeObjectURL(objectUrl);
      };
    }, [transactionId]);

    useEffect(() => {
      const canvas = canvasRef.current;
      if (!canvas) return;
      const measure = () => setPaneWidth(Math.max(0, canvas.clientWidth - 24)); // less the canvas padding
      measure();
      const observer = new ResizeObserver(measure);
      observer.observe(canvas);
      return () => observer.disconnect();
    }, []);

    // Scrolls only the viewer's own canvas — scrollIntoView would also scroll the page around it,
    // pulling a side-by-side pane (e.g. the questions on Paper QC) out of place.
    const scrollToPage = (page: number) => {
      const node = pageRefs.current.get(page);
      const canvas = canvasRef.current;
      if (!node || !canvas) return;
      const top = canvas.scrollTop + node.getBoundingClientRect().top - canvas.getBoundingClientRect().top - 8;
      canvas.scrollTo({ top, behavior: 'smooth' });
    };

    useImperativeHandle(ref, () => ({
      jumpToPage: (page: number) => {
        if (!isPdf) return;
        const clamped = Math.min(Math.max(page, 1), numPages || page);
        setCurrentPage(clamped);
        scrollToPage(clamped);
      },
    }));

    const turn = (pages: number[], degrees: number) => {
      setTurns((current) => {
        const next = { ...current };
        for (const page of pages) {
          const value = (((next[page] ?? 0) + degrees) % 360 + 360) % 360;
          if (value) next[page] = value;
          else delete next[page];
        }
        writeTurns(transactionId, next);
        return next;
      });
    };
    const allPages = () => (isPdf ? Array.from({ length: numPages }, (_, i) => i + 1) : [1]);
    const rotateFor = (page: number) => (baseRotation[page] === undefined ? undefined : (baseRotation[page] + (turns[page] ?? 0)) % 360);

    const goToPage = (page: number) => {
      const clamped = Math.min(Math.max(page, 1), numPages);
      setCurrentPage(clamped);
      scrollToPage(clamped);
    };

    return (
      <div className="manuscript-viewer">
        <div className="manuscript-viewer__toolbar">
          <div className="manuscript-viewer__zoom">
            <button type="button" onClick={() => setScale((s) => Math.max(MIN_SCALE, s - SCALE_STEP))} disabled={scale <= MIN_SCALE}>
              −
            </button>
            <span>{Math.round(scale * 100)}%</span>
            <button type="button" onClick={() => setScale((s) => Math.min(MAX_SCALE, s + SCALE_STEP))} disabled={scale >= MAX_SCALE}>
              +
            </button>
          </div>
          <div className="manuscript-viewer__rotate">
            <button type="button" title="Turn this page left (only on your screen)" aria-label="Turn page left"
              onClick={() => turn([isPdf ? currentPage : 1], -90)} disabled={!fileUrl}>⟲</button>
            <button type="button" title="Turn this page right (only on your screen)" aria-label="Turn page right"
              onClick={() => turn([isPdf ? currentPage : 1], 90)} disabled={!fileUrl}>⟳</button>
            {isPdf && numPages > 1 && (
              <button type="button" title="Turn every page right (only on your screen)" onClick={() => turn(allPages(), 90)}>
                Rotate all ⟳
              </button>
            )}
          </div>
          {isPdf && numPages > 0 && (
            <div className="manuscript-viewer__pages">
              <button type="button" onClick={() => goToPage(currentPage - 1)} disabled={currentPage <= 1}>
                ← Previous
              </button>
              <span>
                Page {currentPage} of {numPages}
              </span>
              <button type="button" onClick={() => goToPage(currentPage + 1)} disabled={currentPage >= numPages}>
                Next →
              </button>
            </div>
          )}
        </div>

        <div className="manuscript-viewer__canvas" ref={canvasRef}>
          {error && <p className="login-form__error">{error}</p>}
          {!error && !fileUrl && <p className="group-search-results__empty">Loading document…</p>}
          {!error && fileUrl && isPdf && (
            <Document
              file={fileUrl}
              onLoadSuccess={({ numPages: n }) => setNumPages(n)}
              onLoadError={() => setError('Could not render this PDF')}
              loading={<p className="group-search-results__empty">Loading document…</p>}
            >
              {Array.from({ length: numPages }, (_, i) => i + 1).map((page) => (
                <div
                  key={page}
                  ref={(node) => {
                    if (node) pageRefs.current.set(page, node);
                    else pageRefs.current.delete(page);
                  }}
                  className="manuscript-viewer__page"
                >
                  <Page
                    pageNumber={page}
                    rotate={rotateFor(page)}
                    onLoadSuccess={(loaded) => setBaseRotation((prev) => (prev[page] === loaded.rotate ? prev : { ...prev, [page]: loaded.rotate }))}
                    {...(paneWidth > 0 ? { width: Math.round(paneWidth * scale) } : { scale })}
                    renderTextLayer={false}
                    renderAnnotationLayer={false}
                  />
                </div>
              ))}
            </Document>
          )}
          {!error && fileUrl && !isPdf && (
            <img
              src={fileUrl}
              alt="Manuscript"
              className="manuscript-viewer__image"
              style={{
                ...(paneWidth > 0 ? { width: Math.round(paneWidth * scale) } : { width: `${scale * 100}%` }),
                transform: turns[1] ? `rotate(${turns[1]}deg)` : undefined,
              }}
            />
          )}
        </div>
      </div>
    );
  },
);

export default ManuscriptDocumentViewer;
