import axios from 'axios';
import { useEffect, useMemo, useState } from 'react';
import { getEligibleManuscripts, type EligibleManuscript } from '../api/manuscriptQc';
import { getLatestMasterContentBatch, type MasterContentBatch } from '../api/masterContent';
import {
  checkIdmlLayout,
  exportIdml,
  getIdmlFormat,
  previewIdml,
  // rebalanceIdmlQuestions,
  type PreviewData,
  type ResolvedLayout,
  type Columns,
  type IdmlFormatSettings,
  type IdmlFormatView,
  type IdmlLayoutCheck,
  type RowFormat,
} from '../api/idmlExport';
import './MasterContentTransferPage.css';
import IdmlPreview, { type PreviewSettings } from '../components/IdmlPreview';
import FolioCustomizer from '../components/FolioCustomizer';
import { loadDocumentFolio, type AppliedDocumentFolio } from '../utils/folioConfig';
import Pager from '../components/Pager';
import { compactPagePattern, expandPagePattern } from '../api/pageCountMasters';

/**
 * Generates a real, populated IDML file from an already-transferred Master Content batch. A
 * manuscript must go through "Transfer to Master Content" first — this page only reads from that
 * batch, it never triggers a transfer itself.
 */
export default function ExportIdmlPage() {
  const [manuscripts, setManuscripts] = useState<EligibleManuscript[] | null>(null);
  const [listError, setListError] = useState<string | null>(null);
  const [listLoading, setListLoading] = useState(false);
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0); // 0-based
  const [pageSize, setPageSize] = useState(25);

  const [active, setActive] = useState<EligibleManuscript | null>(null);
  const [latestBatch, setLatestBatch] = useState<MasterContentBatch | null>(null);
  const [statusLoading, setStatusLoading] = useState(false);

  const [rowFormat, setRowFormat] = useState<RowFormat>('ONE_ROW');
  const [exporting, setExporting] = useState(false);
  const [exportError, setExportError] = useState<string | null>(null);
  const [fontSize, setFontSize] = useState<number | null>(null);
  /** Single-language papers only; null until known (the server remembers the last export's choice). */
  const [columns, setColumns] = useState<Columns | null>(null);
  const [layout, setLayout] = useState<IdmlLayoutCheck | null>(null);
  // Formatting: spacing for the whole paper (text boxes: '' = standard) and each question's own settings.
  const [formatView, setFormatView] = useState<IdmlFormatView | null>(null);
  const [paperSpacing, setPaperSpacing] = useState<SpacingInputs>({ afterQuestion: '', afterOptions: '', between: '' });
  const [ownFormats, setOwnFormats] = useState<Record<string, OwnFormatInputs>>({});
  // const [showQuestionWise, setShowQuestionWise] = useState(false);
  // Bilingual papers: the Hindi column's size for the whole paper ('' = same as English).
  const [otherFontSize, setOtherFontSize] = useState('');
  // "Questions on each page" for this manuscript; patternChanged = differs from Page Count Master's.
  const [pagePatternText, setPagePatternText] = useState('');
  const [patternChanged, setPatternChanged] = useState(false);
  // Optional user target content pages; when set, backend fits layout into this page budget.
  const [targetPagesText, setTargetPagesText] = useState('');
  // Live preview: re-planned by the server shortly after a setting changes; text and spacing redrawn at once.
  const [previewData, setPreviewData] = useState<PreviewData | null>(null);
  const [resolvedLayout, setResolvedLayout] = useState<ResolvedLayout | null>(null);
  const [previewLoading, setPreviewLoading] = useState(false);
  const [previewError, setPreviewError] = useState<string | null>(null);
  const [zoom, setZoom] = useState(0.75);
  const [showGuides, setShowGuides] = useState(false);
  // const [onlyOwn, setOnlyOwn] = useState(false);
  const [checking, setChecking] = useState(false);
  // const [rebalancing, setRebalancing] = useState(false);
  // const [rebalanceMessage, setRebalanceMessage] = useState<string | null>(null);
  const [showValidationChecks, setShowValidationChecks] = useState(false);
  // Optional Folio & Footer configuration applied to the active manuscript.
  const [appliedFolio, setAppliedFolio] = useState<AppliedDocumentFolio | null>(null);
  const [folioModalOpen, setFolioModalOpen] = useState(false);

  const loadManuscripts = async () => {
    setListError(null);
    setListLoading(true);
    try {
      setManuscripts(await getEligibleManuscripts());
      setPage(0);
    } catch {
      setListError('Could not load manuscripts');
    } finally {
      setListLoading(false);
    }
  };

  useEffect(() => {
    loadManuscripts();
  }, []);

  const filteredManuscripts = (manuscripts ?? []).filter((m) => {
    const query = search.trim().toLowerCase();
    if (!query) return true;
    return (
      (m.groupName ?? '').toLowerCase().includes(query) ||
      m.code.toLowerCase().includes(query) ||
      m.manuscriptName.toLowerCase().includes(query)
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

  const openManuscript = async (manuscript: EligibleManuscript) => {
    setActive(manuscript);
    setExportError(null);
    // setRebalanceMessage(null);
    setShowValidationChecks(false);
    setLatestBatch(null);
    setStatusLoading(true);
    setFormatView(null);
    setOwnFormats({});
    setPreviewData(null);
    setResolvedLayout(null);
    setPreviewError(null);
    setPaperSpacing({ afterQuestion: '', afterOptions: '', between: '' });
    setOtherFontSize('');
    setTargetPagesText('');
    setAppliedFolio(loadDocumentFolio(manuscript.transactionId));
    try {
      setLatestBatch(await getLatestMasterContentBatch(manuscript.transactionId));
      try {
        const view = await getIdmlFormat(manuscript.transactionId);
        setFormatView(view);
        setPaperSpacing({
          afterQuestion: pointsText(view.spaceAfterQuestion),
          afterOptions: pointsText(view.spaceAfterOptions),
          between: pointsText(view.spaceBetweenOptions),
        });
        const own: Record<string, OwnFormatInputs> = {};
        for (const q of view.questions) {
          if (q.fontSize != null || q.otherFontSize != null || q.spaceAfterQuestion != null || q.spaceAfterOptions != null) {
            own[q.questionNumber] = {
              fontSize: pointsText(q.fontSize),
              otherFontSize: pointsText(q.otherFontSize),
              afterQuestion: pointsText(q.spaceAfterQuestion),
              afterOptions: pointsText(q.spaceAfterOptions),
            };
          }
        }
        setOwnFormats(own);
        setOtherFontSize(pointsText(view.otherFontSize));
        setPatternChanged(view.pagePattern != null);
        setPagePatternText(view.pagePattern != null ? compactPagePattern(view.pagePattern) : compactPagePattern(view.masterPagePattern));
      } catch {
        // not transferred yet, or no formatting saved — the screen shows standard settings
      }
    } finally {
      setStatusLoading(false);
    }
  };

  /** The settings as typed, for Check layout and Export — undefined until loaded (the server then uses the saved ones). */
  const formatSettings = (): IdmlFormatSettings | undefined => {
    if (!formatView) return undefined;
    return {
      spaceAfterQuestion: pointsOrNull(paperSpacing.afterQuestion),
      spaceAfterOptions: pointsOrNull(paperSpacing.afterOptions),
      spaceBetweenOptions: pointsOrNull(paperSpacing.between),
      questions: Object.entries(ownFormats)
        .map(([questionNumber, f]) => ({
          questionNumber,
          fontSize: pointsOrNull(f.fontSize),
          otherFontSize: isBilingual ? pointsOrNull(f.otherFontSize) : null,
          spaceAfterQuestion: pointsOrNull(f.afterQuestion),
          spaceAfterOptions: pointsOrNull(f.afterOptions),
        }))
        .filter((f) => f.fontSize != null || f.otherFontSize != null || f.spaceAfterQuestion != null || f.spaceAfterOptions != null),
      pagePattern: patternChanged ? pagePatternText : null,
      otherFontSize: isBilingual ? pointsOrNull(otherFontSize) : null,
    };
  };

  const parsedTargetPages = (() => {
    const trimmed = targetPagesText.trim();
    if (!trimmed) return null;
    const n = Number(trimmed);
    return Number.isInteger(n) && n >= 1 ? n : NaN;
  })();

  /** What is wrong with the typed "questions on each page" ('' when it is fine or empty). */
  const patternProblem = (() => {
    if (!formatView || !pagePatternText.trim()) return '';
    const pages = expandPagePattern(pagePatternText);
    if (!pages) return 'Use numbers separated by commas, e.g. 4,4,4,3 — or 15x4 for fifteen pages of 4.';
    if (pages.some((x) => x < 1)) return 'Every page needs at least 1 question.';
    const total = pages.reduce((a, b) => a + b, 0);
    if (total !== formatView.questionCount) return `Adds up to ${total} questions; the paper has ${formatView.questionCount}.`;
    const budget = parsedTargetPages != null && !Number.isNaN(parsedTargetPages) ? parsedTargetPages : formatView.expectedPages;
    if (budget > 0 && pages.length > budget) {
      return `${pages.length} pages — more than Target/Expected Pages (${budget}).`;
    }
    return '';
  })();

  const targetPagesInvalid = Number.isNaN(parsedTargetPages);
  const formatInvalid = [paperSpacing.afterQuestion, paperSpacing.afterOptions, paperSpacing.between,
    ...Object.values(ownFormats).flatMap((f) => [f.afterQuestion, f.afterOptions])].some((v) => !spacingValid(v))
    || patternProblem !== ''
    || targetPagesInvalid;

  // const setOwn = (questionNumber: string, field: keyof OwnFormatInputs, value: string) => {
  //   setOwnFormats((prev) => {
  //     const next = { ...prev, [questionNumber]: { ...(prev[questionNumber] ?? NO_OWN_FORMAT), [field]: value } };
  //     const f = next[questionNumber];
  //     if (!f.fontSize && !f.otherFontSize && !f.afterQuestion && !f.afterOptions) delete next[questionNumber];
  //     return next;
  //   });
  //   setLayout(null);
  // };

  const backToList = () => {
    setActive(null);
    setLayout(null);
    setFontSize(null);
    setColumns(null);
    setLatestBatch(null);
    setFormatView(null);
    setOwnFormats({});
    setPreviewData(null);
    setResolvedLayout(null);
    setPreviewError(null);
    setExportError(null);
    // setRebalanceMessage(null);
    setShowValidationChecks(false);
    setTargetPagesText('');
    setAppliedFolio(null);
    setFolioModalOpen(false);
    loadManuscripts();
  };

  const isBilingual = latestBatch?.paperType === 'BILINGUAL';

  const handleCheckLayout = async (size: number | null = fontSize, cols: Columns | null = columns) => {
    if (!active) return;
    setExportError(null);
    // setRebalanceMessage(null);
    setChecking(true);
    try {
      const target = targetPagesInvalid ? null : parsedTargetPages;
      const result = await checkIdmlLayout(active.transactionId, isBilingual ? rowFormat : undefined, size ?? undefined,
        isBilingual ? undefined : cols ?? undefined, formatSettings(), target);
      setLayout(result);
      setFontSize(result.fontSize);
      if (result.columns) setColumns(result.columns);
    } catch (err) {
      setExportError(errorText(err, 'Could not check the layout'));
    } finally {
      setChecking(false);
    }
  };

  /*
  const handleRebalanceQuestions = async () => {
    if (!active) return;
    setExportError(null);
    setRebalanceMessage(null);
    setRebalancing(true);
    try {
      const target = targetPagesInvalid ? null : parsedTargetPages;
      const res = await rebalanceIdmlQuestions(
        active.transactionId,
        isBilingual ? rowFormat : undefined,
        fontSize ?? undefined,
        isBilingual ? undefined : columns ?? undefined,
        formatSettings(),
        target,
      );
      if (res.swaps.length > 0) {
        setOwnFormats((prev) => {
          const next = { ...prev };
          for (const s of res.swaps) {
            const a = next[s.fromQuestionNumber];
            const b = next[s.toQuestionNumber];
            if (b) next[s.fromQuestionNumber] = b;
            else delete next[s.fromQuestionNumber];
            if (a) next[s.toQuestionNumber] = a;
            else delete next[s.toQuestionNumber];
          }
          return next;
        });
      }
      setFormatView(await getIdmlFormat(active.transactionId));
      setLayout(res.check);
      const remaining = res.check.overfullPages ?? [];
      if (res.swapsApplied === 0) {
        setRebalanceMessage('No valid question swaps were found without overflowing another page.');
      } else if (remaining.length === 0) {
        setRebalanceMessage(`Swapped ${res.swapsApplied} question pair(s) with pages that had space — all pages now fit.`);
      } else {
        setRebalanceMessage(
          `Swapped ${res.swapsApplied} question pair(s); page(s) ${remaining.join(', ')} still exceed capacity.`,
        );
      }
    } catch (err) {
      setExportError(errorText(err, 'Could not rebalance overflowing pages'));
    } finally {
      setRebalancing(false);
    }
  };
  */

  // Check as soon as the manuscript (or its row format) is known — starting from the size it was last exported with.
  useEffect(() => {
    if (active && latestBatch) {
      handleCheckLayout(fontSize);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [active?.transactionId, latestBatch?.transferredAt, rowFormat]);

  useEffect(() => {
    if (!active || !latestBatch || formatInvalid) return;
    let cancelled = false;
    const timer = window.setTimeout(async () => {
      setPreviewLoading(true);
      try {
        const target = targetPagesInvalid ? null : parsedTargetPages;
        const data = await previewIdml(active.transactionId, isBilingual ? rowFormat : undefined, fontSize ?? undefined,
          isBilingual ? undefined : columns ?? undefined, formatSettings(), target);
        if (cancelled) return;
        setPreviewData(data);
        setPreviewError(null);
        setLayout(data.check);
        if (data.check.columns) setColumns(data.check.columns as Columns);
      } catch (err) {
        if (!cancelled) setPreviewError(errorText(err, 'Could not draw the preview'));
      } finally {
        if (!cancelled) setPreviewLoading(false);
      }
    }, 500);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [active?.transactionId, latestBatch?.transferredAt, formatView, rowFormat, fontSize, otherFontSize, columns, paperSpacing,
    ownFormats, pagePatternText, patternChanged, targetPagesText, formatInvalid]);

  const previewSettings = useMemo<PreviewSettings>(() => {
    const own: PreviewSettings['own'] = {};
    for (const [q, f] of Object.entries(ownFormats)) {
      own[q] = {
        fontSize: pointsOrNull(f.fontSize),
        otherFontSize: pointsOrNull(f.otherFontSize),
        afterQuestion: pointsOrNull(f.afterQuestion),
        afterOptions: pointsOrNull(f.afterOptions),
      };
    }
    return {
      fontSize: previewData?.check.fontSize ?? fontSize ?? 12,
      otherFontSize: isBilingual ? pointsOrNull(otherFontSize) : null,
      afterQuestion: pointsOrNull(paperSpacing.afterQuestion),
      afterOptions: pointsOrNull(paperSpacing.afterOptions),
      between: pointsOrNull(paperSpacing.between),
      own,
    };
  }, [fontSize, otherFontSize, isBilingual, paperSpacing, ownFormats, previewData]);

  const handleExport = async () => {
    if (!active) return;
    if (formatInvalid) {
      setExportError(targetPagesInvalid
        ? 'Target pages must be a whole number of at least 1 (or empty).'
        : patternProblem
          ? `Questions on each page: ${patternProblem}`
          : 'Spacing must be a number of points between 0 and 72 (or empty for standard).');
      return;
    }
    if (layout && layout.tooTallQuestions.length > 0) {
      setExportError(`${layout.tooTallQuestions.map((q) => `Q${q}`).join(', ')} would not fit on one page at ${layout.fontSize} pt — choose a smaller font size first.`);
      return;
    }
    if (layout?.overfullPages && layout.overfullPages.length > 0 && !window.confirm(
      `At ${layout.fontSize} pt the questions on page(s) ${layout.overfullPages.join(', ')} look too tall for the page, `
        + 'so text may run past the bottom. Export anyway? (Better: choose a smaller font size.)')) {
      return;
    }
    if (layout && layout.pagesOver > 0 && !window.confirm(
      `This paper needs ${layout.contentPages} content pages but the target is ${layout.expectedPages} `
        + `(${layout.pagesOver} over) at ${layout.fontSize} pt. Export anyway?`)) {
      return;
    }
    setExportError(null);
    setExporting(true);
    try {
      const target = targetPagesInvalid ? null : parsedTargetPages;
      await exportIdml(active.transactionId, isBilingual ? rowFormat : undefined, fontSize ?? undefined,
        isBilingual ? undefined : columns ?? undefined, formatSettings(), target, resolvedLayout);
    } catch (err) {
      setExportError(err instanceof Error ? err.message : 'Could not export IDML');
    } finally {
      setExporting(false);
    }
  };

  if (active) {
    return (
      <div className="master-content-transfer-page">
        <button type="button" className="login-form__toggle-password" onClick={backToList}>
          ← Back to list
        </button>

        <div className="master-content-transfer-page__header">
          <h2>{active.manuscriptName}</h2>
          <p className="master-content-transfer-page__meta">
            {active.groupName ?? '—'} · {active.code}
          </p>
        </div>

        <div className="export-idml-split">
        <div className="export-idml-split__settings">
        {statusLoading ? (
          <p className="group-search-results__empty">Checking transfer status…</p>
        ) : latestBatch ? (
          <div className="master-content-transfer-page__status master-content-transfer-page__status--done">
            <p>
              <strong>{latestBatch.questionCount}</strong> question(s) transferred on{' '}
              {new Date(latestBatch.transferredAt).toLocaleString()} by {latestBatch.transferredBy}
            </p>
            <p className="master-content-transfer-page__meta">
              Program: {latestBatch.programName ?? '—'} · Paper Config: {latestBatch.paperConfigCode ?? '—'} · Paper Type:{' '}
              {latestBatch.paperType ?? '—'}
            </p>
          </div>
        ) : (
          <p className="master-content-transfer-page__status">
            Not yet transferred — use "Transfer to Master Content" first.
          </p>
        )}

        {latestBatch && isBilingual && (
          <div className="master-content-transfer-page__status">
            <p>
              <strong>Row Format</strong>
            </p>
            <label style={{ marginRight: '1.5rem' }}>
              <input
                type="radio"
                name="rowFormat"
                checked={rowFormat === 'ONE_ROW'}
                onChange={() => setRowFormat('ONE_ROW')}
              />{' '}
              One Row (question &amp; options in one block)
            </label>
            <label>
              <input
                type="radio"
                name="rowFormat"
                checked={rowFormat === 'TWO_ROW'}
                onChange={() => setRowFormat('TWO_ROW')}
              />{' '}
              Two Row (separate question &amp; options)
            </label>
          </div>
        )}

        {latestBatch && !isBilingual && (
          <div className="master-content-transfer-page__status">
            <p>
              <strong>Columns</strong>
            </p>
            <label style={{ marginRight: '1.5rem' }}>
              <input
                type="radio"
                name="columns"
                checked={(columns ?? 'TWO_COLUMN') === 'TWO_COLUMN'}
                onChange={() => {
                  setColumns('TWO_COLUMN');
                  handleCheckLayout(fontSize, 'TWO_COLUMN');
                }}
              />{' '}
              Two columns (down left column, then right — e.g. 1–4 left, 5–8 right)
            </label>
            <label>
              <input
                type="radio"
                name="columns"
                checked={columns === 'ONE_COLUMN'}
                onChange={() => {
                  setColumns('ONE_COLUMN');
                  handleCheckLayout(fontSize, 'ONE_COLUMN');
                }}
              />{' '}
              One column
            </label>
          </div>
        )}

        {latestBatch && (
          <div className="master-content-transfer-page__status">
            <p>
              <strong>Page layout</strong>
            </p>
            <label style={{ marginRight: '1rem' }}>
              {isBilingual ? 'Font size (English)' : 'Font size'}{' '}
              <select
                value={fontSize ?? 12}
                onChange={(e) => {
                  setFontSize(Number(e.target.value));
                  setLayout(null);
                }}
              >
                {FONT_SIZES.map((size) => (
                  <option key={size} value={size}>
                    {size} pt{size === 12 ? ' (standard)' : ''}
                  </option>
                ))}
              </select>
            </label>
            {isBilingual && (
              <label style={{ marginRight: '1rem' }}>
                Font size (Hindi){' '}
                <select
                  value={otherFontSize}
                  onChange={(e) => {
                    setOtherFontSize(e.target.value);
                    setLayout(null);
                  }}
                >
                  <option value="">auto ({Math.min(21, (fontSize ?? 12) + 3)} pt)</option>
                  {HINDI_FONT_SIZES.map((size) => (
                    <option key={size} value={String(size)}>{size} pt</option>
                  ))}
                </select>
              </label>
            )}
            <label style={{ marginRight: '1rem' }}>
              Target pages{' '}
              <input
                type="number"
                min={1}
                max={formatView?.questionCount ?? 500}
                value={targetPagesText}
                placeholder={formatView?.expectedPages ? String(formatView.expectedPages) : 'auto'}
                onChange={(e) => {
                  setTargetPagesText(e.target.value);
                  setLayout(null);
                }}
                style={{ width: '4.5rem', borderColor: targetPagesInvalid ? 'crimson' : undefined }}
              />
            </label>
            {/* <button type="button" className="login-form__toggle-password" onClick={() => handleCheckLayout()} disabled={checking}>
              {checking ? 'Checking…' : 'Check layout'}
            </button> */}
            {targetPagesInvalid && (
              <p className="login-form__error" style={{ marginTop: '0.25rem' }}>
                Target pages must be a whole number of at least 1.
              </p>
            )}
            {/* {layout && (
              <p className={layout.pagesOver > 0 ? 'login-form__error' : 'master-content-transfer-page__meta'} style={{ marginTop: '0.5rem' }}>
                {layout.pagesOver > 0
                  ? `⚠ Needs ${layout.contentPages} content pages — the target is ${layout.expectedPages} (${layout.pagesOver} over) at ${layout.fontSize} pt. Choose a smaller font size and check again, or export anyway.`
                  : layout.roughWorkPages >= 4
                    ? `Fits at ${layout.fontSize} pt: 2 front + ${layout.contentPages} content + ${layout.roughWorkPages - 2} rough work = ${layout.expectedPages} pages.`
                    : `Fits at ${layout.fontSize} pt: ${layout.contentPages} content + ${layout.roughWorkPages} rough work = ${layout.expectedPages} pages.`}
                <br />
                {layout.pagePattern
                  ? <>Questions per page: {layout.questionsPerPage.join(', ')} — as set in Page Count Master.</>
                  : <>Questions per page: {layout.questionsPerPage.join(', ')} (target {layout.targetQuestionsPerPage}; balanced across pages at ≥ 20 pt line spacing).</>}
              </p>
            )}
            {layout?.pageMetrics && layout.pageMetrics.length > 0 && (
              <div style={{ maxHeight: '14rem', overflowY: 'auto', marginTop: '0.5rem' }}>
                <table className="group-table">
                  <thead>
                    <tr>
                      <th>Page</th>
                      <th>Qs</th>
                      <th>Occupied</th>
                      <th>Available</th>
                      <th>Remaining</th>
                      <th>Line Spacing</th>
                      <th>Q→Opt</th>
                      <th>Opts</th>
                      <th>Q Gap</th>
                      <th>Used</th>
                      <th>Overflow</th>
                    </tr>
                  </thead>
                  <tbody>
                    {layout.pageMetrics.map((m) => (
                      <tr key={m.pageNumber}>
                        <td>{m.pageNumber}</td>
                        <td>{m.questionCount}</td>
                        <td>{m.occupiedHeight} pt</td>
                        <td>{m.availableHeight} pt</td>
                        <td>{m.remainingHeight} pt</td>
                        <td>{m.actualLineSpacing} pt</td>
                        <td>{m.questionToOptionSpacing ?? '—'} pt</td>
                        <td>{m.betweenOptionsSpacing ?? 0} pt</td>
                        <td>{m.interQuestionSpacing} pt</td>
                        <td>{m.utilizationPercent}%</td>
                        <td>{m.overflow > 0 ? `${m.overflow} pt` : '0'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
            {layout?.overfullPages && layout.overfullPages.length > 0 && (
              <div style={{ marginTop: '0.25rem' }}>
                <p className="login-form__error">
                  ⚠ At {layout.fontSize} pt the questions on page(s) {layout.overfullPages.join(', ')} look too tall for the page.
                  Choose a smaller font size or swap questions with pages that have space.
                </p>
                <button
                  type="button"
                  className="login-form__toggle-password"
                  onClick={handleRebalanceQuestions}
                  disabled={rebalancing || checking}
                  style={{ marginTop: '0.35rem' }}
                >
                  {rebalancing ? 'Swapping questions…' : 'Swap questions from pages with space'}
                </button>
              </div>
            )}
            {rebalanceMessage && (
              <p className="master-content-transfer-page__meta" style={{ marginTop: '0.25rem' }}>
                {rebalanceMessage}
              </p>
            )} */}
            {layout?.validationChecks && layout.validationChecks.length > 0 && (
              <div style={{ marginTop: '0.6rem' }}>
                <button
                  type="button"
                  className="login-form__toggle-password"
                  onClick={() => setShowValidationChecks((v) => !v)}
                  aria-expanded={showValidationChecks}
                >
                  {showValidationChecks ? '▾' : '▸'} Validation checks ({layout.validationChecks.filter((c) => c.passed).length}/{layout.validationChecks.length} passed)
                </button>
                {showValidationChecks && (
                  <div style={{ marginTop: '0.4rem', padding: '0.5rem 0.75rem', border: '1px solid var(--border, #ddd)', borderRadius: '6px', background: 'var(--surface-2, #fafafa)' }}>
                    <ul style={{ margin: 0, paddingLeft: '1.1rem', listStyle: 'none', fontSize: '0.85rem', display: 'flex', flexDirection: 'column', gap: '0.2rem' }}>
                      {layout.validationChecks.map((c) => (
                        <li key={c.code} style={{ color: c.passed ? '#166534' : '#b42318' }}>
                          <strong>{c.passed ? '✓' : '⚠'} {c.label}:</strong>{' '}
                          <span style={{ color: 'var(--text-muted, #444)' }}>{c.detail}</span>
                        </li>
                      ))}
                    </ul>
                  </div>
                )}
              </div>
            )}
            {/* {layout && layout.tooTallQuestions.length > 0 && (
              <p className="login-form__error" style={{ marginTop: '0.25rem' }}>
                ⚠ Taller than a whole page at {layout.fontSize} pt: {layout.tooTallQuestions.map((q) => `Q${q}`).join(', ')}.
                A question and its options must stay on one page — choose a smaller font size and check again.
              </p>
            )} */}
          </div>
        )}

        {/* {latestBatch && formatView && (
          <div className="master-content-transfer-page__status">
            <label className="login-form__field">
              <span>Questions on each page — e.g. 4,4,4,3 or 15x4, 5x3; empty: pages filled by question height</span>
              <input
                type="text"
                value={pagePatternText}
                onChange={(e) => {
                  setPagePatternText(e.target.value);
                  setPatternChanged(writtenOut(e.target.value) !== (formatView.masterPagePattern ?? ''));
                  setLayout(null);
                }}
                placeholder={formatView.masterPagePattern ? compactPagePattern(formatView.masterPagePattern) : '15x4, 5x3'}
                style={{ borderColor: patternProblem ? 'crimson' : undefined }}
              />
              <small className={patternProblem ? 'login-form__error' : 'master-content-transfer-page__meta'}>
                {patternProblem
                  || (pagePatternText.trim()
                    ? `${expandPagePattern(pagePatternText)?.length ?? 0} content pages, ${formatView.questionCount} questions. `
                    : 'Pages are filled by question height. ')}
                {patternChanged ? 'Changed for this paper only (saved when you export). ' : 'As in Page Count Master. '}
                {patternChanged && (
                  <button
                    type="button"
                    className="login-form__toggle-password"
                    onClick={() => {
                      setPagePatternText(compactPagePattern(formatView.masterPagePattern));
                      setPatternChanged(false);
                      setLayout(null);
                    }}
                  >
                    Reset to Page Count Master
                  </button>
                )}
              </small>
            </label>
            <p>
              <strong>Formatting</strong> — spacing in points; leave empty for the standard spacing. Saved when you export.
            </p>
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: '1rem' }}>
              {([
                ['afterQuestion', 'Space after question'],
                ['afterOptions', 'Space after options'],
                ['between', 'Space between options (whole paper)'],
              ] as [keyof SpacingInputs, string][]).map(([field, label]) => (
                <label key={field}>
                  {label}{' '}
                  <input
                    type="number"
                    min={0}
                    max={72}
                    step={0.5}
                    value={paperSpacing[field]}
                    placeholder="standard"
                    onChange={(e) => {
                      setPaperSpacing((prev) => ({ ...prev, [field]: e.target.value }));
                      setLayout(null);
                    }}
                    style={{ width: '6rem', borderColor: spacingValid(paperSpacing[field]) ? undefined : 'crimson' }}
                  />
                </label>
              ))}
            </div>
            <p className="master-content-transfer-page__meta" style={{ marginTop: '0.25rem' }}>
              Standard: after the question 1 pt (bilingual Two Row 13 pt), after the options 6 pt (one-column boxes 10 pt — they
              keep at least 10 pt between questions), between options 0 pt. Then click Check layout.
            </p>

            <p style={{ marginTop: '0.75rem' }}>
              <button type="button" className="login-form__toggle-password" onClick={() => setShowQuestionWise((v) => !v)}>
                {showQuestionWise ? '▾' : '▸'} Question-wise settings ({Object.keys(ownFormats).length} question
                {Object.keys(ownFormats).length === 1 ? '' : 's'} with their own)
              </button>
            </p>
            {showQuestionWise && (
              <>
                <label className="master-content-transfer-page__meta">
                  <input type="checkbox" checked={onlyOwn} onChange={(e) => setOnlyOwn(e.target.checked)} /> Only questions with
                  their own settings
                </label>
                <div style={{ maxHeight: '28rem', overflowY: 'auto', marginTop: '0.5rem' }}>
                  <table className="group-table">
                    <thead>
                      <tr>
                        <th>Q</th>
                        <th>Question</th>
                        <th>{isBilingual ? 'Font size (English)' : 'Font size'}</th>
                        {isBilingual && <th>Font size (Hindi)</th>}
                        <th>Space after question</th>
                        <th>Space after options</th>
                        <th></th>
                      </tr>
                    </thead>
                    <tbody>
                      {formatView.questions
                        .filter((q) => !onlyOwn || ownFormats[q.questionNumber])
                        .map((q) => {
                          const own = ownFormats[q.questionNumber] ?? NO_OWN_FORMAT;
                          return (
                            <tr key={q.questionNumber}>
                              <td>{q.questionNumber}</td>
                              <td style={{ maxWidth: '24rem' }}>{q.text}</td>
                              <td>
                                <select value={own.fontSize} onChange={(e) => setOwn(q.questionNumber, 'fontSize', e.target.value)}>
                                  <option value="">as paper</option>
                                  {FONT_SIZES.map((size) => (
                                    <option key={size} value={String(size)}>{size} pt</option>
                                  ))}
                                </select>
                              </td>
                              {isBilingual && (
                                <td>
                                  <select value={own.otherFontSize} onChange={(e) => setOwn(q.questionNumber, 'otherFontSize', e.target.value)}>
                                    <option value="">as paper</option>
                                    {HINDI_FONT_SIZES.map((size) => (
                                      <option key={size} value={String(size)}>{size} pt</option>
                                    ))}
                                  </select>
                                </td>
                              )}
                              {(['afterQuestion', 'afterOptions'] as const).map((field) => (
                                <td key={field}>
                                  <input
                                    type="number"
                                    min={0}
                                    max={72}
                                    step={0.5}
                                    value={own[field]}
                                    placeholder="as paper"
                                    onChange={(e) => setOwn(q.questionNumber, field, e.target.value)}
                                    style={{ width: '5.5rem', borderColor: spacingValid(own[field]) ? undefined : 'crimson' }}
                                  />
                                </td>
                              ))}
                              <td>
                                {ownFormats[q.questionNumber] && (
                                  <button
                                    type="button"
                                    className="login-form__toggle-password"
                                    onClick={() => {
                                      setOwnFormats((prev) => {
                                        const next = { ...prev };
                                        delete next[q.questionNumber];
                                        return next;
                                      });
                                      setLayout(null);
                                    }}
                                  >
                                    Reset
                                  </button>
                                )}
                              </td>
                            </tr>
                          );
                        })}
                    </tbody>
                  </table>
                </div>
              </>
            )}
          </div>
        )} */}

        {exportError && <p className="login-form__error">{exportError}</p>}

        {latestBatch && (
          <div className="master-content-transfer-page__status">
            <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '0.75rem', flexWrap: 'wrap' }}>
              <div>
                <p>
                  <strong>Folio &amp; Footer</strong>
                </p>
                <p className="master-content-transfer-page__meta">
                  {appliedFolio
                    ? `Applied${appliedFolio.presetName ? ` (${appliedFolio.presetName})` : ''} · Series ${appliedFolio.config.masterSeries} · Offset +${appliedFolio.config.styling.offsetBelowTextPt} pt`
                    : 'No custom folio applied yet — configure subject/semester/code/series/year folio, page number, PTO & covers.'}
                </p>
              </div>
              <button
                type="button"
                className="login-form__toggle-password"
                onClick={() => setFolioModalOpen(true)}
              >
                {appliedFolio ? 'Edit Folio & Footer' : 'Customize Folio'}
              </button>
            </div>
          </div>
        )}

        <button
          type="button"
          className="login-form__submit"
          onClick={handleExport}
          disabled={exporting || checking || previewLoading || !latestBatch}
        >
          {exporting ? 'Exporting…' : 'Export to IDML'}
        </button>
        </div>

        <div className="export-idml-split__preview">
          <div className="export-idml-split__toolbar">
            <strong>Preview</strong>
            <span className="master-content-transfer-page__meta">
              {previewLoading ? 'Updating…' : 'Close to InDesign, not identical — check the final file in InDesign.'}
            </span>
            <div style={{ marginLeft: 'auto', display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
              <button
                type="button"
                className="login-form__toggle-password"
                aria-pressed={showGuides}
                onClick={() => setShowGuides((v) => !v)}
                style={{
                  background: showGuides ? '#fdf4ff' : 'var(--surface, #fff)',
                  borderColor: showGuides ? '#c026d3' : undefined,
                  color: showGuides ? '#a21caf' : undefined,
                  fontWeight: 500,
                }}
              >
                {showGuides ? 'Hide text area' : 'Show text area'}
              </button>
              <label>
                Zoom{' '}
                <select value={zoom} onChange={(e) => setZoom(Number(e.target.value))}>
                  {[0.5, 0.6, 0.75, 0.9, 1, 1.25].map((z) => (
                    <option key={z} value={z}>{Math.round(z * 100)}%</option>
                  ))}
                </select>
              </label>
            </div>
          </div>
          {previewError && <p className="login-form__error">{previewError}</p>}
          {formatInvalid && <p className="login-form__error">Fix the spacing values to update the preview.</p>}
          {previewData ? (
            <IdmlPreview
              data={previewData}
              settings={previewSettings}
              zoom={zoom}
              showGuides={showGuides}
              onResolvedLayout={setResolvedLayout}
              folioConfig={appliedFolio?.config ?? null}
            />
          ) : (
            !previewError && <p className="master-content-transfer-page__meta">{latestBatch ? 'Drawing the pages…' : 'Transfer the manuscript first.'}</p>
          )}
        </div>
        </div>

        {folioModalOpen && (
          <div className="folio-modal-backdrop" onClick={() => setFolioModalOpen(false)}>
            <div className="folio-modal" role="dialog" aria-label="Folio and Footer Customization" onClick={(e) => e.stopPropagation()}>
              <div className="folio-modal__header">
                <div>
                  <h2>Folio &amp; Footer Customization</h2>
                  <p className="folio-modal__subtitle">{active.manuscriptName} · {active.code}</p>
                </div>
                <button type="button" className="modal__close" onClick={() => setFolioModalOpen(false)} aria-label="Close">
                  ×
                </button>
              </div>
              <div className="folio-modal__body">
                <FolioCustomizer
                  lockDocument
                  initialTransactionId={active.transactionId}
                  documents={[{ transactionId: active.transactionId, label: active.manuscriptName, sublabel: active.code, subjectName: active.subjectName, code: active.code }]}
                  onApplied={() => {
                    setAppliedFolio(loadDocumentFolio(active.transactionId));
                  }}
                  onClose={() => setFolioModalOpen(false)}
                />
              </div>
            </div>
          </div>
        )}
      </div>
    );
  }

  return (
    <div className="master-content-transfer-page">
      <div className="master-content-transfer-page__toolbar">
        <input
          className="master-content-transfer-page__search"
          placeholder="Search by group, code, or manuscript name"
          value={search}
          onChange={(e) => {
            setSearch(e.target.value);
            setPage(0);
          }}
        />
        <button type="button" className="login-form__toggle-password" onClick={loadManuscripts} disabled={listLoading}>
          {listLoading ? 'Refreshing…' : 'Refresh'}
        </button>
      </div>

      {listError && <p className="login-form__error">{listError}</p>}

      {manuscripts && (
        <div className="master-content-transfer-page__results">
          {filteredManuscripts.length === 0 ? (
            <p className="group-search-results__empty">No manuscripts are ready for export yet.</p>
          ) : (
            <>
              {pager}
              <table className="group-table master-content-transfer-page__list-table">
                <thead>
                  <tr>
                    <th>S.N.</th>
                    <th>Group</th>
                    <th>Code</th>
                    <th>Manuscript Name</th>
                    <th>Action</th>
                  </tr>
                </thead>
                <tbody>
                  {pagedManuscripts.map((m, index) => (
                    <tr key={m.transactionId} className="group-table__row--clickable" onClick={() => openManuscript(m)}>
                      <td>{currentPage * pageSize + index + 1}</td>
                      <td>{m.groupName ?? '—'}</td>
                      <td>{m.code}</td>
                      <td>{m.manuscriptName}</td>
                      <td>
                        <button
                          type="button"
                          className="master-content-transfer-page__action-icon-btn"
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
                  ))}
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

// 18 pt down to 8 pt in half points; 12 pt is the template's standard size.
const FONT_SIZES = Array.from({ length: 21 }, (_, i) => 18 - i * 0.5);
// Bilingual Hindi defaults to English + 3 pt (up to 21 pt).
const HINDI_FONT_SIZES = Array.from({ length: 27 }, (_, i) => 21 - i * 0.5);

interface SpacingInputs {
  afterQuestion: string;
  afterOptions: string;
  between: string;
}

interface OwnFormatInputs {
  fontSize: string;
  /** Bilingual: the Hindi column's size ('' = as the paper). */
  otherFontSize: string;
  afterQuestion: string;
  afterOptions: string;
}

// const NO_OWN_FORMAT: OwnFormatInputs = { fontSize: '', otherFontSize: '', afterQuestion: '', afterOptions: '' };

// /** A typed page pattern written out in full ("15x4" -> "4,4,…"), '' when empty — to compare with Page Count Master's. */
// function writtenOut(text: string): string {
//   if (!text.trim()) return '';
//   const pages = expandPagePattern(text);
//   return pages ? pages.join(',') : `?${text}`;
// }

function pointsText(value: number | null | undefined): string {
  return value == null ? '' : String(value);
}

function pointsOrNull(text: string): number | null {
  return text.trim() === '' ? null : Number(text);
}

/** Empty (standard / as paper) or a number of points from 0 to 72. */
function spacingValid(text: string): boolean {
  if (text.trim() === '') return true;
  const n = Number(text);
  return Number.isFinite(n) && n >= 0 && n <= 72;
}

function errorText(err: unknown, fallback: string): string {
  if (axios.isAxiosError(err) && err.response?.data?.error) return err.response.data.error;
  return err instanceof Error ? err.message : fallback;
}
