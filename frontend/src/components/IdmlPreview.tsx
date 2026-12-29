import { useEffect, useLayoutEffect, useRef, useState, type CSSProperties, type ReactNode } from 'react';
import type { PreviewData, PreviewQuestion, PreviewRun, PreviewText, ResolvedLayout, ResolvedQuestion } from '../api/idmlExport';
import type { BookletSeries } from '../api/coverPages';
import type { FolioConfig, FolioElementKey } from '../utils/folioConfig';
import FolioFooterBand from './FolioFooterBand';
import './IdmlPreview.css';

/**
 * Live preview of the IDML export: every content page drawn at its real size (in points), with the
 * same column widths, cell padding, indents, line spacing and spacing as the exported file, at the
 * settings on the screen. Close to InDesign, not identical — InDesign breaks lines a little differently
 * (and without Minion Pro / Adobe Devanagari installed, lookalike fonts are used) — so InDesign stays
 * the final check. After drawing, each page is measured: a page whose questions run past the bottom
 * margin, or (one column) boxes that run into each other, are marked.
 */

/** The settings as typed on the screen (points); null = standard / as the paper. */
export interface PreviewSettings {
  fontSize: number;
  /** Bilingual: the Hindi column's size (null = same as English). */
  otherFontSize: number | null;
  afterQuestion: number | null;
  afterOptions: number | null;
  between: number | null;
  own: Record<string, { fontSize: number | null; otherFontSize: number | null; afterQuestion: number | null; afterOptions: number | null }>;
}

// A4 page geometry (IdmlTemplateGenerator), in points: 21.0 x 29.7 cm, 3 cm top/bottom, 2 cm left/right.
const PAGE_W = 595.28;
const PAGE_H = 841.89;
const MARGIN_TB = 85.04;
const MARGIN_LR = 56.69;
const TEXT_W = PAGE_W - 2 * MARGIN_LR; // 481.90 (17 cm)
const TEXT_H = PAGE_H - 2 * MARGIN_TB; // 671.81 (23.7 cm)
const GUTTER = 18;
const COL_W = (TEXT_W - GUTTER) / 2; // 231.95 — a bilingual column, and a two-column table
const BOX_GAP = 10; // between one-column question boxes
const CAPACITY = TEXT_H; // full text-area height matching IdmlPagePlanner.CAPACITY
const PX_PER_PT = 96 / 72;
const MIN_LINE_SPACING = 20;

const pt = (n: number) => `${Math.round(n * 100) / 100}pt`;

interface Effective {
  size: number;
  /** The Hindi column's size (bilingual papers). */
  otherSize: number;
  afterQuestion: number | null;
  afterOptions: number | null;
  between: number;
}

function effective(
  settings: PreviewSettings,
  questionNumber: string,
  appliedAfter?: number | null,
  appliedAfterQ?: number | null,
  appliedBetween?: number | null,
  bilingual = false,
): Effective {
  const own = settings.own[questionNumber];
  const size = own?.fontSize ?? settings.fontSize;
  const resolvedPaperOther = settings.otherFontSize ?? (bilingual ? Math.min(21, settings.fontSize + 3) : size);
  return {
    size,
    otherSize: own?.otherFontSize ?? resolvedPaperOther,
    afterQuestion: own?.afterQuestion ?? settings.afterQuestion ?? appliedAfterQ ?? null,
    afterOptions: own?.afterOptions ?? settings.afterOptions ?? appliedAfter ?? null,
    between: settings.between ?? appliedBetween ?? 0,
  };
}

/** Line spacing (leading) is locked at >= 20 pt globally and scales proportionally above that. */
const leading = (size: number) => Math.max(MIN_LINE_SPACING, (16 * size) / 12);

function Runs({ runs }: { runs: PreviewRun[] }) {
  return (
    <>
      {runs.map((r, i) =>
        r.text === null ? (
          <br key={i} />
        ) : r.position === 'SUPERSCRIPT' ? (
          <sup key={i}>{r.text}</sup>
        ) : r.position === 'SUBSCRIPT' ? (
          <sub key={i}>{r.text}</sub>
        ) : (
          <span key={i}>{r.text}</span>
        ),
      )}
    </>
  );
}

function textStyle(size: number): CSSProperties {
  return { fontSize: pt(size), lineHeight: pt(leading(size)) };
}

function optionTabWidthForSize(): number {
  return 20;
}

function Stem({
  number,
  text,
  e,
  spaceAfter,
  stemIndent = 24,
}: {
  number: string;
  text: PreviewText;
  e: Effective;
  spaceAfter: number;
  stemIndent?: number;
}) {
  return (
    <div
      className="idml-p idml-stem"
      style={{
        ...textStyle(e.size),
        paddingLeft: pt(stemIndent),
        textIndent: pt(-stemIndent),
        marginBottom: pt(spaceAfter),
      }}
    >
      <span className="idml-tab idml-tab--stem" style={{ minWidth: pt(stemIndent) }}>
        {number}.
      </span>
      <Runs runs={text.stem} />
    </div>
  );
}

function Options({
  text,
  e,
  stemIndent = 24,
  optionTabWidth = 20,
}: {
  text: PreviewText;
  e: Effective;
  stemIndent?: number;
  optionTabWidth?: number;
}) {
  const leftIndent = stemIndent + optionTabWidth;
  return (
    <>
      {text.options.map((option, i) => (
        <div
          key={i}
          className="idml-p idml-option"
          style={{
            ...textStyle(e.size),
            paddingLeft: pt(leftIndent),
            textIndent: pt(-optionTabWidth),
            marginBottom: i < text.options.length - 1 ? pt(e.between) : 0,
          }}
        >
          <span className="idml-tab idml-tab--option" style={{ minWidth: pt(optionTabWidth) }}>
            ({String.fromCharCode(65 + i)})
          </span>
          <Runs runs={option} />
        </div>
      ))}
    </>
  );
}

