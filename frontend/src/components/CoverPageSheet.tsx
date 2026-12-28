import type { BookletSeries, CoverPageItem, CustomTextBlock, InstructionItem } from '../api/coverPages';
import '../components/CoverPageDesigner.css';

const ALL_LETTERS: BookletSeries[] = ['A', 'B', 'C', 'D'];
const OMR_SAMPLE_FILLED = [1, 2, 1]; // Q1->B, Q2->C, Q3->B

function QrSvg({ size }: { size: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 26 26" aria-label="QR Code Placeholder">
      <rect x="0.5" y="0.5" width="25" height="25" fill="#fff" stroke="#111" strokeWidth="1" />
      <rect x="2" y="2" width="7" height="7" fill="none" stroke="#111" strokeWidth="1.5" />
      <rect x="4" y="4" width="3" height="3" fill="#111" />
      <rect x="17" y="2" width="7" height="7" fill="none" stroke="#111" strokeWidth="1.5" />
      <rect x="19" y="4" width="3" height="3" fill="#111" />
      <rect x="2" y="17" width="7" height="7" fill="none" stroke="#111" strokeWidth="1.5" />
      <rect x="4" y="19" width="3" height="3" fill="#111" />
      <rect x="11" y="3" width="2" height="2" fill="#111" />
      <rect x="13" y="6" width="2" height="2" fill="#111" />
      <rect x="11" y="10" width="2" height="2" fill="#111" />
      <rect x="14" y="11" width="2" height="2" fill="#111" />
      <rect x="19" y="11" width="2" height="2" fill="#111" />
      <rect x="4" y="12" width="2" height="2" fill="#111" />
      <rect x="8" y="12" width="2" height="2" fill="#111" />
      <rect x="12" y="15" width="2" height="2" fill="#111" />
      <rect x="16" y="15" width="2" height="2" fill="#111" />
      <rect x="21" y="15" width="2" height="2" fill="#111" />
      <rect x="11" y="19" width="2" height="2" fill="#111" />
      <rect x="15" y="19" width="2" height="2" fill="#111" />
      <rect x="18" y="21" width="2" height="2" fill="#111" />
      <rect x="22" y="20" width="2" height="2" fill="#111" />
    </svg>
  );
}

function OmrBlock({ title, subLabel, prefix, scale }: { title: string; subLabel: string; prefix: string; scale: number }) {
  return (
    <div className="booklet-omr-box" style={{ margin: `${5 * scale}px 0 ${6 * scale}px` }}>
      {title && (
        <div className="booklet-omr-title" style={{ fontSize: `${11 * scale}px` }}>
          {title}
        </div>
      )}
      <div className="booklet-omr-sub" style={{ fontSize: `${10 * scale}px` }}>
        {subLabel}
      </div>
      {[0, 1, 2].map((row) => (
        <div key={row} className="booklet-omr-row" style={{ fontSize: `${10 * scale}px`, marginBottom: `${4 * scale}px` }}>
          <span>
            {prefix}
            {row + 1}
          </span>
          {ALL_LETTERS.map((letter, col) => (
            <span
              key={letter}
              className={col === OMR_SAMPLE_FILLED[row] ? 'booklet-omr-bubble booklet-omr-bubble--filled' : 'booklet-omr-bubble'}
              style={{ width: `${19 * scale}px`, height: `${19 * scale}px`, fontSize: `${9.5 * scale}px` }}
            >
              {letter}
            </span>
          ))}
        </div>
      ))}
    </div>
  );
}

