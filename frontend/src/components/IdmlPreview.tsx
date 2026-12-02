import { useLayoutEffect, useRef, useState, type CSSProperties, type ReactNode } from 'react';
import type { PreviewData, PreviewQuestion, PreviewRun, PreviewText } from '../api/idmlExport';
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

// The export's page geometry (IdmlTemplateGenerator), in points.
const PAGE_W = 576;
const PAGE_H = 720;
const MARGIN = 36;
const TEXT_W = PAGE_W - 2 * MARGIN; // 504
const TEXT_H = PAGE_H - 2 * MARGIN; // 648
const GUTTER = 18;
const COL_W = (TEXT_W - GUTTER) / 2; // 243 — a bilingual column, and a two-column table
const BOX_GAP = 10; // between one-column question boxes
const CAPACITY = TEXT_H - 20; // where the export starts the right column (IdmlPagePlanner.CAPACITY)
const PX_PER_PT = 96 / 72;

const pt = (n: number) => `${Math.round(n * 100) / 100}pt`;

interface Effective {
  size: number;
  /** The Hindi column's size (bilingual papers). */
  otherSize: number;
  afterQuestion: number | null;
  afterOptions: number | null;
  between: number;
}

function effective(settings: PreviewSettings, questionNumber: string): Effective {
  const own = settings.own[questionNumber];
  const size = own?.fontSize ?? settings.fontSize;
  return {
    size,
    otherSize: own?.otherFontSize ?? settings.otherFontSize ?? size,
    afterQuestion: own?.afterQuestion ?? settings.afterQuestion,
    afterOptions: own?.afterOptions ?? settings.afterOptions,
    between: settings.between ?? 0,
  };
}

/** The template sets text on 16 pt lines at 12 pt; another size scales its line spacing too. */
const leading = (size: number) => (16 * size) / 12;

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

function Stem({ number, text, e, spaceAfter }: { number: string; text: PreviewText; e: Effective; spaceAfter: number }) {
  return (
    <div className="idml-p idml-stem" style={{ ...textStyle(e.size), marginBottom: pt(spaceAfter) }}>
      <span className="idml-tab idml-tab--stem">{number}.</span>
      <Runs runs={text.stem} />
    </div>
  );
}

function Options({ text, e }: { text: PreviewText; e: Effective }) {
  return (
    <>
      {text.options.map((option, i) => (
        <div
          key={i}
          className="idml-p idml-option"
          style={{ ...textStyle(e.size), marginBottom: i < text.options.length - 1 ? pt(e.between) : 0 }}
        >
          <span className="idml-tab idml-tab--option">({String.fromCharCode(65 + i)})</span>
          <Runs runs={option} />
        </div>
      ))}
    </>
  );
}

function Heading({ text, size }: { text: string; size: number }) {
  return (
    <div className="idml-p idml-heading" style={{ fontSize: pt(size), lineHeight: pt((15 * size) / 12) }}>
      {text}
    </div>
  );
}

const ImageBox = () => <div className="idml-image">image</div>;

function Cell({ top, bottom, children, hindi }: { top: number; bottom: number; children?: ReactNode; hindi?: boolean }) {
  return (
    <div className={`idml-cell ${hindi ? 'idml-hi' : 'idml-en'}`} style={{ padding: `${pt(top)} ${pt(6)} ${pt(bottom)} ${pt(6)}` }}>
      {children}
    </div>
  );
}

