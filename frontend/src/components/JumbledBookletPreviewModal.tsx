import { useEffect, useMemo, useRef, useState } from 'react';
import { getManuscriptCover, type BookletSeries, type ManuscriptCoverResponse } from '../api/coverPages';
import { getIdmlFormat, previewIdml, type IdmlFormatView, type PreviewData, type PreviewQuestion, type PreviewRun } from '../api/idmlExport';
import type { CopyExportInput, JumblingCopy, JumblingResult } from '../api/jumbling';
import { adaptPageItemForSeries, ensureCoverPageArrays, layoutCoverPagesWithOverflow } from '../utils/coverPageLayout';
import CoverPageSheet from './CoverPageSheet';
import IdmlPreview, { type PreviewSettings } from './IdmlPreview';
import './CoverPageDesigner.css';

interface JumbledBookletPreviewModalProps {
  transactionId: string;
  manuscriptName: string;
  result: JumblingResult;
  exportCopyInputs?: Record<number, CopyExportInput>;
  onClose: () => void;
}

const DEFAULT_SERIES_LETTERS: BookletSeries[] = ['A', 'B', 'C', 'D'];
const IDML_PAGE_PX_WIDTH = 595.28 * (96 / 72); // ~793.7px
const COVER_SHEET_PX_WIDTH = 595;

function toSeriesLetter(raw: string | undefined, fallbackIdx: number): BookletSeries {
  const cleaned = (raw ?? '').trim().toUpperCase();
  if (cleaned === 'A' || cleaned === 'B' || cleaned === 'C' || cleaned === 'D') {
    return cleaned;
  }
  const match = cleaned.match(/([ABCD])$/);
  if (match) return match[1] as BookletSeries;
  return DEFAULT_SERIES_LETTERS[fallbackIdx % DEFAULT_SERIES_LETTERS.length];
}

function optionLetterToIndex(letter: string): number {
  const clean = letter.trim().toUpperCase();
  if (!clean) return -1;
  const code = clean.charCodeAt(0) - 65; // A=0, B=1, C=2, D=3...
  return code >= 0 && code < 26 ? code : -1;
}

function reorderOptions(options: PreviewRun[][], mapping: { optionNumberInCopy: string; optionInMaster: string }[]): PreviewRun[][] {
  if (!mapping || mapping.length === 0 || options.length === 0) return options;
  const sorted = [...mapping].sort((a, b) => optionLetterToIndex(a.optionNumberInCopy) - optionLetterToIndex(b.optionNumberInCopy));
  const reordered: PreviewRun[][] = [];
  for (const m of sorted) {
    const idx = optionLetterToIndex(m.optionInMaster);
    if (idx >= 0 && idx < options.length) {
      reordered.push(options[idx]);
    }
  }
  return reordered.length === options.length ? reordered : options;
}

