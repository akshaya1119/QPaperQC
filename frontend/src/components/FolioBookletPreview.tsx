import { useMemo, useRef } from 'react';
import type { BookletSeries, ManuscriptCoverResponse } from '../api/coverPages';
import type { IdmlFormatView, PreviewData, PreviewQuestion, PreviewRun } from '../api/idmlExport';
import type { JumblingCopy, JumblingResult } from '../api/jumbling';
import {
  adaptPageItemForSeries,
  ensureCoverPageArrays,
  layoutCoverPagesWithOverflow,
} from '../utils/coverPageLayout';
import {
  resolveBookletPageFolio,
  type BookletPageMeta,
  type FolioConfig,
  type FolioElementKey,
} from '../utils/folioConfig';
import CoverPageSheet from './CoverPageSheet';
import FolioFooterBand, { A4_MARGIN_LR, A4_PAGE_H, A4_PAGE_W } from './FolioFooterBand';
import IdmlPreview, { type PreviewSettings } from './IdmlPreview';

const IDML_PAGE_PX_WIDTH = A4_PAGE_W * (96 / 72); // ~793.7px
const COVER_SHEET_PX_WIDTH = 595;

export type BookletViewMode = 'all' | 'tabbed' | 'single';

interface FolioBookletPreviewProps {
  config: FolioConfig;
  activeSeries: BookletSeries;
  documentLabel?: string;
  /** True only when user explicitly chooses the built-in sample booklet. */
  isSampleDocument?: boolean;
  previewData: PreviewData | null;
  formatView: IdmlFormatView | null;
  cover: ManuscriptCoverResponse | null;
  jumbling: JumblingResult | null;
  loading?: boolean;
  loadNote?: string | null;
  viewMode: BookletViewMode;
  activePage: number; // 1-based physical page
  onSelectPage: (page: number) => void;
  onTotalPagesChange?: (total: number) => void;
  zoom: number;
  showGuides: boolean;
  selectedElement?: FolioElementKey | null;
  onSelectElement?: (key: FolioElementKey, pageType: 'odd' | 'even') => void;
}

function optionLetterToIndex(letter: string): number {
  const clean = letter.trim().toUpperCase();
  if (!clean) return -1;
  const code = clean.charCodeAt(0) - 65;
  return code >= 0 && code < 26 ? code : -1;
}

function reorderOptions(
  options: PreviewRun[][],
  mapping: { optionNumberInCopy: string; optionInMaster: string }[],
): PreviewRun[][] {
  if (!mapping || mapping.length === 0 || options.length === 0) return options;
  const sorted = [...mapping].sort(
    (a, b) => optionLetterToIndex(a.optionNumberInCopy) - optionLetterToIndex(b.optionNumberInCopy),
  );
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
    const hit =
      qByNum.get(entry.originalQuestionNumber) ??
      qByNum.get(entry.originalQuestionNumber.replace(/^0+(?=\d)/, ''));
    if (!hit) continue;
    const orig = hit.q;
    const i = hit.idx;
    questions.push({
      ...orig,
      questionNumber: entry.newQuestionNumber,
      english: { ...orig.english, options: reorderOptions(orig.english.options, entry.options) },
      other: orig.other
        ? { ...orig.other, options: reorderOptions(orig.other.options, entry.options) }
        : null,
    });
    heights.push(master.heights[i] ?? 80);
    appliedAfterOptions.push(master.appliedAfterOptions?.[i] ?? null);
    appliedAfterQuestion.push(master.appliedAfterQuestion?.[i] ?? null);
    appliedBetweenOptions.push(master.appliedBetweenOptions?.[i] ?? null);
    countByPage.set(entry.pageNumberInCopy, (countByPage.get(entry.pageNumberInCopy) ?? 0) + 1);
  }

  const orderedPages = [...countByPage.entries()].sort((a, b) => a[0] - b[0]).map(([, c]) => c);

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