/** A question's table rows (bilingual: [English, Hindi] per row; single-language two columns: one cell per row). */
function tableRows(q: PreviewQuestion, data: PreviewData, e: Effective): ReactNode[] {
  const bilingual = data.language === 'BILINGUAL';
  const columns: { text: PreviewText; heading: string | null; hindi: boolean }[] = bilingual
    ? [
        { text: q.english, heading: q.headingEnglish, hindi: false },
        { text: q.other ?? { stem: [], options: [] }, heading: q.headingOther, hindi: true },
      ]
    : [{ text: q.english, heading: q.headingEnglish, hindi: q.devanagari }];
  const optionsBottom = e.afterOptions ?? 6;
  const rows: ReactNode[] = [];
  const key = q.questionNumber;
  /** The settings a column is set in: a bilingual paper's Hindi column has its own size. */
  const eFor = (hindi: boolean): Effective => (bilingual && hindi ? { ...e, size: e.otherSize } : e);

  if (data.headingLayout) {
    const filled = columns.some((c) => c.heading && c.heading.trim());
    rows.push(
      columns.map((c, i) => (
        <Cell key={`${key}h${i}`} top={filled ? 5 : 0} bottom={filled ? 6 : 0.5} hindi={c.hindi}>
          {c.heading && c.heading.trim() && <Heading text={c.heading} size={data.check.fontSize} />}
        </Cell>
      )),
    );
  }

  const merged = !q.hasImage && (!bilingual || data.rowFormat === 'ONE_ROW');
  if (merged) {
    rows.push(
      columns.map((c, i) => (
        <Cell key={`${key}m${i}`} top={6} bottom={optionsBottom} hindi={c.hindi}>
          <Stem number={q.questionNumber} text={c.text} e={eFor(c.hindi)} spaceAfter={e.afterQuestion ?? 1} />
          <Options text={c.text} e={eFor(c.hindi)} />
        </Cell>
      )),
    );
    return rows.flat() as ReactNode[];
  }

  // Text, (image,) options in rows of their own — the gap between them is the text's space after plus
  // both cells' padding (standard 1 + 6 + 6), as the export splits it.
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
      <Cell key={`${key}s${i}`} top={6} bottom={stemBottom} hindi={c.hindi}>
        <Stem number={q.questionNumber} text={c.text} e={eFor(c.hindi)} spaceAfter={stemSpace} />
      </Cell>
    )),
  );
  if (q.hasImage) {
    rows.push(columns.map((c, i) => <Cell key={`${key}i${i}`} top={2} bottom={2} hindi={c.hindi}><ImageBox /></Cell>));
  }
  rows.push(
    columns.map((c, i) => (
      <Cell key={`${key}o${i}`} top={optionsTop} bottom={optionsBottom} hindi={c.hindi}>
        <Options text={c.text} e={eFor(c.hindi)} />
      </Cell>
    )),
  );
  return rows.flat() as ReactNode[];
}

/** How many of a page's questions go down the left column (the export's rule, from the estimated heights). */
function leftColumnCount(heights: number[]): number {
  let count = 0;
  let used = 0;
  for (const h of heights) {
    if (count > 0 && used + h > CAPACITY) break;
    used += h;
    count++;
  }
  return count;
}

interface PageMeasure {
  over: number;
  overlaps: string[];
}