function buildCopyPreviewData(master: PreviewData, copy: JumblingCopy): PreviewData {
  const qByNum = new Map<string, { q: PreviewQuestion; idx: number }>();
  master.questions.forEach((q, idx) => {
    qByNum.set(q.questionNumber, { q, idx });
    qByNum.set(q.questionNumber.replace(/^0+(?=\d)/, ''), { q, idx });
  });

  const sortedMap = [...copy.questionMapping].sort((a, b) => {
    if (a.pageNumberInCopy !== b.pageNumberInCopy) return a.pageNumberInCopy - b.pageNumberInCopy;
    const na = Number(a.newQuestionNumber);
    const nb = Number(b.newQuestionNumber);
    if (Number.isFinite(na) && Number.isFinite(nb)) return na - nb;
    return a.newQuestionNumber.localeCompare(b.newQuestionNumber);
  });

  const questions: PreviewQuestion[] = [];
  const heights: number[] = [];
  const appliedAfterOptions: (number | null)[] = [];
  const appliedAfterQuestion: (number | null)[] = [];
  const appliedBetweenOptions: (number | null)[] = [];
  const countByPage = new Map<number, number>();

  for (const entry of sortedMap) {
    const hit = qByNum.get(entry.originalQuestionNumber) ?? qByNum.get(entry.originalQuestionNumber.replace(/^0+(?=\d)/, ''));
    if (!hit) continue;
    const orig = hit.q;
    const i = hit.idx;
    const newQ: PreviewQuestion = {
      ...orig,
      questionNumber: entry.newQuestionNumber,
      english: {
        ...orig.english,
        options: reorderOptions(orig.english.options, entry.options),
      },
      other: orig.other
        ? {
            ...orig.other,
            options: reorderOptions(orig.other.options, entry.options),
          }
        : null,
    };
    questions.push(newQ);
    heights.push(master.heights[i] ?? 80);
    appliedAfterOptions.push(master.appliedAfterOptions?.[i] ?? null);
    appliedAfterQuestion.push(master.appliedAfterQuestion?.[i] ?? null);
    appliedBetweenOptions.push(master.appliedBetweenOptions?.[i] ?? null);
    countByPage.set(entry.pageNumberInCopy, (countByPage.get(entry.pageNumberInCopy) ?? 0) + 1);
  }

  const orderedPages = [...countByPage.entries()].sort((a, b) => a[0] - b[0]).map(([, count]) => count);

  return {
    ...master,
    questions,
    heights,
    appliedAfterOptions,
    appliedAfterQuestion,
    appliedBetweenOptions,
    check: {
      ...master.check,
      questionsPerPage: orderedPages.length > 0 ? orderedPages : master.check.questionsPerPage,
      contentPages: orderedPages.length > 0 ? orderedPages.length : master.check.contentPages,
    },
  };
}