function Heading({ text, size }: { text: string; size: number }) {
  return (
    <div className="idml-p idml-heading" style={{ fontSize: pt(size), lineHeight: pt(Math.max(MIN_LINE_SPACING, (15 * size) / 12)) }}>
      {text}
    </div>
  );
}

const ImageBox = () => <div className="idml-image">image</div>;

function Cell({
  top,
  bottom,
  children,
  hindi,
  justify,
  qIdx,
  qLang,
  qPart,
}: {
  top: number;
  bottom: number;
  children?: ReactNode;
  hindi?: boolean;
  justify?: boolean;
  qIdx?: number;
  qLang?: 'en' | 'hi';
  qPart?: 'heading' | 'merged' | 'stem' | 'image' | 'options';
}) {
  return (
    <div
      className={`idml-cell ${hindi ? 'idml-hi' : 'idml-en'}${justify ? ' idml-cell--justify' : ''}`}
      data-q-idx={qIdx}
      data-q-lang={qLang}
      data-q-part={qPart}
      style={{ padding: `${pt(top)} ${pt(6)} ${pt(bottom)} ${pt(6)}` }}
    >
      {children}
    </div>
  );
}

/** A question's table rows (bilingual: [English, Hindi] per row; single-language two columns: one cell per row). */
function tableRows(q: PreviewQuestion, data: PreviewData, e: Effective, qIdx: number): ReactNode[] {
  const bilingual = data.language === 'BILINGUAL';
  const columns: { text: PreviewText; heading: string | null; hindi: boolean; lang: 'en' | 'hi' }[] = bilingual
    ? [
        { text: q.english, heading: q.headingEnglish, hindi: false, lang: 'en' },
        { text: q.other ?? { stem: [], options: [] }, heading: q.headingOther, hindi: true, lang: 'hi' },
      ]
    : [{ text: q.english, heading: q.headingEnglish, hindi: q.devanagari, lang: 'en' }];
  const optionsBottom = e.afterOptions ?? 6;
  const rows: ReactNode[] = [];
  const key = q.questionNumber;
  /** The settings a column is set in: a bilingual paper's Hindi column has its own size. */
  const eFor = (hindi: boolean): Effective => (bilingual && hindi ? { ...e, size: e.otherSize } : e);
  const indentFor = (hindi: boolean): number => (bilingual && hindi ? (data.otherStemIndent ?? data.stemIndent ?? 24) : (data.stemIndent ?? 24));
  const optTabFor = (): number => optionTabWidthForSize();

  if (data.headingLayout) {
    const filled = columns.some((c) => c.heading && c.heading.trim());
    rows.push(
      columns.map((c, i) => (
        <Cell key={`${key}h${i}`} top={filled ? 5 : 0} bottom={filled ? 6 : 0.5} hindi={c.hindi} qIdx={qIdx} qLang={c.lang} qPart="heading">
          {c.heading && c.heading.trim() && <Heading text={c.heading} size={data.check.fontSize} />}
        </Cell>
      )),
    );
  }

  const merged = !q.hasImage && (!bilingual || data.rowFormat === 'ONE_ROW');
  if (merged) {
    rows.push(
      columns.map((c, i) => (
        <Cell key={`${key}m${i}`} top={6} bottom={optionsBottom} hindi={c.hindi} justify={bilingual} qIdx={qIdx} qLang={c.lang} qPart="merged">
          <Stem number={q.questionNumber} text={c.text} e={eFor(c.hindi)} spaceAfter={e.afterQuestion ?? 1} stemIndent={indentFor(c.hindi)} />
          <Options text={c.text} e={eFor(c.hindi)} stemIndent={indentFor(c.hindi)} optionTabWidth={optTabFor()} />
        </Cell>
      )),
    );
    return rows.flat() as ReactNode[];
  }

  // Text, (image,) options in rows of their own — the gap between them is the text's space after plus
  // both cells' padding (standard 1 + 6 + 6), as the export splits it. In bilingual mode, the shorter
  // options cell distributes leftover row height evenly across (A)–(D) so no empty space remains.
  let stemBottom = q.hasImage ? 2 : 6;
  let optionsTop = 6;
  let stemSpace = e.afterQuestion ?? 1;
  if (e.afterQuestion != null && !q.hasImage && bilingual) {
    const padding = Math.min(12, e.afterQuestion);
    stemBottom = padding / 2;
    optionsTop = padding / 2;
    stemSpace = e.afterQuestion - padding;
  }
  rows.push(
    columns.map((c, i) => (
      <Cell key={`${key}s${i}`} top={6} bottom={stemBottom} hindi={c.hindi} qIdx={qIdx} qLang={c.lang} qPart="stem">
        <Stem number={q.questionNumber} text={c.text} e={eFor(c.hindi)} spaceAfter={stemSpace} stemIndent={indentFor(c.hindi)} />
      </Cell>
    )),
  );
  if (q.hasImage) {
    rows.push(columns.map((c, i) => <Cell key={`${key}i${i}`} top={2} bottom={2} hindi={c.hindi} qIdx={qIdx} qLang={c.lang} qPart="image"><ImageBox /></Cell>));
  }
  rows.push(
    columns.map((c, i) => (
      <Cell key={`${key}o${i}`} top={optionsTop} bottom={optionsBottom} hindi={c.hindi} justify={bilingual} qIdx={qIdx} qLang={c.lang} qPart="options">
        <Options text={c.text} e={eFor(c.hindi)} stemIndent={indentFor(c.hindi)} optionTabWidth={optTabFor()} />
      </Cell>
    )),
  );
  return rows.flat() as ReactNode[];
}