function findCopyForSeries(jumbling: JumblingResult | null, series: BookletSeries): JumblingCopy | null {
  if (!jumbling?.copies?.length) return null;
  // Match by setLabel first (e.g. "A", "Set B"), fallback to A=0, B=1, C=2, D=3 index
  const byLabel = jumbling.copies.find((_, idx) => {
    const lbl = (jumbling.setLabels?.[idx] ?? '').trim().toUpperCase();
    return lbl === series || lbl.endsWith(series);
  });
  if (byLabel) return byLabel;
  const idx = ['A', 'B', 'C', 'D'].indexOf(series);
  if (idx >= 0 && idx < jumbling.copies.length) return jumbling.copies[idx];
  return null;
}

const SAMPLE_QS = [
  {
    num: 1,
    stem: 'The total radiant energy density u inside a blackbody cavity at absolute temperature T is proportional to:',
    opts: ['T⁴', 'T³', 'T²', 'T'],
  },
  {
    num: 2,
    stem: 'Which of the following conservation laws holds strictly in a system with zero external torque?',
    opts: ['Linear momentum', 'Angular momentum', 'Kinetic energy', 'Mechanical power'],
  },
  {
    num: 3,
    stem: 'A monochromatic beam passes from air into glass of refractive index 1.5. Which quantity remains unchanged?',
    opts: ['Velocity', 'Wavelength', 'Frequency', 'Amplitude'],
  },
  {
    num: 4,
    stem: 'In a balanced Wheatstone bridge circuit, the galvanometer reads zero deflection when:',
    opts: ['R₁/R₂ = R₃/R₄', 'R₁/R₂ = R₄/R₃', 'R₁R₂ = R₃R₄', 'R₁ + R₂ = R₃ + R₄'],
  },
];