export default function JumbledBookletPreviewModal({
  transactionId,
  manuscriptName,
  result,
  exportCopyInputs,
  onClose,
}: JumbledBookletPreviewModalProps) {
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [masterPreview, setMasterPreview] = useState<PreviewData | null>(null);
  const [formatView, setFormatView] = useState<IdmlFormatView | null>(null);
  const [cover, setCover] = useState<ManuscriptCoverResponse | null>(null);
  const [selectedTab, setSelectedTab] = useState<string>(
    result.copies.length > 0 ? `copy-${result.copies[0].copyIndex}` : 'master',
  );
  const [zoom, setZoom] = useState(0.65);

  const frontRef = useRef<HTMLDivElement | null>(null);
  const contentRef = useRef<HTMLDivElement | null>(null);
  const backRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    setError(null);
    Promise.all([
      previewIdml(transactionId),
      getIdmlFormat(transactionId).catch(() => null),
      getManuscriptCover(transactionId).catch(() => null),
    ])
      .then(([pv, fv, cv]) => {
        if (cancelled) return;
        setMasterPreview(pv);
        setFormatView(fv);
        setCover(cv);
      })
      .catch(() => {
        if (!cancelled) setError('Could not load the full booklet preview.');
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [transactionId]);

  const seriesTabs = useMemo(() => {
    return result.copies.map((copy, idx) => {
      const configured = exportCopyInputs?.[copy.copyIndex];
      const rawLabel = configured?.series || result.setLabels?.[idx];
      const series = toSeriesLetter(rawLabel, copy.copyIndex - 1);
      const label = rawLabel?.trim() ? `Set ${rawLabel.trim()}` : `Copy ${copy.copyIndex} (${series})`;
      return {
        key: `copy-${copy.copyIndex}`,
        label,
        series,
        header: configured?.header ?? '',
        footer: configured?.footer ?? '',
        copy,
      };
    });
  }, [result, exportCopyInputs]);

  const activeEntry = useMemo(
    () => (selectedTab === 'master' ? null : seriesTabs.find((t) => t.key === selectedTab) ?? null),
    [selectedTab, seriesTabs],
  );

  const activeSeries: BookletSeries = activeEntry?.series ?? cover?.design.series ?? 'A';

  const activePreviewData = useMemo(() => {
    if (!masterPreview) return null;
    if (!activeEntry) return masterPreview;
    return buildCopyPreviewData(masterPreview, activeEntry.copy);
  }, [masterPreview, activeEntry]);

  const previewSettings = useMemo<PreviewSettings>(() => {
    const own: PreviewSettings['own'] = {};
    if (formatView?.questions) {
      for (const q of formatView.questions) {
        if (q.fontSize != null || q.otherFontSize != null || q.spaceAfterQuestion != null || q.spaceAfterOptions != null) {
          own[q.questionNumber] = {
            fontSize: q.fontSize,
            otherFontSize: q.otherFontSize ?? null,
            afterQuestion: q.spaceAfterQuestion,
            afterOptions: q.spaceAfterOptions,
          };
        }
      }
    }
    return {
      fontSize: formatView?.fontSize ?? masterPreview?.check.fontSize ?? 12,
      otherFontSize: formatView?.otherFontSize ?? null,
      afterQuestion: formatView?.spaceAfterQuestion ?? null,
      afterOptions: formatView?.spaceAfterOptions ?? null,
      between: formatView?.spaceBetweenOptions ?? null,
      own,
    };
  }, [formatView, masterPreview]);

  const normalizedCover = useMemo(() => {
    if (!cover?.saved) return null;
    const fCount = cover.design.frontCoverPageCount != null
      ? Math.max(0, cover.design.frontCoverPageCount)
      : cover.includeFrontCover
        ? 1
        : 0;
    const bCount = cover.design.backCoverPageCount != null
      ? Math.max(0, cover.design.backCoverPageCount)
      : cover.includeBackCover
        ? 1
        : 0;
    return ensureCoverPageArrays(cover.design, fCount, bCount);
  }, [cover]);

  const flowedFrontCovers = useMemo(() => {
    if (!normalizedCover) return [];
    const adapted = (normalizedCover.frontPages ?? []).map((p, idx) =>
      adaptPageItemForSeries(p, normalizedCover, activeSeries, idx, true, activeEntry?.header ?? '', activeEntry?.footer ?? ''),
    );
    return layoutCoverPagesWithOverflow(adapted, normalizedCover.bilingual);
  }, [normalizedCover, activeSeries, activeEntry]);

  const flowedBackCovers = useMemo(() => {
    if (!normalizedCover) return [];
    const adapted = (normalizedCover.backPages ?? []).map((p, idx) =>
      adaptPageItemForSeries(p, normalizedCover, activeSeries, idx, false, activeEntry?.header ?? '', activeEntry?.footer ?? ''),
    );
    return layoutCoverPagesWithOverflow(adapted, normalizedCover.bilingual);
  }, [normalizedCover, activeSeries, activeEntry]);

  const hasFront = flowedFrontCovers.length > 0;
  const hasBack = flowedBackCovers.length > 0;
  const contentPages = activePreviewData?.check.contentPages ?? 0;
  const roughPages = activePreviewData?.check.roughWorkPages ?? 0;

  // Covers are STRICTLY part of the target page count — each cover page consumes a spare slot.
  const rawFrontRough = roughPages >= 4 ? 2 : 0;
  const rawBackRough = Math.max(0, roughPages - rawFrontRough);
  let spareFront = rawFrontRough;
  let spareBack = rawBackRough;
  for (let i = 0; i < flowedFrontCovers.length; i++) {
    if (spareFront > 0) spareFront--;
    else if (spareBack > 0) spareBack--;
  }
  for (let i = 0; i < flowedBackCovers.length; i++) {
    if (spareBack > 0) spareBack--;
    else if (spareFront > 0) spareFront--;
  }
  const frontTotal = flowedFrontCovers.length + spareFront;
  const totalPages = frontTotal + contentPages + spareBack + flowedBackCovers.length;

  // Match FrontCoverSheet / BackCoverSheet (595px base) to IdmlPreview's A4 width (~793.7px).
  const coverZoom = zoom * (IDML_PAGE_PX_WIDTH / COVER_SHEET_PX_WIDTH);

  const renderSpareSheet = (pageNumber: number, label: string, roughText?: string) => (
    <div key={`spare-${pageNumber}`} style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 6 }}>
      <span style={{ fontSize: '0.78rem', fontWeight: 700, opacity: 0.7 }}>
        Page {pageNumber} — {label}
      </span>
      <div
        style={{
          zoom: coverZoom,
          width: COVER_SHEET_PX_WIDTH,
          minHeight: 842,
          background: '#fff',
          boxShadow: '0 10px 26px rgba(15,23,42,0.22)',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          color: '#334155',
          fontFamily: "'Times New Roman', Georgia, serif",
          position: 'relative',
          boxSizing: 'border-box',
          border: '1px solid #e2e8f0',
        }}
      >
        <span
          style={{
            position: 'absolute',
            top: 8,
            left: 10,
            fontFamily: 'system-ui, sans-serif',
            fontSize: 9,
            fontWeight: 700,
            textTransform: 'uppercase',
            letterSpacing: '0.05em',
            color: '#64748b',
            background: '#f1f5f9',
            borderRadius: 3,
            padding: '1px 5px',
          }}
        >
          {label}
        </span>
        {roughText ? (
          <strong style={{ fontSize: 18, letterSpacing: '0.04em' }}>{roughText}</strong>
        ) : (
          <span style={{ fontSize: 12, opacity: 0.35, fontFamily: 'system-ui, sans-serif' }}>
            (Intentionally blank)
          </span>
        )}
      </div>
    </div>
  );

  return (
    <div className="cover-designer-backdrop" role="dialog" aria-modal="true" aria-label="Full Booklet Preview">
      <div className="cover-designer-modal" style={{ width: 'min(1480px, 98vw)', height: 'min(94vh, 980px)' }}>
        <div className="cover-designer-header">
          <div>
            <h3>Full Booklet Preview — All Series</h3>
            <div className="cover-designer-header__meta">
              {manuscriptName} · {transactionId}
              {!loading && activePreviewData && (
                <>
                  {' '}
                  · <strong>{totalPages} target pages</strong> (
                  {hasFront ? `${flowedFrontCovers.length} Front` : ''}
                  {spareFront > 0 ? `${hasFront ? ' + ' : ''}${spareFront} ${hasFront ? 'Empty' : 'Front'}` : ''}
                  {(hasFront || spareFront > 0) ? ' + ' : ''}
                  {contentPages} Content
                  {spareBack > 0 ? ` + ${spareBack} Rough Work` : ''}
                  {hasBack ? ` + ${flowedBackCovers.length} Back` : ''})
                </>
              )}
            </div>
          </div>
          <div className="cover-designer-header__actions">
            <label style={{ fontSize: '0.82rem', display: 'inline-flex', alignItems: 'center', gap: 6 }}>
              Zoom
              <select value={zoom} onChange={(e) => setZoom(Number(e.target.value))}>
                <option value={0.4}>40%</option>
                <option value={0.5}>50%</option>
                <option value={0.65}>65%</option>
                <option value={0.8}>80%</option>
                <option value={1}>100%</option>
              </select>
            </label>
            <button type="button" className="cover-btn-small" onClick={onClose}>
              Close
            </button>
          </div>
        </div>

        <div className="cover-designer-preview__toolbar" style={{ gap: '0.5rem' }}>
          <strong style={{ marginRight: 4 }}>Series:</strong>
          <button
            type="button"
            className="cover-btn-small"
            style={selectedTab === 'master' ? { borderColor: 'var(--accent, #3f6fd8)', background: 'rgba(63,111,216,0.1)', fontWeight: 700 } : undefined}
            onClick={() => setSelectedTab('master')}
          >
            Master ({cover?.saved ? `Series ${cover.design.series}` : 'Original'})
          </button>
          {seriesTabs.map((t) => (
            <button
              key={t.key}
              type="button"
              className="cover-btn-small"
              style={selectedTab === t.key ? { borderColor: 'var(--accent, #3f6fd8)', background: 'rgba(63,111,216,0.1)', fontWeight: 700 } : undefined}
              onClick={() => setSelectedTab(t.key)}
            >
              {t.label}
            </button>
          ))}
          <span style={{ marginLeft: 'auto', display: 'inline-flex', gap: 6 }}>
            {hasFront && (
              <button
                type="button"
                className="cover-btn-small"
                onClick={() => frontRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })}
              >
                Front Cover
              </button>
            )}
            <button
              type="button"
              className="cover-btn-small"
              onClick={() => contentRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })}
            >
              Content Pages
            </button>
            {hasBack && (
              <button
                type="button"
                className="cover-btn-small"
                onClick={() => backRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })}
              >
                Back Cover
              </button>
            )}
          </span>
        </div>

        <div
          style={{
            flex: 1,
            overflowY: 'auto',
            background: '#e9edf2',
            padding: '1.25rem',
            display: 'flex',
            flexDirection: 'column',
            alignItems: 'center',
            gap: '1.25rem',
          }}
        >
          {loading && <p style={{ fontSize: '0.95rem', opacity: 0.75 }}>Building full booklet preview for all series…</p>}
          {error && <p className="login-form__error">{error}</p>}

          {!loading && !error && !cover?.saved && (
            <div
              style={{
                background: '#fffbeb',
                border: '1px solid #fcd34d',
                color: '#92400e',
                padding: '0.6rem 0.9rem',
                borderRadius: 6,
                fontSize: '0.84rem',
                maxWidth: 720,
              }}
            >
              No cover page design is saved for this paper yet — showing content and rough-work pages only. Open{' '}
              <strong>Import IDML → Design Cover Pages</strong> to add front &amp; back covers.
            </div>
          )}

          {!loading && !error && hasFront && normalizedCover && (
            <div ref={frontRef} style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: '1.25rem' }}>
              {flowedFrontCovers.map((flowed, idx) => (
                <div key={`front-cov-${idx}`} style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 6 }}>
                  <span style={{ fontSize: '0.78rem', fontWeight: 700, opacity: 0.7 }}>
                    Page {idx + 1} — {flowed.item.label || `Front Cover ${idx + 1}`} (Series {activeSeries})
                  </span>
                  <div style={{ zoom: coverZoom, boxShadow: '0 10px 26px rgba(15,23,42,0.22)', background: '#fff' }}>
                    <CoverPageSheet
                      item={flowed.item}
                      bilingual={normalizedCover.bilingual}
                      series={activeSeries}
                      scale={flowed.scale}
                      badgeText={flowed.item.label || `Front ${idx + 1}`}
                    />
                  </div>
                </div>
              ))}
            </div>
          )}

          {!loading && !error && Array.from({ length: spareFront }, (_, idx) =>
            renderSpareSheet(
              flowedFrontCovers.length + idx + 1,
              hasFront ? 'Empty Page' : 'Front Rough Work',
              hasFront ? undefined : 'FOR ROUGH WORK ONLY',
            ),
          )}

          {!loading && !error && activePreviewData && (
            <div ref={contentRef} style={{ width: '100%', display: 'flex', flexDirection: 'column', alignItems: 'center' }}>
              <span style={{ fontSize: '0.78rem', fontWeight: 700, opacity: 0.7, marginBottom: 6 }}>
                Pages {frontTotal + 1}–{frontTotal + contentPages} — {activeEntry ? `${activeEntry.label} Content` : 'Master Content'}
              </span>
              <IdmlPreview data={activePreviewData} settings={previewSettings} zoom={zoom} showGuides={false} />
            </div>
          )}

          {!loading && !error && Array.from({ length: spareBack }, (_, idx) =>
            renderSpareSheet(
              frontTotal + contentPages + idx + 1,
              'Rough Work',
              'FOR ROUGH WORK ONLY',
            ),
          )}

          {!loading && !error && hasBack && normalizedCover && (
            <div ref={backRef} style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: '1.25rem' }}>
              {flowedBackCovers.map((flowed, idx) => (
                <div key={`back-cov-${idx}`} style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 6 }}>
                  <span style={{ fontSize: '0.78rem', fontWeight: 700, opacity: 0.7 }}>
                    Page {frontTotal + contentPages + spareBack + idx + 1} — {flowed.item.label || `Back Cover ${idx + 1}`} (Series {activeSeries})
                  </span>
                  <div style={{ zoom: coverZoom, boxShadow: '0 10px 26px rgba(15,23,42,0.22)', background: '#fff' }}>
                    <CoverPageSheet
                      item={flowed.item}
                      bilingual={normalizedCover.bilingual}
                      series={activeSeries}
                      scale={flowed.scale}
                      badgeText={flowed.item.label || `Back ${idx + 1}`}
                    />
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