/** Matches IdmlTemplateGenerator.leftColumnCountForPage: balanced left/right split so neither column looks sparse. */
function leftColumnCount(heights: number[]): number {
  const n = heights.length;
  if (n <= 1) return n;
  let total = 0;
  for (const h of heights) total += h;
  if (n <= 3 && total <= CAPACITY + 0.5) return n;
  if (n >= 4 && n % 2 === 0) {
    const half = n / 2;
    let leftSum = 0;
    for (let i = 0; i < half; i++) leftSum += heights[i];
    const rightSum = total - leftSum;
    if (leftSum <= CAPACITY + 0.5 && rightSum <= CAPACITY + 0.5) return half;
  }
  let bestValid = -1;
  let bestValidScore = Infinity;
  let bestFallback = 1;
  let bestOverflow = Infinity;
  let bestFallbackScore = Infinity;
  let leftSum = 0;
  for (let k = 1; k < n; k++) {
    leftSum += heights[k - 1];
    const rightSum = total - leftSum;
    const score =
      Math.abs(leftSum - rightSum) +
      Math.abs(2 * k - n) * 40 +
      (k < n - k ? 60 : 0);
    if (leftSum <= CAPACITY + 0.5 && rightSum <= CAPACITY + 0.5) {
      if (score < bestValidScore - 1e-6) {
        bestValidScore = score;
        bestValid = k;
      }
    } else {
      const overflow = Math.max(0, leftSum - CAPACITY) + Math.max(0, rightSum - CAPACITY);
      if (
        overflow < bestOverflow - 1e-6 ||
        (Math.abs(overflow - bestOverflow) <= 1e-6 && score < bestFallbackScore - 1e-6)
      ) {
        bestOverflow = overflow;
        bestFallbackScore = score;
        bestFallback = k;
      }
    }
  }
  return bestValid > 0 ? bestValid : bestFallback;
}

/** Matches IdmlPagePlanner / IdmlTemplateGenerator: only pair equal-count 2-column pages when paired rows fit CAPACITY. */
function isPairedTwoColumn(heights: number[], left: number, questions: PreviewQuestion[]): boolean {
  if (left <= 0 || heights.length !== left * 2) return false;
  if (questions.some((q) => q.hasImage)) return false;
  let pairedSum = 0;
  for (let r = 0; r < left; r++) {
    pairedSum += Math.max(heights[r], heights[left + r]);
  }
  return pairedSum <= CAPACITY + 0.5;
}

const round2 = (n: number) => Math.round(n * 100) / 100;

function naturalCellHeight(cellEl: HTMLElement): number {
  const cs = getComputedStyle(cellEl);
  const pad = (parseFloat(cs.paddingTop) || 0) + (parseFloat(cs.paddingBottom) || 0);
  let childrenH = 0;
  for (let i = 0; i < cellEl.children.length; i++) {
    const child = cellEl.children[i] as HTMLElement;
    const ccs = getComputedStyle(child);
    childrenH += child.offsetHeight + (parseFloat(ccs.marginTop) || 0) + (parseFloat(ccs.marginBottom) || 0);
  }
  return (pad + childrenH) / PX_PER_PT;
}

interface PageMeasure {
  over: number;
  overlaps: string[];
}

interface ColAdjust {
  between: number;
  afterQuestion: number;
  afterOptions: number;
}

const ZERO_ADJUST: ColAdjust = { between: 0, afterQuestion: 0, afterOptions: 0 };

function distributePreviewSpace(remaining: number, optGaps: number, qGaps: number, interGaps: number): ColAdjust {
  if (remaining <= 0) return ZERO_ADJUST;
  const counts = [optGaps, qGaps, interGaps];
  const weights = [1.4, 1.65, 2.35];
  const deltas = [0, 0, 0];
  let budget = remaining;

  for (let pass = 0; pass < 4 && budget >= 0.25; pass++) {
    let weightSum = 0;
    for (let b = 0; b < 3; b++) {
      if (counts[b] > 0) weightSum += counts[b] * weights[b];
    }
    if (weightSum <= 0) break;
    const step = budget / weightSum;
    let progressed = false;
    for (let b = 0; b < 3; b++) {
      if (counts[b] <= 0) continue;
      const maxAdd = Math.floor((budget / counts[b]) * 4) / 4;
      const rawAdd = Math.floor(step * weights[b] * 4) / 4;
      const add = Math.min(rawAdd, maxAdd);
      if (add > 0) {
        deltas[b] += add;
        budget -= add * counts[b];
        progressed = true;
      }
    }
    if (!progressed) break;
  }

  while (budget >= 0.25) {
    let best = -1;
    let bestRatio = Infinity;
    for (let b = 0; b < 3; b++) {
      if (counts[b] > 0 && 0.25 * counts[b] <= budget + 1e-6) {
        const ratio = deltas[b] / weights[b];
        if (ratio < bestRatio) {
          bestRatio = ratio;
          best = b;
        }
      }
    }
    if (best < 0) break;
    deltas[best] += 0.25;
    budget -= 0.25 * counts[best];
  }
  return { between: deltas[0], afterQuestion: deltas[1], afterOptions: deltas[2] };
}