export default function FolioBookletPreview({
  config,
  activeSeries,
  documentLabel,
  isSampleDocument = false,
  previewData,
  formatView,
  cover,
  jumbling,
  loading = false,
  loadNote = null,
  viewMode,
  activePage,
  onSelectPage,
  zoom,
  showGuides,
  selectedElement = null,
  onSelectElement,
}: FolioBookletPreviewProps) {
  const stageRef = useRef<HTMLDivElement | null>(null);
  const frontRef = useRef<HTMLDivElement | null>(null);
  const contentRef = useRef<HTMLDivElement | null>(null);
  const backRef = useRef<HTMLDivElement | null>(null);

  // Pick jumbled content for active series if available (just like Full Booklet Preview)
  const activeCopy = useMemo(() => findCopyForSeries(jumbling, activeSeries), [jumbling, activeSeries]);
  const activePreviewData = useMemo(() => {
    if (!previewData) return null;
    if (!activeCopy) return previewData;
    return buildCopyPreviewData(previewData, activeCopy);
  }, [previewData, activeCopy]);

  // Exact same PreviewSettings resolution as JumbledBookletPreviewModal (ensures 99%+ balanced fill)
  const previewSettings = useMemo<PreviewSettings>(() => {
    const own: PreviewSettings['own'] = {};
    if (formatView?.questions) {
      for (const q of formatView.questions) {
        if (
          q.fontSize != null ||
          q.otherFontSize != null ||
          q.spaceAfterQuestion != null ||
          q.spaceAfterOptions != null
        ) {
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
      fontSize: formatView?.fontSize ?? previewData?.check.fontSize ?? 12,
      otherFontSize: formatView?.otherFontSize ?? null,
      afterQuestion: formatView?.spaceAfterQuestion ?? null,
      afterOptions: formatView?.spaceAfterOptions ?? null,
      between: formatView?.spaceBetweenOptions ?? null,
      own,
    };
  }, [formatView, previewData]);

  // Real Cover pages (adapted for active series A/B/C/D)
  const normalizedCover = useMemo(() => {
    if (!cover?.saved) return null;
    const fCount =
      cover.design.frontCoverPageCount != null
        ? Math.max(0, cover.design.frontCoverPageCount)
        : cover.includeFrontCover
          ? 1
          : 0;
    const bCount =
      cover.design.backCoverPageCount != null
        ? Math.max(0, cover.design.backCoverPageCount)
        : cover.includeBackCover
          ? 1
          : 0;
    return ensureCoverPageArrays(cover.design, fCount, bCount);
  }, [cover]);

  const flowedFrontCovers = useMemo(() => {
    if (!normalizedCover) return [];
    const adapted = (normalizedCover.frontPages ?? []).map((p, idx) =>
      adaptPageItemForSeries(p, normalizedCover, activeSeries, idx, true, '', ''),
    );
    return layoutCoverPagesWithOverflow(adapted, normalizedCover.bilingual);
  }, [normalizedCover, activeSeries]);

  const flowedBackCovers = useMemo(() => {
    if (!normalizedCover) return [];
    const adapted = (normalizedCover.backPages ?? []).map((p, idx) =>
      adaptPageItemForSeries(p, normalizedCover, activeSeries, idx, false, '', ''),
    );
    return layoutCoverPagesWithOverflow(adapted, normalizedCover.bilingual);
  }, [normalizedCover, activeSeries]);

  const hasFront = flowedFrontCovers.length > 0;
  const hasBack = flowedBackCovers.length > 0;
  const contentPages = activePreviewData?.check.contentPages ?? 0;
  const roughPages = activePreviewData?.check.roughWorkPages ?? 0;

  // Same target-page math as JumbledBookletPreviewModal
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
  const frontTotal = activePreviewData ? flowedFrontCovers.length + spareFront : (hasFront ? flowedFrontCovers.length : 1);
  const realTotalPages = activePreviewData
    ? Math.max(frontTotal + contentPages + spareBack + flowedBackCovers.length, activePreviewData.check.expectedPages || 0)
    : Math.max(2, config.previewTotalPages || 32);

  const coverZoom = zoom * (IDML_PAGE_PX_WIDTH / COVER_SHEET_PX_WIDTH);

  // Build strip entries (FC1, FC2, P1..P28, BC1, BC2...)
  const stripEntries = useMemo<{ meta: BookletPageMeta; shortTag: string; label: string }[]>(() => {
    const out: { meta: BookletPageMeta; shortTag: string; label: string }[] = [];
    let p = 1;
    if (activePreviewData) {
      for (let i = 0; i < flowedFrontCovers.length; i++) {
        out.push({
          shortTag: `FC${i + 1}`,
          label: flowedFrontCovers[i].item.label || `Front Cover ${i + 1}`,
          meta: { physicalPage: p++, totalPhysicalPages: realTotalPages, role: 'front-cover', frontCoverCount: flowedFrontCovers.length },
        });
      }
      for (let i = 0; i < spareFront; i++) {
        out.push({
          shortTag: `F${i + 1}`,
          label: hasFront ? 'Empty Front Sheet' : 'Front Rough Work',
          meta: { physicalPage: p++, totalPhysicalPages: realTotalPages, role: 'front-blank', frontCoverCount: flowedFrontCovers.length },
        });
      }
      for (let i = 0; i < contentPages; i++) {
        out.push({
          shortTag: `P${i + 1}`,
          label: `Content ${i + 1}`,
          meta: { physicalPage: p++, totalPhysicalPages: realTotalPages, role: 'content', frontCoverCount: frontTotal },
        });
      }
      const backCoverCount = flowedBackCovers.length;
      while (p <= realTotalPages - backCoverCount) {
        out.push({
          shortTag: 'RW',
          label: 'Rough Work',
          meta: { physicalPage: p++, totalPhysicalPages: realTotalPages, role: 'rough-work', frontCoverCount: frontTotal },
        });
      }
      for (let i = 0; i < flowedBackCovers.length; i++) {
        out.push({
          shortTag: `BC${i + 1}`,
          label: flowedBackCovers[i].item.label || `Back Cover ${i + 1}`,
          meta: { physicalPage: p++, totalPhysicalPages: realTotalPages, role: 'back-cover', frontCoverCount: frontTotal },
        });
      }
    } else {
      const fCount = hasFront ? flowedFrontCovers.length : 1;
      const bCount = hasBack ? flowedBackCovers.length : 1;
      for (let i = 0; i < fCount; i++) {
        out.push({
          shortTag: `FC${i + 1}`,
          label: `Front Cover ${i + 1}`,
          meta: { physicalPage: p++, totalPhysicalPages: realTotalPages, role: 'front-cover', frontCoverCount: fCount },
        });
      }
      while (p <= realTotalPages - bCount) {
        const isLast = p === realTotalPages - bCount && realTotalPages >= 6;
        out.push({
          shortTag: isLast ? 'RW' : `P${p - fCount}`,
          label: isLast ? 'Rough Work' : `Content ${p - fCount}`,
          meta: { physicalPage: p++, totalPhysicalPages: realTotalPages, role: isLast ? 'rough-work' : 'content', frontCoverCount: fCount },
        });
      }
      for (let i = 0; i < bCount; i++) {
        out.push({
          shortTag: `BC${i + 1}`,
          label: `Back Cover ${i + 1}`,
          meta: { physicalPage: p++, totalPhysicalPages: realTotalPages, role: 'back-cover', frontCoverCount: fCount },
        });
      }
    }
    return out;
  }, [activePreviewData, flowedFrontCovers, flowedBackCovers, spareFront, contentPages, hasFront, hasBack, frontTotal, realTotalPages]);

  const scrollToBookletPage = (physicalPage: number) => {
    onSelectPage(physicalPage);
    if (viewMode !== 'all') return;
    const container = stageRef.current;
    if (!container) return;
    const target = container.querySelector(`[data-booklet-page="${physicalPage}"]`) as HTMLElement | null;
    if (target) target.scrollIntoView({ behavior: 'smooth', block: 'start' });
  };

  const renderSpareSheet = (physicalPage: number, label: string, roughText?: string) => {
    const isRough = Boolean(roughText);
    const meta: BookletPageMeta = {
      physicalPage,
      totalPhysicalPages: realTotalPages,
      role: isRough ? 'rough-work' : 'front-blank',
      frontCoverCount: frontTotal,
    };
    return (
      <div
        key={`spare-${physicalPage}`}
        data-booklet-page={physicalPage}
        className="fb-real-page"
        onClick={() => onSelectPage(physicalPage)}
      >
        <div className="idml-preview__label">
          Page {physicalPage} — {label}
        </div>
        <div
          className="fb-a4-sheet"
          style={{
            width: `${A4_PAGE_W}pt`,
            height: `${A4_PAGE_H}pt`,
            zoom,
            position: 'relative',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            color: '#334155',
            fontFamily: "'Times New Roman', Georgia, serif",
          }}
        >
          {roughText ? (
            <strong style={{ fontSize: '18pt', letterSpacing: '0.04em' }}>{roughText}</strong>
          ) : (
            <span style={{ fontSize: '11pt', opacity: 0.35, fontFamily: 'system-ui, sans-serif' }}>
              (Intentionally blank)
            </span>
          )}
          <FolioFooterBand
            config={config}
            pageMeta={meta}
            series={activeSeries}
            marginXPt={A4_MARGIN_LR}
            showGuides={showGuides}
            selectedElement={selectedElement}
            onSelectElement={onSelectElement}
            interactive
          />
        </div>
      </div>
    );
  };

  const renderRealCover = (
    flowed: { item: Parameters<typeof CoverPageSheet>[0]['item']; scale: number },
    idx: number,
    isFront: boolean,
    physicalPage: number,
  ) => {
    const meta: BookletPageMeta = {
      physicalPage,
      totalPhysicalPages: realTotalPages,
      role: isFront ? 'front-cover' : 'back-cover',
      frontCoverCount: flowedFrontCovers.length,
    };
    return (
      <div
        key={`${isFront ? 'fc' : 'bc'}-${idx}`}
        data-booklet-page={physicalPage}
        className="fb-real-page"
        onClick={() => onSelectPage(physicalPage)}
      >
        <div className="fb-real-cover-label">
          Page {physicalPage} — {flowed.item.label || `${isFront ? 'Front Cover' : 'Back Cover'} ${idx + 1}`} (Series {activeSeries})
        </div>
        <div
          style={{
            position: 'relative',
            zoom: coverZoom,
            boxShadow: '0 10px 26px rgba(15,23,42,0.22)',
            background: '#fff',
          }}
        >
          <CoverPageSheet
            item={flowed.item}
            bilingual={Boolean(normalizedCover?.bilingual)}
            series={activeSeries}
            scale={flowed.scale}
            badgeText={flowed.item.label || `${isFront ? 'Front' : 'Back'} ${idx + 1}`}
          />
          {/* Overlay folio only in cover scale equivalent so pt offset matches A4 exactly */}
          <div
            style={{
              position: 'absolute',
              inset: 0,
              pointerEvents: 'none',
              transform: `scale(${COVER_SHEET_PX_WIDTH / IDML_PAGE_PX_WIDTH})`,
              transformOrigin: 'top left',
              width: `${A4_PAGE_W}pt`,
              height: `${A4_PAGE_H}pt`,
            }}
          >
            <FolioFooterBand
              config={config}
              pageMeta={meta}
              series={activeSeries}
              marginXPt={A4_MARGIN_LR}
              showGuides={showGuides}
              selectedElement={selectedElement}
              onSelectElement={onSelectElement}
              interactive
            />
          </div>
        </div>
      </div>
    );
  };

  const renderSamplePage = (entry: { meta: BookletPageMeta; shortTag: string; label: string }) => {
    const isCover = entry.meta.role === 'front-cover' || entry.meta.role === 'back-cover';
    const isRough = entry.meta.role === 'rough-work';
    return (
      <div
        key={`sample-${entry.meta.physicalPage}`}
        data-booklet-page={entry.meta.physicalPage}
        className="fb-real-page"
        onClick={() => onSelectPage(entry.meta.physicalPage)}
      >
        <div className="idml-preview__label">
          Page {entry.meta.physicalPage} — {entry.label}
        </div>
        <div
          className="fb-a4-sheet"
          style={{
            width: `${A4_PAGE_W}pt`,
            height: `${A4_PAGE_H}pt`,
            zoom,
            position: 'relative',
          }}
        >
          {isCover ? (
            <div
              style={{
                position: 'absolute',
                inset: '70pt 56pt',
                border: '1.5pt solid #1f2937',
                padding: '28pt',
                display: 'flex',
                flexDirection: 'column',
                justifyContent: 'space-between',
                textAlign: 'center',
                fontFamily: "'Times New Roman', serif",
                color: '#111827',
              }}
            >
              {entry.meta.role === 'front-cover' ? (
                <>
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start' }}>
                    <div style={{ border: '1.5pt solid #111', padding: '6pt 14pt' }}>
                      <div style={{ fontSize: '7.5pt' }}>SERIES</div>
                      <div style={{ fontSize: '26pt', fontWeight: 700, lineHeight: 1 }}>{activeSeries}</div>
                    </div>
                    <div style={{ textAlign: 'right', fontSize: '9pt' }}>
                      <div><strong>Code:</strong> {config.variables.subjectCode || '—'}</div>
                      <div><strong>Year:</strong> {config.variables.year || '—'}</div>
                    </div>
                  </div>
                  <div>
                    <div style={{ fontSize: '12pt', letterSpacing: '0.06em', color: '#475569' }}>QUESTION BOOKLET</div>
                    <div style={{ fontSize: '22pt', fontWeight: 700, marginTop: '8pt' }}>
                      {documentLabel || config.variables.subject || 'Examination Paper'}
                    </div>
                    <div style={{ fontSize: '11.5pt', marginTop: '6pt', color: '#475569' }}>
                      Semester {config.variables.semester || '—'} · {realTotalPages} Pages
                    </div>
                  </div>
                  <div style={{ fontSize: '8.5pt', color: '#64748b' }}>
                    Select a manuscript above to preview its real designed covers and questions
                  </div>
                </>
              ) : (
                <div style={{ margin: 'auto' }}>
                  <div style={{ fontSize: '16pt', fontWeight: 700 }}>BACK COVER</div>
                  <div style={{ fontSize: '10pt', color: '#64748b', marginTop: '6pt' }}>Series {activeSeries}</div>
                </div>
              )}
            </div>
          ) : isRough ? (
            <div style={{ position: 'absolute', inset: 0, display: 'flex', alignItems: 'center', justifyContent: 'center', fontFamily: "'Times New Roman', serif", fontSize: '16pt', color: '#475569' }}>
              FOR ROUGH WORK ONLY
            </div>
          ) : (
            <div style={{ position: 'absolute', left: `${A4_MARGIN_LR}pt`, right: `${A4_MARGIN_LR}pt`, top: '85pt', bottom: '85pt', display: 'flex', flexDirection: 'column', justifyContent: 'space-between', fontFamily: "'Minion Pro', 'Crimson Pro', 'Times New Roman', serif", fontSize: '11pt', color: '#334155' }}>
              {SAMPLE_QS.map((q, i) => (
                <div key={i}>
                  <div style={{ marginBottom: '4pt' }}>
                    <strong>{(entry.meta.physicalPage - 1) * 4 + i + 1}. </strong>
                    {q.stem}
                  </div>
                  <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '3pt 16pt', paddingLeft: '16pt', fontSize: '10pt' }}>
                    {q.opts.map((opt, oi) => (
                      <div key={oi}>({String.fromCharCode(65 + oi)}) {opt}</div>
                    ))}
                  </div>
                </div>
              ))}
            </div>
          )}

          <FolioFooterBand
            config={config}
            pageMeta={entry.meta}
            series={activeSeries}
            marginXPt={A4_MARGIN_LR}
            showGuides={showGuides}
            selectedElement={selectedElement}
            onSelectElement={onSelectElement}
            interactive
          />
        </div>
      </div>
    );
  };

  // In single-page or tabbed mode, show only the selected page cleanly
  const singleEntry = stripEntries.find((e) => e.meta.physicalPage === activePage) ?? stripEntries[0];
  const singleContentIndex =
    singleEntry && singleEntry.meta.role === 'content'
      ? singleEntry.meta.physicalPage - frontTotal - 1
      : null;

  return (
    <div className="fb-root">
      {/* Section quick-jump bar (All Pages) matching Full Booklet Preview */}
      {viewMode === 'all' && !loading && (
        <div className="fb-jumpbar">
          <span className="fb-jumpbar__meta">
            <strong>{realTotalPages} target pages</strong>
            {activePreviewData && (
              <>
                {' '}({hasFront ? `${flowedFrontCovers.length} Front` : ''}
                {spareFront > 0 ? `${hasFront ? ' + ' : ''}${spareFront} Spare` : ''}
                {(hasFront || spareFront > 0) ? ' + ' : ''}
                {contentPages} Content
                {Math.max(0, realTotalPages - frontTotal - contentPages - flowedBackCovers.length) > 0
                  ? ` + ${Math.max(0, realTotalPages - frontTotal - contentPages - flowedBackCovers.length)} Rough Work`
                  : ''}
                {hasBack ? ` + ${flowedBackCovers.length} Back` : ''})
              </>
            )}
          </span>
          <div className="fb-jumpbar__btns">
            {hasFront && (
              <button
                type="button"
                className="fs-btn fs-btn--xs"
                onClick={() => frontRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })}
              >
                Front Cover
              </button>
            )}
            <button
              type="button"
              className="fs-btn fs-btn--xs"
              onClick={() => contentRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })}
            >
              Content Pages
            </button>
            {hasBack && (
              <button
                type="button"
                className="fs-btn fs-btn--xs"
                onClick={() => backRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' })}
              >
                Back Cover
              </button>
            )}
          </div>
        </div>
      )}

      {/* Tabbed Page Selector Bar (shows every page as a clean clickable tab!) */}
      {viewMode === 'tabbed' && !loading && (
        <div className="fb-page-tabs" role="tablist" aria-label="Booklet page tabs">
          {stripEntries.map((entry) => {
            const r = resolveBookletPageFolio(config, entry.meta, activeSeries);
            const active = entry.meta.physicalPage === activePage;
            return (
              <button
                key={entry.meta.physicalPage}
                type="button"
                role="tab"
                aria-selected={active}
                className={`fb-page-tab${active ? ' fb-page-tab--active' : ''}`}
                onClick={() => onSelectPage(entry.meta.physicalPage)}
              >
                <span>{entry.shortTag}</span>
                {r.showPto && <span className="fb-page-tab__dot" title={r.ptoText} />}
              </button>
            );
          })}
        </div>
      )}

      {loadNote && <div className="fb-note">{loadNote}</div>}

      <div ref={stageRef} className="fb-stage fb-stage--booklet">
        {loading ? (
          <div className="fb-loading">Loading complete designed booklet (front cover, content pages, back cover)…</div>
        ) : activePreviewData ? (
          viewMode === 'all' ? (
            <>
              {/* Real Front Covers */}
              {hasFront && normalizedCover && (
                <div ref={frontRef} className="fb-section-stack">
                  {flowedFrontCovers.map((flowed, idx) => renderRealCover(flowed, idx, true, idx + 1))}
                </div>
              )}

              {/* Spare Front Sheets */}
              {Array.from({ length: spareFront }, (_, idx) =>
                renderSpareSheet(
                  flowedFrontCovers.length + idx + 1,
                  hasFront ? 'Empty Page' : 'Front Rough Work',
                  hasFront ? undefined : 'FOR ROUGH WORK ONLY',
                ),
              )}

              {/* REAL Full-Height Content Pages (identical to Image 3!) */}
              <div ref={contentRef} className="fb-section-stack" style={{ width: '100%' }}>
                <span className="fb-real-cover-label">
                  Pages {frontTotal + 1}–{frontTotal + contentPages} — {activeCopy ? `Series ${activeSeries} Content` : 'Master Content'}
                </span>
                <IdmlPreview
                  data={activePreviewData}
                  settings={previewSettings}
                  zoom={zoom}
                  showGuides={showGuides}
                  hideSummary
                  folioConfig={config}
                  folioSeries={activeSeries}
                  folioFrontCount={frontTotal}
                  folioTotalPages={realTotalPages}
                  folioSelectedElement={selectedElement}
                  onSelectFolioElement={onSelectElement}
                  folioInteractive
                />
              </div>

              {/* Back Rough Work Pages */}
              {Array.from(
                { length: Math.max(0, realTotalPages - frontTotal - contentPages - flowedBackCovers.length) },
                (_, idx) => renderSpareSheet(frontTotal + contentPages + idx + 1, 'Rough Work', 'FOR ROUGH WORK ONLY'),
              )}

              {/* Real Back Covers */}
              {hasBack && normalizedCover && (
                <div ref={backRef} className="fb-section-stack">
                  {flowedBackCovers.map((flowed, idx) =>
                    renderRealCover(
                      flowed,
                      idx,
                      false,
                      realTotalPages - flowedBackCovers.length + idx + 1,
                    ),
                  )}
                </div>
              )}
            </>
          ) : singleEntry?.meta.role === 'front-cover' && flowedFrontCovers[singleEntry.meta.physicalPage - 1] ? (
            renderRealCover(
              flowedFrontCovers[singleEntry.meta.physicalPage - 1],
              singleEntry.meta.physicalPage - 1,
              true,
              singleEntry.meta.physicalPage,
            )
          ) : singleEntry?.meta.role === 'back-cover' &&
            flowedBackCovers[singleEntry.meta.physicalPage - (realTotalPages - flowedBackCovers.length) - 1] ? (
            renderRealCover(
              flowedBackCovers[singleEntry.meta.physicalPage - (realTotalPages - flowedBackCovers.length) - 1],
              singleEntry.meta.physicalPage - (realTotalPages - flowedBackCovers.length) - 1,
              false,
              singleEntry.meta.physicalPage,
            )
          ) : singleEntry?.meta.role === 'rough-work' || singleEntry?.meta.role === 'front-blank' ? (
            renderSpareSheet(
              singleEntry.meta.physicalPage,
              singleEntry.label,
              singleEntry.meta.role === 'rough-work' ? 'FOR ROUGH WORK ONLY' : undefined,
            )
          ) : (
            <div className="fb-section-stack" style={{ width: '100%' }}>
              <IdmlPreview
                data={activePreviewData}
                settings={previewSettings}
                zoom={zoom}
                showGuides={showGuides}
                hideSummary
                onlyPageIndex={singleContentIndex}
                folioConfig={config}
                folioSeries={activeSeries}
                folioFrontCount={frontTotal}
                folioTotalPages={realTotalPages}
                folioSelectedElement={selectedElement}
                onSelectFolioElement={onSelectElement}
                folioInteractive
              />
            </div>
          )
        ) : !isSampleDocument ? (
          <div
            style={{
              margin: 'auto',
              maxWidth: '460px',
              padding: '22px 24px',
              borderRadius: '8px',
              background: '#ffffff',
              border: '1px solid #cbd5e1',
              boxShadow: '0 4px 16px rgba(15,23,42,0.08)',
              textAlign: 'center',
              color: '#334155',
              fontSize: '13px',
              lineHeight: 1.5,
            }}
          >
            <strong style={{ display: 'block', fontSize: '14.5px', color: '#0f172a', marginBottom: '6px' }}>
              No transferred booklet found for {documentLabel || 'this document'}
            </strong>
            <p style={{ margin: '0 0 8px' }}>
              Transfer this manuscript in <strong>Transfer to Master Content</strong> (and optionally add covers in{' '}
              <strong>Import IDML → Design Cover Pages</strong>) to preview its exact designed 32-page booklet here.
            </p>
            <p style={{ margin: 0, fontSize: '12px', color: '#64748b' }}>
              Or choose another transferred document from the dropdown above (e.g. a paper ready for IDML Export / Jumbling).
            </p>
          </div>
        ) : viewMode === 'all' ? (
          stripEntries.map((entry) => renderSamplePage(entry))
        ) : (
          singleEntry && renderSamplePage(singleEntry)
        )}
      </div>

      {/* Compact Page Navigator Strip */}
      <div className="fb-strip" aria-label="Booklet pages navigator">
        {stripEntries.map((entry) => {
          const r = resolveBookletPageFolio(config, entry.meta, activeSeries);
          const isCurrent = entry.meta.physicalPage === activePage;
          const isCover = entry.meta.role === 'front-cover' || entry.meta.role === 'back-cover';
          return (
            <button
              key={entry.meta.physicalPage}
              type="button"
              className={`fb-strip__btn${isCurrent ? ' fb-strip__btn--active' : ''}${isCover ? ' fb-strip__btn--cover' : ''}${r.showFolio || r.showPageNumber ? ' fb-strip__btn--has-folio' : ''}`}
              title={`${entry.label} — ${r.showFolio ? r.folioText : 'Folio off'}${r.showPageNumber ? ` · ${r.pageNumberText}` : ''}`}
              onClick={() => scrollToBookletPage(entry.meta.physicalPage)}
            >
              <span className="fb-strip__top">{entry.shortTag}</span>
              <span className="fb-strip__sub">
                {r.displayPageNumber != null ? r.displayPageNumber : '—'}
                {r.showPto ? '*' : ''}
              </span>
            </button>
          );
        })}
      </div>
    </div>
  );
}