export default function IdmlPreview({ data, settings, zoom }: { data: PreviewData; settings: PreviewSettings; zoom: number }) {
  const rootRef = useRef<HTMLDivElement>(null);
  const [measures, setMeasures] = useState<Record<number, PageMeasure>>({});

  // Which questions go on which page: the export's own plan.
  const pages: { questions: PreviewQuestion[]; heights: number[] }[] = [];
  let from = 0;
  for (const count of data.check.questionsPerPage) {
    pages.push({ questions: data.questions.slice(from, from + count), heights: data.heights.slice(from, from + count) });
    from += count;
  }
  const oneColumnBoxes = data.language === 'SINGLE' && data.columns !== 'TWO_COLUMN';

  // Measure every page once drawn: how far its content reaches, and boxes that run into each other.
  useLayoutEffect(() => {
    const root = rootRef.current;
    if (!root) return;
    const next: Record<number, PageMeasure> = {};
    root.querySelectorAll<HTMLElement>('[data-page]').forEach((pageEl) => {
      const index = Number(pageEl.dataset.page);
      let bottom = 0;
      const overlaps: string[] = [];
      pageEl.querySelectorAll<HTMLElement>('[data-column]').forEach((col) => {
        bottom = Math.max(bottom, col.offsetHeight / PX_PER_PT);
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
      next[index] = { over: Math.max(0, Math.round(bottom - TEXT_H)), overlaps };
    });
    setMeasures((prev) => (JSON.stringify(prev) === JSON.stringify(next) ? prev : next));
  });

  const pagesOver = Object.values(measures).filter((m) => m.over > 0 || m.overlaps.length > 0).length;

  return (
    <div className="idml-preview" ref={rootRef}>
      <p className="idml-preview__summary">
        {pages.length} content page{pages.length === 1 ? '' : 's'}
        {data.check.roughWorkPages > 0 ? ` + ${data.check.roughWorkPages} rough work` : ''}
        {pagesOver > 0 ? ` — ${pagesOver} page${pagesOver === 1 ? '' : 's'} need attention (marked red)` : ' — every page fits'}
      </p>
      <div className="idml-preview__pages" style={{ zoom }}>
        {pages.map((page, p) => {
          const m = measures[p];
          const bad = !!m && (m.over > 0 || m.overlaps.length > 0);
          let content: ReactNode;
          if (oneColumnBoxes) {
            let y = 0;
            content = page.questions.map((q, i) => {
              const e = effective(settings, q.questionNumber);
              const top = y;
              y += page.heights[i] + BOX_GAP;
              const extraBelow = e.afterOptions != null ? Math.max(0, e.afterOptions - BOX_GAP) : 0;
              return (
                <div
                  key={q.questionNumber}
                  className={`idml-box ${q.devanagari ? 'idml-hi' : 'idml-en'}`}
                  data-box={q.questionNumber}
                  data-top={top}
                  style={{ top: pt(top), width: pt(TEXT_W), paddingBottom: pt(extraBelow) }}
                >
                  {q.headingEnglish && q.headingEnglish.trim() && <Heading text={q.headingEnglish} size={data.check.fontSize} />}
                  <Stem number={q.questionNumber} text={q.english} e={e} spaceAfter={e.afterQuestion ?? 1} />
                  {q.hasImage && <ImageBox />}
                  <Options text={q.english} e={e} />
                </div>
              );
            });
          } else if (data.language === 'SINGLE') {
            const left = leftColumnCount(page.heights);
            content = [page.questions.slice(0, left), page.questions.slice(left)].map((qs, side) => (
              <div
                key={side}
                className="idml-table"
                data-column={side}
                style={{ left: pt(side === 0 ? 0 : COL_W + GUTTER), width: pt(COL_W), gridTemplateColumns: pt(COL_W) }}
              >
                {qs.flatMap((q) => tableRows(q, data, effective(settings, q.questionNumber)))}
              </div>
            ));
          } else {
            content = (
              <div className="idml-table" data-column={0} style={{ left: 0, width: pt(2 * COL_W), gridTemplateColumns: `${pt(COL_W)} ${pt(COL_W)}` }}>
                {page.questions.flatMap((q) => tableRows(q, data, effective(settings, q.questionNumber)))}
              </div>
            );
          }
          return (
            <div key={p} className="idml-preview__page-wrap">
              <div className={`idml-preview__label${bad ? ' idml-preview__label--bad' : ''}`}>
                Page {p + 1} · {page.questions.length} question{page.questions.length === 1 ? '' : 's'}
                {m && m.over > 0 && ` · runs ${m.over} pt past the bottom margin`}
                {m && m.overlaps.length > 0 && ` · ${m.overlaps.join(', ')}`}
              </div>
              <div className={`idml-page${bad ? ' idml-page--bad' : ''}`} data-page={p} style={{ width: pt(PAGE_W), height: pt(PAGE_H) }}>
                <div className="idml-page__text" style={{ left: pt(MARGIN), top: pt(MARGIN), width: pt(TEXT_W), height: pt(TEXT_H) }}>
                  {content}
                </div>
              </div>
            </div>
          );
        })}
      </div>
    </div>
  );
}