function segmentGapCounts(qs: PreviewQuestion[], settings: PreviewSettings) {
  let optGaps = 0;
  let qGaps = 0;
  let interGaps = 0;
  qs.forEach((q, j) => {
    const opts = Math.max(q.english.options.length, q.other?.options.length ?? 0);
    if (settings.between == null && opts > 1) optGaps += opts - 1;
    if (settings.own[q.questionNumber]?.afterQuestion == null && settings.afterQuestion == null) qGaps++;
    if (j < qs.length - 1 && settings.own[q.questionNumber]?.afterOptions == null && settings.afterOptions == null) {
      interGaps++;
    }
  });
  return { optGaps, qGaps, interGaps };
}

const MAX_SPACING = 72;

function withDomAdjust(
  e: Effective,
  q: PreviewQuestion,
  isLastInSegment: boolean,
  adj: ColAdjust | undefined,
  settings: PreviewSettings,
  data: PreviewData,
  oneColumnBoxes: boolean,
): Effective {
  if (!adj || (adj.between === 0 && adj.afterQuestion === 0 && adj.afterOptions === 0)) return e;
  const opts = Math.max(q.english.options.length, q.other?.options.length ?? 0);
  const canBetween = settings.between == null && opts > 1;
  const canAfterQ = settings.own[q.questionNumber]?.afterQuestion == null && settings.afterQuestion == null;
  const canAfterOpt = !isLastInSegment && settings.own[q.questionNumber]?.afterOptions == null && settings.afterOptions == null;
  const baseAfterQ = data.language === 'BILINGUAL' && data.rowFormat === 'TWO_ROW' && !q.hasImage ? 13 : 1;
  const baseAfterOpt = oneColumnBoxes ? BOX_GAP : 6;
  return {
    ...e,
    between: canBetween ? Math.min(MAX_SPACING, Math.max(0, e.between + adj.between)) : e.between,
    afterQuestion: canAfterQ
      ? Math.min(MAX_SPACING, Math.max(baseAfterQ, (e.afterQuestion ?? baseAfterQ) + adj.afterQuestion))
      : e.afterQuestion,
    afterOptions: canAfterOpt
      ? Math.min(MAX_SPACING, Math.max(baseAfterOpt, (e.afterOptions ?? baseAfterOpt) + adj.afterOptions))
      : e.afterOptions,
  };
}

function calibrateSegmentSpace(
  colH: number,
  qs: PreviewQuestion[],
  settings: PreviewSettings,
  appliedBetween: (number | null)[],
  appliedAfterQ: (number | null)[],
  appliedAfter: (number | null)[],
  indices: number[],
  data: PreviewData,
  oneColumnBoxes: boolean,
): ColAdjust {
  if (colH < TEXT_H - 0.5) {
    const { optGaps, qGaps, interGaps } = segmentGapCounts(qs, settings);
    return distributePreviewSpace(TEXT_H - colH - 0.1, optGaps, qGaps, interGaps);
  }
  if (colH > TEXT_H + 0.5) {
    // Only trim auto-added spacing (never reduce user overrides or go below baseline spacing).
    let maxBetweenSum = 0;
    let maxAfterQSum = 0;
    let maxAfterOptSum = 0;
    let optGaps = 0;
    let qGaps = 0;
    let interGaps = 0;
    qs.forEach((q, j) => {
      const idx = indices[j] ?? j;
      const e = effective(settings, q.questionNumber, appliedAfter[idx], appliedAfterQ[idx], appliedBetween[idx], data.language === 'BILINGUAL');
      const opts = Math.max(q.english.options.length, q.other?.options.length ?? 0);
      if (settings.between == null && opts > 1 && e.between > 0) {
        optGaps += opts - 1;
        maxBetweenSum += e.between * (opts - 1);
      }
      const baseAfterQ = data.language === 'BILINGUAL' && data.rowFormat === 'TWO_ROW' && !q.hasImage ? 13 : 1;
      if (settings.own[q.questionNumber]?.afterQuestion == null && settings.afterQuestion == null && (e.afterQuestion ?? baseAfterQ) > baseAfterQ) {
        qGaps++;
        maxAfterQSum += (e.afterQuestion ?? baseAfterQ) - baseAfterQ;
      }
      const baseAfterOpt = oneColumnBoxes ? BOX_GAP : 6;
      if (j < qs.length - 1 && settings.own[q.questionNumber]?.afterOptions == null && settings.afterOptions == null && (e.afterOptions ?? baseAfterOpt) > baseAfterOpt) {
        interGaps++;
        maxAfterOptSum += (e.afterOptions ?? baseAfterOpt) - baseAfterOpt;
      }
    });
    const maxTotal = maxBetweenSum + maxAfterQSum + maxAfterOptSum;
    if (maxTotal <= 0) return ZERO_ADJUST;
    const excess = Math.min(maxTotal, colH - TEXT_H + 0.75);
    const weightSum = optGaps * 1.4 + qGaps * 1.65 + interGaps * 2.35;
    if (weightSum <= 0) return ZERO_ADJUST;
    const scale = excess / weightSum;
    return {
      between: optGaps > 0 ? -Math.min(scale * 1.4, maxBetweenSum / optGaps) : 0,
      afterQuestion: qGaps > 0 ? -Math.min(scale * 1.65, maxAfterQSum / qGaps) : 0,
      afterOptions: interGaps > 0 ? -Math.min(scale * 2.35, maxAfterOptSum / interGaps) : 0,
    };
  }
  return ZERO_ADJUST;
}

