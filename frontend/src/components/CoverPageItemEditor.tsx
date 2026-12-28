import { useState } from 'react';
import {
  type BookletSeries,
  type CandidateFieldItem,
  type CoverPageItem,
  type CoverPageKind,
  type CustomTextBlock,
  type HeaderLineItem,
  type InstructionItem,
  type PositionedTextElement,
} from '../api/coverPages';
import {
  buildNp807HeaderLines,
  defaultHeaderLinesFromPage,
  isExactLayoutPage,
  makeBlankCoverPage,
  makeNp807FrontPage,
} from '../utils/coverPageLayout';

const ALL_SERIES: BookletSeries[] = ['A', 'B', 'C', 'D'];

interface CoverPageItemEditorProps {
  page: CoverPageItem;
  pageLabel: string;
  bilingual: boolean;
  activeSeries: BookletSeries;
  onChangeSeries: (s: BookletSeries) => void;
  onChange: (next: CoverPageItem) => void;
  copyTargets: { key: string; label: string; item: CoverPageItem }[];
  onCopyFrom: (source: CoverPageItem) => void;
  selectedElementId?: string | null;
  onSelectElement?: (id: string | null) => void;
}

export default function CoverPageItemEditor({
  page,
  pageLabel,
  bilingual,
  activeSeries,
  onChangeSeries,
  onChange,
  copyTargets,
  onCopyFrom,
  selectedElementId,
  onSelectElement,
}: CoverPageItemEditorProps) {
  const [elementSearch, setElementSearch] = useState('');
  const [showGuide, setShowGuide] = useState(false);
  const [dragHeaderIdx, setDragHeaderIdx] = useState<number | null>(null);
  const patch = <K extends keyof CoverPageItem>(key: K, value: CoverPageItem[K]) => {
    onChange({ ...page, [key]: value });
  };

  if (isExactLayoutPage(page)) {
    const elements = page.layoutElements ?? [];
    const q = elementSearch.trim().toLowerCase();
    const visibleEls = q ? elements.filter((el) => el.text.toLowerCase().includes(q)) : elements;
    const updateEl = (id: string, p: Partial<PositionedTextElement>) => {
      patch(
        'layoutElements',
        elements.map((el) => (el.id === id ? { ...el, ...p } : el)),
      );
    };
    const removeEl = (id: string) => {
      patch(
        'layoutElements',
        elements.filter((el) => el.id !== id),
      );
      if (selectedElementId === id) {
        onSelectElement?.(null);
      }
    };
    const addEl = () => {
      const next: PositionedTextElement = {
        id: `${page.id}-el-${Date.now()}`,
        x: 60,
        y: 60,
        w: 220,
        h: 22,
        pageWidth: elements[0]?.pageWidth || 595.28,
        pageHeight: elements[0]?.pageHeight || 841.89,
        text: 'New editable text',
        fontSize: 12,
        bold: false,
        italic: false,
        align: 'left',
        color: '#111111',
        rotation: 0,
      };
      patch('layoutElements', [...elements, next]);
      onSelectElement?.(next.id);
    };

    return (
      <>
        <div className="cover-designer-section" style={{ borderColor: 'var(--accent, #3f6fd8)' }}>
          <div className="cover-designer-section__title">
            <span>Exact Imported Layout: {pageLabel}</span>
            <button
              type="button"
              className="cover-btn-small cover-btn-small--danger"
              onClick={() => onChange(makeBlankCoverPage(page.id, page.label, ''))}
            >
              Clear Page
            </button>
          </div>
          <label className="cover-designer-field">
            <span>Page Label</span>
            <input type="text" value={page.label} onChange={(e) => patch('label', e.target.value)} />
          </label>
          <div style={{ fontSize: '0.74rem', opacity: 0.78, lineHeight: 1.35 }}>
            Click any text directly on the page preview or edit it below. All borders, boxes, rules, and graphics
            from your original PDF stay pixel-exact.
          </div>
          <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
            <button type="button" className="cover-btn-primary" onClick={addEl}>
              + Add Text Box
            </button>
            <button
              type="button"
              className="cover-btn-small"
              onClick={() =>
                onChange({
                  ...page,
                  kind: 'FRONT_COVER',
                  backgroundImageDataUrl: null,
                  layoutElements: [],
                  showHeader: true,
                  showCandidateBox: true,
                })
              }
            >
              Switch to Standard Form
            </button>
          </div>
        </div>

        <div className="cover-designer-section">
          <div className="cover-designer-section__title">
            <span>Series Preview (A / B / C / D)</span>
          </div>
          <div className="cover-series-pills">
            {ALL_SERIES.map((letter) => (
              <button
                key={letter}
                type="button"
                className={activeSeries === letter ? 'cover-series-pill cover-series-pill--active' : 'cover-series-pill'}
                onClick={() => onChangeSeries(letter)}
              >
                {letter}
              </button>
            ))}
          </div>
        </div>

        <div className="cover-designer-section">
          <div className="cover-designer-section__title">
            <span>Editable Text Elements ({elements.length})</span>
          </div>
          <input
            type="text"
            className="cover-catch-search"
            placeholder="Search text on this page…"
            value={elementSearch}
            onChange={(e) => setElementSearch(e.target.value)}
          />
          {visibleEls.length === 0 ? (
            <div style={{ fontSize: '0.78rem', opacity: 0.65 }}>No matching text elements.</div>
          ) : (
            visibleEls.map((el) => {
              const isSel = selectedElementId === el.id;
              return (
                <div
                  key={el.id}
                  className="cover-item-card"
                  style={isSel ? { borderColor: 'var(--accent, #3f6fd8)', background: 'rgba(63,111,216,0.06)' } : undefined}
                  onClick={() => onSelectElement?.(el.id)}
                >
                  <div className="cover-item-card__head">
                    <span style={{ opacity: 0.7 }}>
                      {Math.round(el.x)}, {Math.round(el.y)} pt
                    </span>
                    <button
                      type="button"
                      className="cover-btn-small cover-btn-small--danger"
                      onClick={(e) => {
                        e.stopPropagation();
                        removeEl(el.id);
                      }}
                    >
                      Remove
                    </button>
                  </div>
                  <textarea
                    value={el.text}
                    rows={Math.max(1, Math.min(4, Math.ceil(el.text.length / 44)))}
                    onChange={(e) => updateEl(el.id, { text: e.target.value })}
                    style={{
                      width: '100%',
                      boxSizing: 'border-box',
                      padding: '4px 6px',
                      border: '1px solid var(--border-color, #d0d5dd)',
                      borderRadius: 4,
                      fontSize: '0.82rem',
                      fontFamily: /[\u0900-\u097F]/.test(el.text)
                        ? "'Noto Sans Devanagari', 'Mangal', 'Nirmala UI', sans-serif"
                        : 'inherit',
                    }}
                  />
                  <div className="cover-designer-row">
                    <label className="cover-designer-field">
                      <span>Font size (pt)</span>
                      <input
                        type="number"
                        min={6}
                        max={48}
                        step={0.5}
                        value={el.fontSize}
                        onChange={(e) => updateEl(el.id, { fontSize: Number(e.target.value) || 10 })}
                      />
                    </label>
                    <label className="cover-designer-field">
                      <span>Align</span>
                      <select
                        value={el.align}
                        onChange={(e) => updateEl(el.id, { align: e.target.value as PositionedTextElement['align'] })}
                      >
                        <option value="left">Left</option>
                        <option value="center">Center</option>
                        <option value="right">Right</option>
                      </select>
                    </label>
                  </div>
                  <div className="cover-designer-checks">
                    <label>
                      <input
                        type="checkbox"
                        checked={el.bold}
                        onChange={(e) => updateEl(el.id, { bold: e.target.checked })}
                      />
                      Bold
                    </label>
                    <label>
                      <input
                        type="checkbox"
                        checked={el.color === '#c81e1e'}
                        onChange={(e) => updateEl(el.id, { color: e.target.checked ? '#c81e1e' : '#111111' })}
                      />
                      Red
                    </label>
                  </div>
                </div>
              );
            })
          )}
        </div>
      </>
    );
  }

  const applyKindPreset = (kind: CoverPageKind) => {
    if (kind === 'BLANK') {
      onChange({
        ...makeBlankCoverPage(page.id, page.label, page.backgroundNote),
        kind: 'BLANK',
      });
    } else if (kind === 'FRONT_COVER') {
      onChange({ ...page, kind, showHeader: true, showCandidateBox: true, showQrCode: true });
    } else if (kind === 'BACK_COVER') {
      onChange({ ...page, kind, showHeader: false, showCandidateBox: false, showOmrExample: true, showQrCode: true });
    } else if (kind === 'INSTRUCTIONS') {
      onChange({ ...page, kind, showHeader: false, showCandidateBox: false });
    } else {
      onChange({ ...page, kind });
    }
  };

  const updateCandidate = (idx: number, p: Partial<CandidateFieldItem>) => {
    patch(
      'candidateFields',
      page.candidateFields.map((item, i) => (i === idx ? { ...item, ...p } : item)),
    );
  };

  const addCandidate = () => {
    patch('candidateFields', [
      ...page.candidateFields,
      { id: `cand-${Date.now()}`, labelEn: 'New Field', labelHi: '', fullWidth: false },
    ]);
  };

  const removeCandidate = (idx: number) => {
    patch(
      'candidateFields',
      page.candidateFields.filter((_, i) => i !== idx),
    );
  };

  const updateInstruction = (
    key: 'instructionsBeforeExample' | 'instructionsAfterExample',
    idx: number,
    p: Partial<InstructionItem>,
  ) => {
    patch(
      key,
      page[key].map((item, i) => (i === idx ? { ...item, ...p } : item)),
    );
  };

  const addInstruction = (key: 'instructionsBeforeExample' | 'instructionsAfterExample') => {
    const existing = page[key];
    const nextNum = String(
      existing.reduce((max, item) => {
        const n = Number(item.number);
        return Number.isFinite(n) && n > max ? n : max;
      }, key === 'instructionsBeforeExample' ? 0 : 4) + 1,
    );
    patch(key, [...existing, { number: nextNum, en: '', hi: '' }]);
  };

  const removeInstruction = (key: 'instructionsBeforeExample' | 'instructionsAfterExample', idx: number) => {
    patch(
      key,
      page[key].filter((_, i) => i !== idx),
    );
  };

  const updateBlock = (idx: number, p: Partial<CustomTextBlock>) => {
    patch(
      'customBlocks',
      page.customBlocks.map((b, i) => (i === idx ? { ...b, ...p } : b)),
    );
  };

  const addBlock = () => {
    patch('customBlocks', [
      ...page.customBlocks,
      {
        id: `blk-${Date.now()}`,
        label: `Text Area ${page.customBlocks.length + 1}`,
        text: '',
        align: 'left',
        fontSize: 11,
        bold: false,
      },
    ]);
  };

  const removeBlock = (idx: number) => {
    patch(
      'customBlocks',
      page.customBlocks.filter((_, i) => i !== idx),
    );
  };

  const renderInstructionList = (title: string, key: 'instructionsBeforeExample' | 'instructionsAfterExample') => (
    <div className="cover-designer-section">
      <div className="cover-designer-section__title">
        <span>{title}</span>
        <button type="button" className="cover-btn-small" onClick={() => addInstruction(key)}>
          + Add
        </button>
      </div>
      {page[key].length === 0 && <div style={{ fontSize: '0.78rem', opacity: 0.6 }}>No instructions on this page yet.</div>}
      {page[key].map((item, idx) => (
        <div key={idx} className="cover-item-card">
          <div className="cover-item-card__head">
            <label style={{ display: 'inline-flex', alignItems: 'center', gap: 6 }}>
              No.
              <input
                type="text"
                value={item.number}
                onChange={(e) => updateInstruction(key, idx, { number: e.target.value })}
                style={{ width: 42, padding: '2px 5px', border: '1px solid var(--border-color, #d0d5dd)', borderRadius: 4 }}
              />
            </label>
            <button type="button" className="cover-btn-small cover-btn-small--danger" onClick={() => removeInstruction(key, idx)}>
              Remove
            </button>
          </div>
          <label className="cover-designer-field">
            <span>English</span>
            <textarea value={item.en} onChange={(e) => updateInstruction(key, idx, { en: e.target.value })} />
          </label>
          {bilingual && (
            <label className="cover-designer-field">
              <span>Hindi</span>
              <textarea value={item.hi} onChange={(e) => updateInstruction(key, idx, { hi: e.target.value })} />
            </label>
          )}
        </div>
      ))}
    </div>
  );

  return (
    <>
      <div className="cover-designer-section" style={{ borderColor: 'var(--accent, #3f6fd8)' }}>
        <div className="cover-designer-section__title">
          <span>Editing: {pageLabel}</span>
          <button
            type="button"
            className="cover-btn-small cover-btn-small--danger"
            onClick={() => onChange(makeBlankCoverPage(page.id, page.label, ''))}
          >
            Clear Page
          </button>
        </div>
        <div className="cover-designer-row">
          <label className="cover-designer-field">
            <span>Page Label</span>
            <input type="text" value={page.label} onChange={(e) => patch('label', e.target.value)} />
          </label>
          <label className="cover-designer-field">
            <span>Page Layout Type</span>
            <select value={page.kind} onChange={(e) => applyKindPreset(e.target.value as CoverPageKind)}>
              <option value="FRONT_COVER">Front Cover</option>
              <option value="BACK_COVER">Back Cover</option>
              <option value="INSTRUCTIONS">Instructions Sheet</option>
              <option value="CUSTOM">Custom Page</option>
              <option value="BLANK">Blank / Notes</option>
            </select>
          </label>
        </div>

        <div className="cover-designer-checks">
          <label>
            <input type="checkbox" checked={page.showHeader} onChange={(e) => patch('showHeader', e.target.checked)} />
            Paper Header &amp; Series
          </label>
          <label>
            <input type="checkbox" checked={page.showQrCode} onChange={(e) => patch('showQrCode', e.target.checked)} />
            QR Code
          </label>
          <label>
            <input type="checkbox" checked={page.showWatermark} onChange={(e) => patch('showWatermark', e.target.checked)} />
            Watermark
          </label>
          <label>
            <input
              type="checkbox"
              checked={page.showCandidateBox}
              onChange={(e) => patch('showCandidateBox', e.target.checked)}
            />
            Candidate Box
          </label>
          <label>
            <input type="checkbox" checked={page.showOmrExample} onChange={(e) => patch('showOmrExample', e.target.checked)} />
            OMR Example
          </label>
        </div>

        {copyTargets.length > 0 && (
          <label className="cover-designer-field">
            <span>Copy Layout From Another Page</span>
            <select
              defaultValue=""
              onChange={(e) => {
                const hit = copyTargets.find((t) => t.key === e.target.value);
                if (hit) {
                  onCopyFrom({
                    ...hit.item,
                    id: page.id,
                    label: page.label,
                  });
                }
                e.target.value = '';
              }}
            >
              <option value="">Choose a page to copy…</option>
              {copyTargets.map((t) => (
                <option key={t.key} value={t.key}>
                  {t.label}
                </option>
              ))}
            </select>
          </label>
        )}
      </div>

      {page.kind === 'BLANK' && !page.showHeader && !page.showCandidateBox && !page.showOmrExample && (
        <div className="cover-designer-section">
          <div className="cover-designer-section__title">Blank / Rough-Work Center Label</div>
          <label className="cover-designer-field">
            <span>Optional Centered Text (leave empty for blank page)</span>
            <input
              type="text"
              placeholder="e.g. FOR ROUGH WORK ONLY"
              value={page.backgroundNote}
              onChange={(e) => patch('backgroundNote', e.target.value)}
            />
          </label>
        </div>
      )}

      {page.showHeader && (
        <div className="cover-designer-section">
          <div className="cover-designer-section__title">
            <span>Paper Header &amp; Series Badge (A / B / C / D)</span>
            <button
              type="button"
              className="cover-btn-small"
              onClick={() => setShowGuide((v) => !v)}
            >
              {showGuide ? 'Hide Guide' : 'Design Guide'}
            </button>
          </div>

          {showGuide && (
            <div className="cover-guide-box">
              <strong>Step-by-step guide (NP-807 reference layout):</strong>
              <ol>
                <li>Set <strong>Front = 2</strong> &amp; <strong>Back = 2</strong> (auto-saved in DB).</li>
                <li>Choose <strong>Front Cover 1</strong> and click <em>Apply NP-807 Layout</em> below to scaffold the cover structure.</li>
                <li>Under <strong>Paper Header Details (A, B, C, D…)</strong>, enter each detail line and reorder with <strong>↑ / ↓</strong> or drag-and-drop.</li>
                <li>Pick <strong>Series A / B / C / D</strong> to preview each booklet copy — tokens like <code>{'{{SERIES}}'}</code>, <code>{'{{PAPER_CODE}}'}</code>, and <code>{'{{SUBJECT}}'}</code> update automatically.</li>
                <li>Update <strong>Time / Marks / Invigilator</strong>, <strong>Candidate Fields</strong>, and bilingual <strong>Instructions</strong> (1–3 on Front 1; Rough Work on Front 2).</li>
              </ol>
              <button
                type="button"
                className="cover-btn-primary"
                onClick={() => onChange(makeNp807FrontPage(page.id, page.label, page))}
              >
                Apply NP-807 Front Cover Preset
              </button>
            </div>
          )}

          <div className="cover-series-pills">
            {ALL_SERIES.map((letter) => (
              <button
                key={letter}
                type="button"
                className={activeSeries === letter ? 'cover-series-pill cover-series-pill--active' : 'cover-series-pill'}
                onClick={() => onChangeSeries(letter)}
              >
                {letter}
              </button>
            ))}
          </div>
          <label className="cover-designer-field">
            <span>Series Box Label</span>
            <input type="text" value={page.seriesLabel} onChange={(e) => patch('seriesLabel', e.target.value)} />
          </label>
          <div className="cover-designer-row">
            <label className="cover-designer-field">
              <span>Booklet Number Label</span>
              <input type="text" value={page.bookletNumberLabel} onChange={(e) => patch('bookletNumberLabel', e.target.value)} />
            </label>
            <label className="cover-designer-field">
              <span>Booklet Number</span>
              <input type="text" value={page.bookletNumber} onChange={(e) => patch('bookletNumber', e.target.value)} />
            </label>
          </div>

          {(() => {
            const lines = page.headerLines ?? [];
            const updateLines = (next: HeaderLineItem[]) => {
              const firstCode = next.find((l) => l.label.toLowerCase().includes('code'))?.text ?? page.paperCode;
              onChange({
                ...page,
                headerLines: next,
                paperCode: firstCode || page.paperCode,
              });
            };
            const moveLine = (from: number, to: number) => {
              if (to < 0 || to >= lines.length || from === to) return;
              const copy = [...lines];
              const [moved] = copy.splice(from, 1);
              copy.splice(to, 0, moved);
              updateLines(copy);
            };
            const updateLine = (idx: number, p: Partial<HeaderLineItem>) => {
              updateLines(lines.map((l, i) => (i === idx ? { ...l, ...p } : l)));
            };
            const addLine = () => {
              const nextLetter = String.fromCharCode(65 + Math.min(25, lines.length));
              updateLines([
                ...lines,
                {
                  id: `hl-${Date.now()}`,
                  key: nextLetter,
                  label: `Detail ${nextLetter}`,
                  text: '',
                  fontSize: 13,
                  bold: true,
                  align: 'center',
                },
              ]);
            };
            const removeLine = (idx: number) => {
              updateLines(lines.filter((_, i) => i !== idx));
            };
            return (
              <div className="cover-header-lines-wrap">
                <div className="cover-designer-section__title" style={{ marginTop: 4 }}>
                  <span>Header Details Order (A / B / C / D…)</span>
                  <div style={{ display: 'flex', gap: 4 }}>
                    {lines.length === 0 && (
                      <button
                        type="button"
                        className="cover-btn-small"
                        onClick={() => updateLines(defaultHeaderLinesFromPage(page))}
                      >
                        Use A/B/C/D
                      </button>
                    )}
                    <button
                      type="button"
                      className="cover-btn-small"
                      onClick={() => updateLines(buildNp807HeaderLines(page.paperCode || 'B030602T'))}
                    >
                      NP-807 Preset
                    </button>
                    <button type="button" className="cover-btn-small" onClick={addLine}>
                      + Add
                    </button>
                  </div>
                </div>
                {lines.length === 0 ? (
                  <>
                    <div style={{ fontSize: '0.72rem', opacity: 0.72 }}>
                      Using default 4-field header below. Click <strong>Use A/B/C/D</strong> or <strong>NP-807 Preset</strong> to customize and reorder freely.
                    </div>
                    <label className="cover-designer-field">
                      <span>Paper Code</span>
                      <input type="text" value={page.paperCode} onChange={(e) => patch('paperCode', e.target.value)} />
                    </label>
                    <label className="cover-designer-field">
                      <span>Exam Title</span>
                      <input type="text" value={page.examTitle} onChange={(e) => patch('examTitle', e.target.value)} />
                    </label>
                    <label className="cover-designer-field">
                      <span>Course Title</span>
                      <input type="text" value={page.courseTitle} onChange={(e) => patch('courseTitle', e.target.value)} />
                    </label>
                    <label className="cover-designer-field">
                      <span>Subject / Subtitle</span>
                      <input type="text" value={page.subjectSubtitle} onChange={(e) => patch('subjectSubtitle', e.target.value)} />
                    </label>
                  </>
                ) : (
                  <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                    <div style={{ fontSize: '0.72rem', opacity: 0.72 }}>
                      Drag rows or use <strong>↑ / ↓</strong> to reorder A, B, C, D paper header details on the cover.
                    </div>
                    {lines.map((hl, idx) => (
                      <div
                        key={hl.id}
                        draggable
                        onDragStart={() => setDragHeaderIdx(idx)}
                        onDragOver={(e) => e.preventDefault()}
                        onDrop={() => {
                          if (dragHeaderIdx !== null) moveLine(dragHeaderIdx, idx);
                          setDragHeaderIdx(null);
                        }}
                        className="cover-item-card cover-header-line-card"
                      >
                        <div className="cover-item-card__head">
                          <div style={{ display: 'inline-flex', alignItems: 'center', gap: 5, flex: 1, minWidth: 0 }}>
                            <span className="cover-header-key-badge" title="Drag to reorder">
                              ⋮⋮ {hl.key || String.fromCharCode(65 + idx)}
                            </span>
                            <input
                              type="text"
                              value={hl.key}
                              maxLength={4}
                              placeholder="A"
                              onChange={(e) => updateLine(idx, { key: e.target.value })}
                              style={{ width: 34, padding: '2px 4px', border: '1px solid var(--border-color, #d0d5dd)', borderRadius: 4, fontSize: '0.74rem', fontWeight: 700, textAlign: 'center' }}
                            />
                            <input
                              type="text"
                              value={hl.label}
                              placeholder="Label"
                              onChange={(e) => updateLine(idx, { label: e.target.value })}
                              style={{ flex: 1, minWidth: 0, padding: '2px 5px', border: '1px solid var(--border-color, #d0d5dd)', borderRadius: 4, fontSize: '0.74rem' }}
                            />
                          </div>
                          <div style={{ display: 'inline-flex', gap: 2 }}>
                            <button
                              type="button"
                              className="cover-btn-small"
                              disabled={idx === 0}
                              title="Move up"
                              onClick={() => moveLine(idx, idx - 1)}
                            >
                              ↑
                            </button>
                            <button
                              type="button"
                              className="cover-btn-small"
                              disabled={idx === lines.length - 1}
                              title="Move down"
                              onClick={() => moveLine(idx, idx + 1)}
                            >
                              ↓
                            </button>
                            <button
                              type="button"
                              className="cover-btn-small cover-btn-small--danger"
                              title="Remove line"
                              onClick={() => removeLine(idx)}
                            >
                              ×
                            </button>
                          </div>
                        </div>
                        <input
                          type="text"
                          value={hl.text}
                          placeholder={`Enter text for ${hl.key || hl.label}… (supports {{PAPER_CODE}}, {{SUBJECT}}, {{SERIES}})`}
                          onChange={(e) => updateLine(idx, { text: e.target.value })}
                          style={{ width: '100%', boxSizing: 'border-box', padding: '4px 6px', border: '1px solid var(--border-color, #d0d5dd)', borderRadius: 4, fontSize: '0.82rem' }}
                        />
                        <div className="cover-designer-row" style={{ gridTemplateColumns: '1fr 1fr auto', alignItems: 'end' }}>
                          <label className="cover-designer-field">
                            <span>Size (pt)</span>
                            <input
                              type="number"
                              min={7}
                              max={28}
                              step={0.5}
                              value={hl.fontSize}
                              onChange={(e) => updateLine(idx, { fontSize: Number(e.target.value) || 12 })}
                            />
                          </label>
                          <label className="cover-designer-field">
                            <span>Align</span>
                            <select
                              value={hl.align}
                              onChange={(e) => updateLine(idx, { align: e.target.value as HeaderLineItem['align'] })}
                            >
                              <option value="center">Center</option>
                              <option value="left">Left</option>
                              <option value="right">Right</option>
                            </select>
                          </label>
                          <label style={{ display: 'inline-flex', alignItems: 'center', gap: 4, fontSize: '0.76rem', paddingBottom: 6 }}>
                            <input
                              type="checkbox"
                              checked={hl.bold}
                              onChange={(e) => updateLine(idx, { bold: e.target.checked })}
                            />
                            Bold
                          </label>
                        </div>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            );
          })()}
        </div>
      )}

      {page.showWatermark && !page.showHeader && (
        <div className="cover-designer-section">
          <div className="cover-designer-section__title">Watermark</div>
          <label className="cover-designer-field">
            <span>Booklet Watermark Number</span>
            <input type="text" value={page.bookletNumber} onChange={(e) => patch('bookletNumber', e.target.value)} />
          </label>
        </div>
      )}

      {page.showCandidateBox && (
        <>
          <div className="cover-designer-section">
            <div className="cover-designer-section__title">Time, Marks &amp; Invigilator</div>
            <div className="cover-designer-row">
              <label className="cover-designer-field">
                <span>Time (EN)</span>
                <input type="text" value={page.timeEn} onChange={(e) => patch('timeEn', e.target.value)} />
              </label>
              {bilingual && (
                <label className="cover-designer-field">
                  <span>Time (HI)</span>
                  <input type="text" value={page.timeHi} onChange={(e) => patch('timeHi', e.target.value)} />
                </label>
              )}
            </div>
            <div className="cover-designer-row">
              <label className="cover-designer-field">
                <span>Max Marks (EN)</span>
                <input type="text" value={page.maxMarksEn} onChange={(e) => patch('maxMarksEn', e.target.value)} />
              </label>
              {bilingual && (
                <label className="cover-designer-field">
                  <span>Max Marks (HI)</span>
                  <input type="text" value={page.maxMarksHi} onChange={(e) => patch('maxMarksHi', e.target.value)} />
                </label>
              )}
            </div>
            <div className="cover-designer-row">
              <label className="cover-designer-field">
                <span>Invigilator (EN)</span>
                <input
                  type="text"
                  value={page.invigilatorLabelEn}
                  onChange={(e) => patch('invigilatorLabelEn', e.target.value)}
                />
              </label>
              {bilingual && (
                <label className="cover-designer-field">
                  <span>Invigilator (HI)</span>
                  <input
                    type="text"
                    value={page.invigilatorLabelHi}
                    onChange={(e) => patch('invigilatorLabelHi', e.target.value)}
                  />
                </label>
              )}
            </div>
          </div>

          <div className="cover-designer-section">
            <div className="cover-designer-section__title">
              <span>Candidate Details Box</span>
              <button type="button" className="cover-btn-small" onClick={addCandidate}>
                + Add Field
              </button>
            </div>
            <div className="cover-designer-row">
              <label className="cover-designer-field">
                <span>Heading (EN)</span>
                <input
                  type="text"
                  value={page.candidateHeadingEn}
                  onChange={(e) => patch('candidateHeadingEn', e.target.value)}
                />
              </label>
              {bilingual && (
                <label className="cover-designer-field">
                  <span>Heading (HI)</span>
                  <input
                    type="text"
                    value={page.candidateHeadingHi}
                    onChange={(e) => patch('candidateHeadingHi', e.target.value)}
                  />
                </label>
              )}
            </div>
            {page.candidateFields.map((field, idx) => (
              <div key={field.id} className="cover-item-card">
                <div className="cover-item-card__head">
                  <span>Field {idx + 1}</span>
                  <button
                    type="button"
                    className="cover-btn-small cover-btn-small--danger"
                    onClick={() => removeCandidate(idx)}
                  >
                    Remove
                  </button>
                </div>
                <div className="cover-designer-row">
                  <label className="cover-designer-field">
                    <span>Label (EN)</span>
                    <input
                      type="text"
                      value={field.labelEn}
                      onChange={(e) => updateCandidate(idx, { labelEn: e.target.value })}
                    />
                  </label>
                  {bilingual && (
                    <label className="cover-designer-field">
                      <span>Label (HI)</span>
                      <input
                        type="text"
                        value={field.labelHi}
                        onChange={(e) => updateCandidate(idx, { labelHi: e.target.value })}
                      />
                    </label>
                  )}
                </div>
              </div>
            ))}
          </div>
        </>
      )}

      <div className="cover-designer-section">
        <div className="cover-designer-section__title">Instructions Header &amp; Footer</div>
        <div className="cover-designer-row">
          <label className="cover-designer-field">
            <span>Title (EN)</span>
            <input
              type="text"
              value={page.instructionsTitleEn}
              onChange={(e) => patch('instructionsTitleEn', e.target.value)}
            />
          </label>
          {bilingual && (
            <label className="cover-designer-field">
              <span>Title (HI)</span>
              <input
                type="text"
                value={page.instructionsTitleHi}
                onChange={(e) => patch('instructionsTitleHi', e.target.value)}
              />
            </label>
          )}
        </div>
        <div className="cover-designer-row">
          <label className="cover-designer-field">
            <span>Footer Note (EN)</span>
            <input type="text" value={page.footerNoteEn} onChange={(e) => patch('footerNoteEn', e.target.value)} />
          </label>
          {bilingual && (
            <label className="cover-designer-field">
              <span>Footer Note (HI)</span>
              <input type="text" value={page.footerNoteHi} onChange={(e) => patch('footerNoteHi', e.target.value)} />
            </label>
          )}
        </div>
      </div>

      {renderInstructionList(page.showOmrExample ? 'Instructions Before OMR Example' : 'Instructions', 'instructionsBeforeExample')}

      {page.showOmrExample && (
        <div className="cover-designer-section">
          <div className="cover-designer-section__title">OMR Bubble Example Text</div>
          <div className="cover-designer-row">
            <label className="cover-designer-field">
              <span>Example Title (EN)</span>
              <input type="text" value={page.omrExampleTitleEn} onChange={(e) => patch('omrExampleTitleEn', e.target.value)} />
            </label>
            {bilingual && (
              <label className="cover-designer-field">
                <span>Example Title (HI)</span>
                <input
                  type="text"
                  value={page.omrExampleTitleHi}
                  onChange={(e) => patch('omrExampleTitleHi', e.target.value)}
                />
              </label>
            )}
          </div>
          <label className="cover-designer-field">
            <span>Warning Note (EN)</span>
            <textarea value={page.omrExampleNoteEn} onChange={(e) => patch('omrExampleNoteEn', e.target.value)} />
          </label>
          {bilingual && (
            <label className="cover-designer-field">
              <span>Warning Note (HI)</span>
              <textarea value={page.omrExampleNoteHi} onChange={(e) => patch('omrExampleNoteHi', e.target.value)} />
            </label>
          )}
        </div>
      )}

      {(page.showOmrExample || page.instructionsAfterExample.length > 0) &&
        renderInstructionList('Instructions After OMR Example', 'instructionsAfterExample')}

      <div className="cover-designer-section">
        <div className="cover-designer-section__title">
          <span>Custom Text Areas</span>
          <button type="button" className="cover-btn-small" onClick={addBlock}>
            + Add Text Area
          </button>
        </div>
        {page.customBlocks.length === 0 && (
          <div style={{ fontSize: '0.78rem', opacity: 0.6 }}>No extra text areas on this page yet.</div>
        )}
        {page.customBlocks.map((block, idx) => (
          <div key={block.id} className="cover-item-card">
            <div className="cover-item-card__head">
              <input
                type="text"
                value={block.label}
                onChange={(e) => updateBlock(idx, { label: e.target.value })}
                style={{ flex: 1, padding: '2px 6px', border: '1px solid var(--border-color, #d0d5dd)', borderRadius: 4 }}
              />
              <button type="button" className="cover-btn-small cover-btn-small--danger" onClick={() => removeBlock(idx)}>
                Remove
              </button>
            </div>
            <label className="cover-designer-field">
              <span>Text</span>
              <textarea value={block.text} onChange={(e) => updateBlock(idx, { text: e.target.value })} />
            </label>
            <div className="cover-designer-row">
              <label className="cover-designer-field">
                <span>Align</span>
                <select
                  value={block.align}
                  onChange={(e) => updateBlock(idx, { align: e.target.value as CustomTextBlock['align'] })}
                >
                  <option value="left">Left</option>
                  <option value="center">Center</option>
                  <option value="right">Right</option>
                </select>
              </label>
              <label className="cover-designer-field">
                <span>Font size (pt)</span>
                <input
                  type="number"
                  min={7}
                  max={28}
                  value={block.fontSize}
                  onChange={(e) => updateBlock(idx, { fontSize: Number(e.target.value) || 10 })}
                />
              </label>
            </div>
            <div className="cover-designer-checks">
              <label>
                <input type="checkbox" checked={block.bold} onChange={(e) => updateBlock(idx, { bold: e.target.checked })} />
                Bold text
              </label>
            </div>
          </div>
        ))}
      </div>
    </>
  );
}