function InstructionsCols({
  titleEn,
  titleHi,
  items,
  bilingual,
  scale,
}: {
  titleEn: string;
  titleHi: string;
  items: InstructionItem[];
  bilingual: boolean;
  scale: number;
}) {
  if (!titleEn && !titleHi && items.length === 0) return null;
  return (
    <div className={bilingual ? 'booklet-inst-grid' : 'booklet-inst-grid booklet-inst-grid--single'}>
      <div>
        {titleEn && (
          <div className="booklet-inst-title" style={{ fontSize: `${11.5 * scale}px`, marginBottom: `${5 * scale}px` }}>
            {titleEn}
          </div>
        )}
        {items.map((item, idx) => (
          <div
            key={idx}
            className="booklet-inst-item"
            style={{ fontSize: `${11 * scale}px`, marginBottom: `${6 * scale}px`, lineHeight: 1.35 }}
          >
            <span>{item.number ? `${item.number}.` : ''}</span>
            <span>{item.en}</span>
          </div>
        ))}
      </div>
      {bilingual && (
        <div>
          {titleHi && (
            <div className="booklet-inst-title" style={{ fontSize: `${11.5 * scale}px`, marginBottom: `${5 * scale}px` }}>
              {titleHi}
            </div>
          )}
          {items.map((item, idx) => (
            <div
              key={idx}
              className="booklet-inst-item"
              style={{ fontSize: `${11 * scale}px`, marginBottom: `${6 * scale}px`, lineHeight: 1.35 }}
            >
              <span>{item.number ? `${item.number}.` : ''}</span>
              <span>{item.hi}</span>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

function CustomBlocks({ blocks, scale }: { blocks: CustomTextBlock[]; scale: number }) {
  if (!blocks.length) return null;
  return (
    <>
      {blocks.map((block) =>
        block.text.trim() ? (
          <div
            key={block.id}
            className="booklet-custom-block"
            style={{
              textAlign: block.align,
              fontSize: `${(block.fontSize || 11) * scale}px`,
              fontWeight: block.bold ? 700 : 400,
              margin: `${5 * scale}px 0`,
            }}
          >
            {block.text}
          </div>
        ) : null,
      )}
    </>
  );
}

export interface CoverPageSheetProps {
  item: CoverPageItem;
  bilingual: boolean;
  series: BookletSeries;
  scale?: number;
  badgeText?: string;
  selectedElementId?: string | null;
  onSelectElement?: (elementId: string) => void;
  onUpdateElementText?: (elementId: string, nextText: string) => void;
}

/** Unified, independent A4 cover page renderer matching IdmlCoverPageBuilder 1:1 (plus Exact PDF/IDML Layout Mode). */
export default function CoverPageSheet({
  item,
  bilingual,
  series,
  scale = 1,
  badgeText,
  selectedElementId,
  onSelectElement,
  onUpdateElementText,
}: CoverPageSheetProps) {
  const isExact =
    item.kind === 'EXACT_LAYOUT' ||
    Boolean(item.backgroundImageDataUrl) ||
    Boolean(item.layoutElements && item.layoutElements.length > 0);

  if (isExact) {
    const elements = item.layoutElements ?? [];
    const interactive = Boolean(onSelectElement || onUpdateElementText);
    return (
      <div className="booklet-page booklet-page--exact">
        {badgeText && <span className="booklet-page__badge">{badgeText}</span>}
        {item.backgroundImageDataUrl && (
          <img
            src={item.backgroundImageDataUrl}
            alt=""
            className="booklet-exact-bg"
            draggable={false}
          />
        )}
        {elements.map((el) => {
          const pw = el.pageWidth > 0 ? el.pageWidth : 595.28;
          const ph = el.pageHeight > 0 ? el.pageHeight : 841.89;
          const leftPct = (el.x / pw) * 100;
          const topPct = (el.y / ph) * 100;
          const widthPct = Math.max(4, (el.w / pw) * 100);
          const fontPx = Math.max(7, (el.fontSize || 10) * (595 / pw) * scale);
          const isSelected = Boolean(selectedElementId && selectedElementId === el.id);
          const hasDevanagari = /[\u0900-\u097F]/.test(el.text);
          return (
            <div
              key={el.id}
              className={`booklet-exact-el${isSelected ? ' booklet-exact-el--selected' : ''}${interactive ? ' booklet-exact-el--interactive' : ''}`}
              style={{
                left: `${leftPct}%`,
                top: `${topPct}%`,
                minWidth: `${widthPct}%`,
                maxWidth: `${Math.max(widthPct, 100 - leftPct)}%`,
                fontSize: `${fontPx}px`,
                fontWeight: el.bold ? 700 : 400,
                fontStyle: el.italic ? 'italic' : 'normal',
                textAlign: el.align || 'left',
                color: el.color || '#111111',
                fontFamily: hasDevanagari
                  ? "'Noto Sans Devanagari', 'Mangal', 'Nirmala UI', serif"
                  : "'Times New Roman', Georgia, serif",
              }}
              title={interactive ? 'Click to edit text' : undefined}
              onClick={(e) => {
                if (!interactive) return;
                e.stopPropagation();
                onSelectElement?.(el.id);
              }}
            >
              {isSelected && onUpdateElementText ? (
                <textarea
                  className="booklet-exact-el__input"
                  value={el.text}
                  autoFocus
                  rows={Math.max(1, el.text.split('\n').length)}
                  style={{
                    fontSize: 'inherit',
                    fontWeight: 'inherit',
                    fontStyle: 'inherit',
                    textAlign: 'inherit',
                    color: 'inherit',
                    fontFamily: 'inherit',
                  }}
                  onClick={(e) => e.stopPropagation()}
                  onChange={(e) => onUpdateElementText(el.id, e.target.value)}
                />
              ) : (
                <span>{el.text}</span>
              )}
            </div>
          );
        })}
      </div>
    );
  }

  const hasAnyContent =
    item.showQrCode ||
    item.showHeader ||
    item.showCandidateBox ||
    item.showOmrExample ||
    Boolean(item.instructionsTitleEn?.trim()) ||
    Boolean(bilingual && item.instructionsTitleHi?.trim()) ||
    item.instructionsBeforeExample.length > 0 ||
    item.instructionsAfterExample.length > 0 ||
    item.customBlocks.some((b) => b.text.trim()) ||
    Boolean(item.footerNoteEn?.trim()) ||
    Boolean(bilingual && item.footerNoteHi?.trim());

  const showTopRow = item.showQrCode || (item.showHeader && (item.bookletNumberLabel || item.bookletNumber));

  return (
    <div className="booklet-page">
      {badgeText && <span className="booklet-page__badge">{badgeText}</span>}
      {item.showWatermark && item.bookletNumber && <div className="booklet-watermark">{item.bookletNumber}</div>}

      {!hasAnyContent && (
        <div
          style={{
            flex: 1,
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            color: item.backgroundNote ? '#334155' : '#94a3b8',
            fontFamily: item.backgroundNote ? "'Times New Roman', Georgia, serif" : 'system-ui, sans-serif',
          }}
        >
          {item.backgroundNote ? (
            <strong style={{ fontSize: 18, letterSpacing: '0.04em' }}>{item.backgroundNote}</strong>
          ) : (
            <span style={{ fontSize: 12, opacity: 0.6 }}>(Blank cover page — click to customize)</span>
          )}
        </div>
      )}

      {hasAnyContent && (
        <>
          {showTopRow && (
            <div className="booklet-top-row" style={{ minHeight: `${(item.showQrCode ? 58 : 30) * scale}px` }}>
              {item.showQrCode ? (
                <div className="booklet-qr">
                  <QrSvg size={Math.round(52 * scale)} />
                </div>
              ) : (
                <div />
              )}
              {item.showHeader && (item.bookletNumberLabel || item.bookletNumber) && (
                <div className="booklet-no-box">
                  {item.bookletNumberLabel && (
                    <div className="booklet-no-box__label" style={{ fontSize: `${10 * scale}px` }}>
                      {item.bookletNumberLabel}
                    </div>
                  )}
                  {item.bookletNumber && (
                    <div className="booklet-no-box__value" style={{ fontSize: `${17 * scale}px` }}>
                      {item.bookletNumber}
                    </div>
                  )}
                </div>
              )}
            </div>
          )}

          {item.showHeader && (
            <>
              <div className="booklet-header-grid" style={{ marginTop: `${6 * scale}px` }}>
                <div className="booklet-series-box" style={{ minHeight: `${68 * scale}px` }}>
                  <div className="booklet-series-box__label" style={{ fontSize: `${9 * scale}px` }}>
                    {item.seriesLabel || 'Question Booklet Series'}
                  </div>
                  <div className="booklet-series-box__letter" style={{ fontSize: `${34 * scale}px` }}>
                    {series}
                  </div>
                </div>
                <div className="booklet-title-block">
                  {item.headerLines && item.headerLines.length > 0 ? (
                    item.headerLines.map((hl) =>
                      hl.text.trim() ? (
                        <div
                          key={hl.id}
                          style={{
                            fontSize: `${(hl.fontSize || 13) * scale}px`,
                            fontWeight: hl.bold ? 700 : 400,
                            textAlign: hl.align || 'center',
                            marginBottom: `${2 * scale}px`,
                            fontFamily: /[\u0900-\u097F]/.test(hl.text)
                              ? "'Noto Sans Devanagari', 'Mangal', 'Nirmala UI', serif"
                              : undefined,
                          }}
                        >
                          {hl.text}
                        </div>
                      ) : null,
                    )
                  ) : (
                    <>
                      {item.paperCode && (
                        <div className="booklet-paper-code" style={{ fontSize: `${16 * scale}px` }}>
                          {item.paperCode}
                        </div>
                      )}
                      {item.examTitle && (
                        <div className="booklet-exam-title" style={{ fontSize: `${17 * scale}px` }}>
                          {item.examTitle}
                        </div>
                      )}
                      {item.courseTitle && (
                        <div className="booklet-course-title" style={{ fontSize: `${14 * scale}px` }}>
                          {item.courseTitle}
                        </div>
                      )}
                      {item.subjectSubtitle && (
                        <div className="booklet-subject" style={{ fontSize: `${14 * scale}px` }}>
                          {item.subjectSubtitle}
                        </div>
                      )}
                    </>
                  )}
                </div>
              </div>
              <hr className="booklet-rule" style={{ margin: `${9 * scale}px 0` }} />
            </>
          )}

          {item.showCandidateBox && (
            <>
              {(item.candidateHeadingEn || (bilingual && item.candidateHeadingHi)) && (
                <div className="booklet-cand-heading" style={{ fontSize: `${11.5 * scale}px`, marginBottom: `${7 * scale}px` }}>
                  {item.candidateHeadingEn}
                  {bilingual && item.candidateHeadingHi ? ` / ${item.candidateHeadingHi}` : ''}
                </div>
              )}
              <div className="booklet-cand-layout">
                <div className="booklet-cand-fields" style={{ gap: `${10 * scale}px` }}>
                  {item.candidateFields.map((field) => (
                    <div key={field.id} className="booklet-cand-row">
                      <div className="booklet-cand-label" style={{ fontSize: `${10.5 * scale}px` }}>
                        <strong>{field.labelEn}</strong>
                        {bilingual && field.labelHi && <span>{field.labelHi}</span>}
                      </div>
                      <div className="booklet-cand-line" style={{ minHeight: `${16 * scale}px` }} />
                    </div>
                  ))}
                </div>
                <div className="booklet-meta-col">
                  <div>
                    {(item.timeEn || (bilingual && item.timeHi)) && (
                      <div className="booklet-meta-item" style={{ fontSize: `${11.5 * scale}px`, marginBottom: `${12 * scale}px` }}>
                        {item.timeEn && <strong>{item.timeEn}</strong>}
                        {bilingual && item.timeHi && <span>{item.timeHi}</span>}
                      </div>
                    )}
                    {(item.maxMarksEn || (bilingual && item.maxMarksHi)) && (
                      <div className="booklet-meta-item" style={{ fontSize: `${11.5 * scale}px`, marginBottom: `${12 * scale}px` }}>
                        {item.maxMarksEn && <strong>{item.maxMarksEn}</strong>}
                        {bilingual && item.maxMarksHi && <span>{item.maxMarksHi}</span>}
                      </div>
                    )}
                  </div>
                  {(item.invigilatorLabelEn || (bilingual && item.invigilatorLabelHi)) && (
                    <div className="booklet-signature" style={{ paddingTop: `${16 * scale}px` }}>
                      <div className="booklet-signature__line" style={{ fontSize: `${10.5 * scale}px` }}>
                        {item.invigilatorLabelEn}
                        {bilingual && item.invigilatorLabelHi && (
                          <span className="booklet-signature__hi">{item.invigilatorLabelHi}</span>
                        )}
                      </div>
                    </div>
                  )}
                </div>
              </div>
              <hr className="booklet-rule" style={{ margin: `${9 * scale}px 0` }} />
            </>
          )}

          <InstructionsCols
            titleEn={item.instructionsTitleEn}
            titleHi={item.instructionsTitleHi}
            items={item.instructionsBeforeExample}
            bilingual={bilingual}
            scale={scale}
          />

          {item.showOmrExample && (
            <>
              <div className={bilingual ? 'booklet-inst-grid' : 'booklet-inst-grid booklet-inst-grid--single'}>
                <OmrBlock title={item.omrExampleTitleEn} subLabel="Question :" prefix="Q." scale={scale} />
                {bilingual && (
                  <OmrBlock title={item.omrExampleTitleHi} subLabel="प्रश्न :" prefix="प्रश्न " scale={scale} />
                )}
              </div>
              {(item.omrExampleNoteEn || (bilingual && item.omrExampleNoteHi)) && (
                <div
                  className={bilingual ? 'booklet-inst-grid booklet-omr-note' : 'booklet-omr-note'}
                  style={{ fontSize: `${10.5 * scale}px`, margin: `${4 * scale}px 0 ${7 * scale}px` }}
                >
                  <div>{item.omrExampleNoteEn}</div>
                  {bilingual && <div>{item.omrExampleNoteHi}</div>}
                </div>
              )}
            </>
          )}

          <InstructionsCols
            titleEn=""
            titleHi=""
            items={item.instructionsAfterExample}
            bilingual={bilingual}
            scale={scale}
          />

          <CustomBlocks blocks={item.customBlocks} scale={scale} />

          {(item.footerNoteEn || (bilingual && item.footerNoteHi)) && (
            <div
              className={bilingual ? 'booklet-inst-grid booklet-footer-note' : 'booklet-footer-note'}
              style={{ fontSize: `${11 * scale}px`, paddingTop: `${12 * scale}px` }}
            >
              <div>{item.footerNoteEn}</div>
              {bilingual && <div>{item.footerNoteHi}</div>}
            </div>
          )}
        </>
      )}
    </div>
  );
}