export default function IdmlPreview({
  data,
  settings,
  zoom,
  showGuides = false,
  onResolvedLayout,
  folioConfig = null,
  folioSeries,
  folioFrontCount,
  folioTotalPages,
  folioSelectedElement = null,
  onSelectFolioElement,
  folioInteractive = false,
  hideSummary = false,
  onlyPageIndex = null,
}: {
  data: PreviewData;
  settings: PreviewSettings;
  zoom: number;
  showGuides?: boolean;
  onResolvedLayout?: (layout: ResolvedLayout) => void;
  folioConfig?: FolioConfig | null;
  folioSeries?: BookletSeries;
  folioFrontCount?: number;
  folioTotalPages?: number;
  folioSelectedElement?: FolioElementKey | null;
  onSelectFolioElement?: (key: FolioElementKey, pageType: 'odd' | 'even') => void;
  folioInteractive?: boolean;
  hideSummary?: boolean;
  /** When set, renders only this 0-based content page (used by Single / Tabbed booklet view modes). */
  onlyPageIndex?: number | null;
}) {
  const rootRef = useRef<HTMLDivElement>(null);
  const [measures, setMeasures] = useState<Record<number, PageMeasure>>({});
  const [fontsVersion, setFontsVersion] = useState(0);
  const [cal, setCal] = useState<{ key: string; map: Record<string, ColAdjust> }>({ key: '', map: {} });
  const onResolvedRef = useRef(onResolvedLayout);
  onResolvedRef.current = onResolvedLayout;
  const lastEmittedRef = useRef<string>('');

  useEffect(() => {
    if (typeof document !== 'undefined' && document.fonts && document.fonts.status !== 'loaded') {
      let alive = true;
      document.fonts.ready.then(() => {
        if (alive) setFontsVersion((v) => v + 1);
      });
      return () => {
        alive = false;
      };
    }
  }, []);

  // Which questions go on which page: the export's own plan.
  const pages: {
    start: number;
    questions: PreviewQuestion[];
    heights: number[];
    appliedAfter: (number | null)[];
    appliedAfterQ: (number | null)[];
    appliedBetween: (number | null)[];
  }[] = [];
  let from = 0;
  for (const count of data.check.questionsPerPage) {
    pages.push({
      start: from,
      questions: data.questions.slice(from, from + count),
      heights: data.heights.slice(from, from + count),
      appliedAfter: (data.appliedAfterOptions ?? []).slice(from, from + count),
      appliedAfterQ: (data.appliedAfterQuestion ?? []).slice(from, from + count),
      appliedBetween: (data.appliedBetweenOptions ?? []).slice(from, from + count),
    });
    from += count;
  }
  const oneColumnBoxes = data.language === 'SINGLE' && data.columns !== 'TWO_COLUMN';
  const layoutKey = JSON.stringify([
    fontsVersion,
    data.language,
    data.rowFormat,
    data.columns,
    data.headingLayout,
    data.stemIndent,
    data.otherStemIndent,
    data.check.fontSize,
    data.check.questionsPerPage,
    data.heights,
    data.appliedAfterOptions,
    data.appliedAfterQuestion,
    data.appliedBetweenOptions,
    settings,
  ]);
  const activeAdjusts = cal.key === layoutKey ? cal.map : {};

  // Measure every page once drawn: calibrate remaining text area across options/questions, and flag any overflow/overlap.
  useLayoutEffect(() => {
    const root = rootRef.current;
    if (!root) return;
    const next: Record<number, PageMeasure> = {};
    const nextAdjusts: Record<string, ColAdjust> = {};
    const needsCal = cal.key !== layoutKey;

    root.querySelectorAll<HTMLElement>('[data-page]').forEach((pageEl) => {
      const index = Number(pageEl.dataset.page);
      const page = pages[index];
      let bottom = 0;
      const overlaps: string[] = [];
      pageEl.querySelectorAll<HTMLElement>('[data-column]').forEach((col) => {
        const colH = col.offsetHeight / PX_PER_PT;
        bottom = Math.max(bottom, colH);
        if (needsCal && page) {
          const side = Number(col.dataset.column ?? 0);
          let qs: PreviewQuestion[];
          let qIndices: number[];
          if (data.language === 'SINGLE') {
            const left = leftColumnCount(page.heights);
            const paired = isPairedTwoColumn(page.heights, left, page.questions);
            if (paired && side === 0) {
              qIndices = Array.from({ length: left }, (_, r) => {
                const lCell = pageEl.querySelector<HTMLElement>(`[data-q-idx="${page.start + r}"][data-q-part="merged"]`);
                const rCell = pageEl.querySelector<HTMLElement>(`[data-q-idx="${page.start + left + r}"][data-q-part="merged"]`);
                if (lCell && rCell) {
                  return naturalCellHeight(rCell) > naturalCellHeight(lCell) + 0.25 ? left + r : r;
                }
                return page.heights[left + r] > page.heights[r] ? left + r : r;
              });
              qs = qIndices.map((idx) => page.questions[idx]);
            } else {
              const start = side === 0 ? 0 : left;
              const end = side === 0 ? left : page.questions.length;
              qIndices = Array.from({ length: Math.max(0, end - start) }, (_, i) => start + i);
              qs = page.questions.slice(start, end);
            }
          } else {
            qs = page.questions;
            qIndices = qs.map((_, i) => i);
          }
          if (qs.length >= 2 && colH >= TEXT_H * 0.25 && (colH < TEXT_H - 0.5 || colH > TEXT_H + 0.5)) {
            nextAdjusts[`${index}:${side}`] = calibrateSegmentSpace(
              colH,
              qs,
              settings,
              page.appliedBetween,
              page.appliedAfterQ,
              page.appliedAfter,
              qIndices,
              data,
              oneColumnBoxes,
            );
          }
        }
      });
      const boxes = Array.from(pageEl.querySelectorAll<HTMLElement>('[data-box]'));
      boxes.forEach((box, i) => {
        const top = Number(box.dataset.top);
        const boxBottom = top + box.offsetHeight / PX_PER_PT;
        bottom = Math.max(bottom, boxBottom);
        const nextBox = boxes[i + 1];
        if (nextBox && boxBottom > Number(nextBox.dataset.top) + 0.5) {
          overlaps.push(`Q${box.dataset.box} runs into Q${nextBox.dataset.box}`);
        }
      });
      if (needsCal && oneColumnBoxes && page && page.questions.length >= 2 && bottom >= TEXT_H * 0.25 && bottom < TEXT_H - 0.5) {
        const { optGaps, qGaps, interGaps } = segmentGapCounts(page.questions, settings);
        nextAdjusts[`${index}:0`] = distributePreviewSpace(TEXT_H - bottom - 0.1, optGaps, qGaps, interGaps);
      }
      next[index] = { over: Math.max(0, Math.round(bottom - TEXT_H)), overlaps };
    });
    setMeasures((prev) => (JSON.stringify(prev) === JSON.stringify(next) ? prev : next));
    if (needsCal) {
      lastEmittedRef.current = '';
      setCal({ key: layoutKey, map: nextAdjusts });
      return;
    }

    if (onResolvedRef.current && data.questions.length > 0) {
      const resolvedQuestions: ResolvedQuestion[] = new Array(data.questions.length);
      const leftCounts: number[] = [];
      const pairedPages: boolean[] = [];
      const isTwoColumn = data.language === 'SINGLE' && !oneColumnBoxes;

      pages.forEach((page, p) => {
        const left = isTwoColumn ? leftColumnCount(page.heights) : 0;
        const paired = isTwoColumn ? isPairedTwoColumn(page.heights, left, page.questions) : false;
        if (isTwoColumn) {
          leftCounts.push(left);
          pairedPages.push(paired);
        }
        page.questions.forEach((q, i) => {
          const gi = page.start + i;
          const baseEff = effective(
            settings,
            q.questionNumber,
            page.appliedAfter[i],
            page.appliedAfterQ[i],
            page.appliedBetween[i],
            data.language === 'BILINGUAL',
          );
          let adj: ColAdjust | undefined;
          let isLast: boolean;
          if (oneColumnBoxes) {
            adj = activeAdjusts[`${p}:0`];
            isLast = i === page.questions.length - 1;
          } else if (isTwoColumn && !paired) {
            const side = i < left ? 0 : 1;
            adj = activeAdjusts[`${p}:${side}`];
            isLast = side === 0 ? i === left - 1 : i === page.questions.length - 1;
          } else if (isTwoColumn && paired) {
            adj = activeAdjusts[`${p}:0`];
            isLast = i < left ? i === left - 1 : i === page.questions.length - 1;
          } else {
            adj = activeAdjusts[`${p}:0`];
            isLast = i === page.questions.length - 1;
          }
          const e = withDomAdjust(baseEff, q, isLast, adj, settings, data, oneColumnBoxes);
          const baseAfterQ = data.language === 'BILINGUAL' && data.rowFormat === 'TWO_ROW' && !q.hasImage ? 13 : 1;
          const baseAfterOpt = oneColumnBoxes ? BOX_GAP : 6;

          let height: number | null = null;
          let pairedRowHeight: number | null = null;
          let bilingualEnHeight: number | null = null;
          let bilingualHiHeight: number | null = null;

          if (oneColumnBoxes) {
            const boxEl = root.querySelector<HTMLElement>(`[data-q-idx="${gi}"]`);
            const nextBoxEl = i < page.questions.length - 1 ? root.querySelector<HTMLElement>(`[data-q-idx="${gi + 1}"]`) : null;
            if (boxEl) {
              const actualH = boxEl.offsetHeight / PX_PER_PT;
              const slotStep = nextBoxEl ? Number(nextBoxEl.dataset.top) - Number(boxEl.dataset.top) - BOX_GAP : actualH;
              height = round2(Math.max(actualH, slotStep));
            }
          } else if (isTwoColumn) {
            if (!q.hasImage) {
              const cellEl = root.querySelector<HTMLElement>(`[data-q-idx="${gi}"][data-q-part="merged"]`);
              if (cellEl) {
                height = round2(naturalCellHeight(cellEl));
                if (paired && i < left) {
                  pairedRowHeight = round2(cellEl.offsetHeight / PX_PER_PT);
                }
              }
            } else {
              const cells = Array.from(root.querySelectorAll<HTMLElement>(`[data-q-idx="${gi}"]`));
              if (cells.length > 0) {
                height = round2(cells.reduce((acc, el) => acc + el.offsetHeight / PX_PER_PT, 0));
              }
            }
          } else {
            const enCells = Array.from(root.querySelectorAll<HTMLElement>(`[data-q-idx="${gi}"][data-q-lang="en"]`));
            if (enCells.length > 0) {
              height = round2(enCells.reduce((acc, el) => acc + el.offsetHeight / PX_PER_PT, 0));
            }
            const part = data.rowFormat === 'ONE_ROW' && !q.hasImage ? 'merged' : 'options';
            const enEl = root.querySelector<HTMLElement>(`[data-q-idx="${gi}"][data-q-lang="en"][data-q-part="${part}"]`);
            const hiEl = root.querySelector<HTMLElement>(`[data-q-idx="${gi}"][data-q-lang="hi"][data-q-part="${part}"]`);
            if (enEl && hiEl) {
              bilingualEnHeight = round2(naturalCellHeight(enEl));
              bilingualHiHeight = round2(naturalCellHeight(hiEl));
            }
          }

          resolvedQuestions[gi] = {
            questionNumber: q.questionNumber,
            spaceAfterQuestion: round2(Math.max(0, e.afterQuestion ?? baseAfterQ)),
            spaceAfterOptions: round2(Math.max(0, e.afterOptions ?? baseAfterOpt)),
            spaceBetweenOptions: round2(Math.max(0, e.between)),
            height,
            pairedRowHeight,
            bilingualEnHeight,
            bilingualHiHeight,
          };
        });
      });

      const resolved: ResolvedLayout = {
        questionsPerPage: data.check.questionsPerPage,
        leftCounts: isTwoColumn ? leftCounts : null,
        pairedPages: isTwoColumn ? pairedPages : null,
        questions: resolvedQuestions,
      };
      const sig = JSON.stringify(resolved);
      if (sig !== lastEmittedRef.current) {
        lastEmittedRef.current = sig;
        onResolvedRef.current(resolved);
      }
    }
  });

  const pagesOver = Object.values(measures).filter((m) => m.over > 0 || m.overlaps.length > 0).length;
  const frontRoughPages = data.check.roughWorkPages >= 4 ? 2 : 0;
  const backRoughPages = Math.max(0, data.check.roughWorkPages - frontRoughPages);

  return (
    <div className={`idml-preview${showGuides ? ' idml-preview--guides' : ''}`} ref={rootRef}>
      {!hideSummary && (
        <p className="idml-preview__summary">
          {frontRoughPages > 0 ? `${frontRoughPages} front + ` : ''}
          {pages.length} content page{pages.length === 1 ? '' : 's'}
          {backRoughPages > 0 ? ` + ${backRoughPages} rough work` : ''}
          {pagesOver > 0 ? ` — ${pagesOver} page${pagesOver === 1 ? '' : 's'} need attention (marked red)` : ' — every page fits'}
        </p>
      )}
      <div className="idml-preview__pages" style={{ zoom }}>
        {pages.map((page, p) => {
          const m = measures[p];
          const metrics = data.check.pageMetrics?.[p];
          const bad = !!m && (m.over > 0 || m.overlaps.length > 0);
          let content: ReactNode;
          if (oneColumnBoxes) {
            const adj = activeAdjusts[`${p}:0`] ?? ZERO_ADJUST;
            let y = 0;
            let extraTop = 0;
            content = page.questions.map((q, i) => {
              const baseEff = effective(settings, q.questionNumber, page.appliedAfter[i], page.appliedAfterQ[i], page.appliedBetween[i]);
              const e = withDomAdjust(baseEff, q, i === page.questions.length - 1, adj, settings, data, true);
              const top = y + extraTop;
              y += page.heights[i] + BOX_GAP;
              extraTop += (e.between - baseEff.between) * Math.max(0, q.english.options.length - 1)
                + ((e.afterQuestion ?? 1) - (baseEff.afterQuestion ?? 1))
                + (i < page.questions.length - 1 ? ((e.afterOptions ?? BOX_GAP) - (baseEff.afterOptions ?? BOX_GAP)) : 0);
              const extraBelow = e.afterOptions != null ? Math.max(0, e.afterOptions - BOX_GAP) : 0;
              return (
                <div
                  key={q.questionNumber}
                  className={`idml-box ${q.devanagari ? 'idml-hi' : 'idml-en'}`}
                  data-box={q.questionNumber}
                  data-q-idx={page.start + i}
                  data-top={top}
                  style={{ top: pt(top), width: pt(TEXT_W), paddingBottom: pt(extraBelow) }}
                >
                  {q.headingEnglish && q.headingEnglish.trim() && <Heading text={q.headingEnglish} size={data.check.fontSize} />}
                  <Stem number={q.questionNumber} text={q.english} e={e} spaceAfter={e.afterQuestion ?? 1} stemIndent={data.stemIndent ?? 24} />
                  {q.hasImage && <ImageBox />}
                  <Options text={q.english} e={e} stemIndent={data.stemIndent ?? 24} optionTabWidth={optionTabWidthForSize()} />
                </div>
              );
            });
          } else if (data.language === 'SINGLE') {
            const left = leftColumnCount(page.heights);
            const leftQs = page.questions.slice(0, left);
            const rightQs = page.questions.slice(left);
            if (isPairedTwoColumn(page.heights, left, page.questions)) {
              const adj = activeAdjusts[`${p}:0`];
              const renderSingleCell = (q: PreviewQuestion | null, colSide: number, rowIdx: number, qLocalIdx: number, isRowLast: boolean) => {
                if (!q) {
                  return <div key={`empty-${rowIdx}-${colSide}`} />;
                }
                const e = withDomAdjust(
                  effective(
                    settings,
                    q.questionNumber,
                    page.appliedAfter[qLocalIdx],
                    page.appliedAfterQ[qLocalIdx],
                    page.appliedBetween[qLocalIdx],
                  ),
                  q,
                  isRowLast,
                  adj,
                  settings,
                  data,
                  false,
                );
                const optionsBottom = e.afterOptions ?? 6;
                return (
                  <Cell
                    key={`${q.questionNumber}-${rowIdx}-${colSide}`}
                    top={6}
                    bottom={optionsBottom}
                    hindi={q.devanagari}
                    justify
                    qIdx={page.start + qLocalIdx}
                    qLang="en"
                    qPart="merged"
                  >
                    {q.headingEnglish && q.headingEnglish.trim() && <Heading text={q.headingEnglish} size={data.check.fontSize} />}
                    <Stem number={q.questionNumber} text={q.english} e={e} spaceAfter={e.afterQuestion ?? 1} stemIndent={data.stemIndent ?? 24} />
                    {q.hasImage && <ImageBox />}
                    <Options text={q.english} e={e} stemIndent={data.stemIndent ?? 24} optionTabWidth={optionTabWidthForSize()} />
                  </Cell>
                );
              };
              content = (
                <div
                  className="idml-table"
                  data-column={0}
                  style={{ left: 0, width: pt(2 * COL_W + GUTTER), gridTemplateColumns: `${pt(COL_W)} ${pt(COL_W)}`, columnGap: pt(GUTTER) }}
                >
                  {leftQs.flatMap((lq, r) => [
                    renderSingleCell(lq, 0, r, r, r === leftQs.length - 1),
                    renderSingleCell(r < rightQs.length ? rightQs[r] : null, 1, r, left + r, r === leftQs.length - 1),
                  ])}
                </div>
              );
            } else {
              content = [
                { qs: leftQs, offset: 0 },
                { qs: rightQs, offset: left },
              ].map(({ qs, offset }, side) => {
                const adj = activeAdjusts[`${p}:${side}`];
                return (
                  <div
                    key={side}
                    className="idml-table"
                    data-column={side}
                    style={{ left: pt(side === 0 ? 0 : COL_W + GUTTER), width: pt(COL_W), gridTemplateColumns: pt(COL_W) }}
                  >
                    {qs.flatMap((q, idx) =>
                      tableRows(
                        q,
                        data,
                        withDomAdjust(
                          effective(
                            settings,
                            q.questionNumber,
                            page.appliedAfter[offset + idx],
                            page.appliedAfterQ[offset + idx],
                            page.appliedBetween[offset + idx],
                          ),
                          q,
                          idx === qs.length - 1,
                          adj,
                          settings,
                          data,
                          false,
                        ),
                        page.start + offset + idx,
                      ),
                    )}
                  </div>
                );
              });
            }
          } else {
            const adj = activeAdjusts[`${p}:0`];
            content = (
              <div className="idml-table" data-column={0} style={{ left: 0, width: pt(2 * COL_W), gridTemplateColumns: `${pt(COL_W)} ${pt(COL_W)}` }}>
                {page.questions.flatMap((q, idx) =>
                  tableRows(
                    q,
                    data,
                    withDomAdjust(
                      effective(
                        settings,
                        q.questionNumber,
                        page.appliedAfter[idx],
                        page.appliedAfterQ[idx],
                        page.appliedBetween[idx],
                        true,
                      ),
                      q,
                      idx === page.questions.length - 1,
                      adj,
                      settings,
                      data,
                      false,
                    ),
                    page.start + idx,
                  ),
                )}
              </div>
            );
          }
          const effectiveFront = folioFrontCount ?? frontRoughPages;
          const effectiveTotal = folioTotalPages ?? (pages.length + frontRoughPages + backRoughPages);
          const physicalPageNum = p + 1 + effectiveFront;
          if (onlyPageIndex != null && p !== onlyPageIndex) {
            return null;
          }
          return (
            <div key={p} className="idml-preview__page-wrap" data-booklet-page={physicalPageNum}>
              <div className={`idml-preview__label${bad ? ' idml-preview__label--bad' : ''}`}>
                Page {physicalPageNum}
                {effectiveFront > 0 ? ` (content ${p + 1})` : ''} · {page.questions.length} question{page.questions.length === 1 ? '' : 's'}
                {metrics && ` · ${metrics.utilizationPercent}% used (${metrics.occupiedHeight}/${metrics.availableHeight} pt, Q gap ${metrics.interQuestionSpacing} pt${metrics.questionToOptionSpacing != null ? `, Q→opt ${metrics.questionToOptionSpacing} pt` : ''}${metrics.betweenOptionsSpacing ? `, opts ${metrics.betweenOptionsSpacing} pt` : ''})`}
                {m && m.over > 0 && ` · runs ${m.over} pt past the bottom margin`}
                {m && m.overlaps.length > 0 && ` · ${m.overlaps.join(', ')}`}
              </div>
              <div className={`idml-page${bad ? ' idml-page--bad' : ''}`} data-page={p} style={{ width: pt(PAGE_W), height: pt(PAGE_H) }}>
                <div className="idml-page__text" style={{ left: pt(MARGIN_LR), top: pt(MARGIN_TB), width: pt(TEXT_W), height: pt(TEXT_H) }}>
                  {showGuides && (data.language === 'BILINGUAL' || data.columns === 'TWO_COLUMN') && (
                    <>
                      <div className="idml-guide-col" style={{ left: 0, width: pt(COL_W) }} />
                      <div
                        className="idml-guide-col"
                        style={{ left: pt(data.language === 'BILINGUAL' ? COL_W : COL_W + GUTTER), width: pt(COL_W) }}
                      />
                    </>
                  )}
                  {content}
                </div>
                {folioConfig && (
                  <FolioFooterBand
                    config={folioConfig}
                    pageMeta={{
                      physicalPage: physicalPageNum,
                      totalPhysicalPages: effectiveTotal,
                      role: 'content',
                      frontCoverCount: effectiveFront,
                    }}
                    series={folioSeries ?? folioConfig.masterSeries}
                    marginXPt={MARGIN_LR}
                    showGuides={showGuides}
                    selectedElement={folioSelectedElement}
                    onSelectElement={onSelectFolioElement}
                    interactive={folioInteractive}
                  />
                )}
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
}
