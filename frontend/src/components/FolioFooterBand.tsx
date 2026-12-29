import type { BookletSeries } from '../api/coverPages';
import {
  getFolioFontStack,
  resolveBookletPageFolio,
  type BookletPageMeta,
  type FolioConfig,
  type FolioElementKey,
  type FolioHorizontalAlign,
  type FolioZone,
  type ResolvedFolioItem,
} from '../utils/folioConfig';

export const A4_PAGE_W = 595.28;
export const A4_PAGE_H = 841.89;
export const A4_MARGIN_LR = 56.69;
export const A4_MARGIN_TB = 85.04;
export const A4_TEXT_BOTTOM_Y = A4_PAGE_H - A4_MARGIN_TB; // 756.85 pt from top edge

const ZONE_ORDER: FolioZone[] = ['bottom-left', 'bottom-center', 'bottom-right'];

function alignToJustify(align: FolioHorizontalAlign): 'flex-start' | 'center' | 'flex-end' {
  if (align === 'left') return 'flex-start';
  if (align === 'right') return 'flex-end';
  return 'center';
}

function zoneDefaultAlign(zone: FolioZone): FolioHorizontalAlign {
  if (zone === 'bottom-left') return 'left';
  if (zone === 'bottom-right') return 'right';
  return 'center';
}

interface FolioFooterBandProps {
  config: FolioConfig;
  pageMeta: BookletPageMeta;
  series?: BookletSeries;
  marginXPt?: number;
  showGuides?: boolean;
  selectedElement?: FolioElementKey | null;
  onSelectElement?: (key: FolioElementKey, pageType: 'odd' | 'even') => void;
  interactive?: boolean;
}

/**
 * Renders the page footer/folio positioned at `config.styling.offsetBelowTextPt`
 * (default: 50 pt) below the A4 text area bottom edge (`A4_TEXT_BOTTOM_Y`).
 * Uses a 3-column zero-overlap grid (Left / Centre / Right).
 */
export default function FolioFooterBand({
  config,
  pageMeta,
  series = config.masterSeries,
  marginXPt = A4_MARGIN_LR,
  showGuides = false,
  selectedElement = null,
  onSelectElement,
  interactive = false,
}: FolioFooterBandProps) {
  const resolved = resolveBookletPageFolio(config, pageMeta, series);
  const { styling } = config;
  const pageType: 'odd' | 'even' = resolved.isOdd ? 'odd' : 'even';
  const fontFamily = getFolioFontStack(styling.fontFamily);
  const hasAnyItem =
    resolved.zones['bottom-left'].length > 0 ||
    resolved.zones['bottom-center'].length > 0 ||
    resolved.zones['bottom-right'].length > 0;

  if (!hasAnyItem && !showGuides) {
    return null;
  }

  // Clamp offset below text area so footer never falls off the physical A4 page
  const rawOffset = Number.isFinite(styling.offsetBelowTextPt) ? styling.offsetBelowTextPt : 50;
  const maxOffset = Math.max(0, A4_MARGIN_TB - styling.fontSizePt - 8);
  const clampedOffset = Math.max(0, Math.min(maxOffset, rawOffset));
  const topPt = A4_TEXT_BOTTOM_Y + clampedOffset;
  const gapPt = Math.max(2, Math.min(24, styling.elementGapPt));
  const isStacked = styling.stackMode === 'stacked';

  return (
    <>
      {/* Optional visual dimension guide showing exact pt offset below text area */}
      {showGuides && clampedOffset >= 6 && (
        <div
          aria-hidden="true"
          style={{
            position: 'absolute',
            left: `${marginXPt + 12}pt`,
            top: `${A4_TEXT_BOTTOM_Y}pt`,
            height: `${clampedOffset}pt`,
            borderLeft: '0.75pt dashed rgba(192, 38, 211, 0.75)',
            pointerEvents: 'none',
            display: 'flex',
            alignItems: 'center',
          }}
        >
          <span
            style={{
              marginLeft: '4pt',
              fontSize: '6pt',
              fontFamily: 'system-ui, sans-serif',
              fontWeight: 700,
              color: '#a21caf',
              background: '#fdf4ff',
              border: '0.5pt solid #e879f9',
              borderRadius: '2pt',
              padding: '0.5pt 3pt',
              whiteSpace: 'nowrap',
            }}
          >
            +{Math.round(rawOffset)} pt below text
          </span>
        </div>
      )}

      <div
        className={`folio-band${showGuides ? ' folio-band--guides' : ''}`}
        style={{
          position: 'absolute',
          left: `${marginXPt}pt`,
          right: `${marginXPt}pt`,
          top: `${topPt}pt`,
          fontFamily,
          fontSize: `${styling.fontSizePt}pt`,
          lineHeight: 1.25,
          color: styling.mutedColor ? '#475467' : '#111827',
          borderTop: styling.dividerLine
            ? '0.75pt solid #94a3b8'
            : showGuides
              ? '0.6pt dashed rgba(59, 130, 246, 0.55)'
              : 'none',
          paddingTop: styling.dividerLine || showGuides ? '4pt' : '0',
          display: 'grid',
          gridTemplateColumns: 'minmax(0, 1.8fr) minmax(0, 0.9fr) minmax(0, 0.9fr)',
          columnGap: '8pt',
          alignItems: isStacked ? 'start' : 'baseline',
          boxSizing: 'border-box',
          pointerEvents: interactive ? 'auto' : 'none',
        }}
        data-folio-page={resolved.physicalPage}
        data-folio-display-page={resolved.displayPageNumber ?? ''}
        data-folio-series={series}
      >
        {ZONE_ORDER.map((zone) => {
          const items: ResolvedFolioItem[] = resolved.zones[zone];
          const effectiveAlign = items[0]?.align ?? zoneDefaultAlign(zone);

          return (
            <div
              key={zone}
              data-folio-zone={zone}
              style={{
                minWidth: 0,
                minHeight: showGuides ? '14pt' : undefined,
                display: 'flex',
                flexDirection: isStacked ? 'column' : 'row',
                flexWrap: isStacked ? 'nowrap' : 'wrap',
                justifyContent: isStacked ? 'flex-start' : alignToJustify(effectiveAlign),
                alignItems: isStacked ? alignToJustify(effectiveAlign) : 'baseline',
                textAlign: effectiveAlign,
                gap: isStacked ? `${Math.max(1.5, gapPt / 3)}pt` : `${gapPt}pt`,
                padding: showGuides ? '1pt 2pt' : 0,
                border: showGuides ? '0.5pt dashed rgba(59, 130, 246, 0.5)' : 'none',
                borderRadius: showGuides ? '2pt' : 0,
                background: showGuides ? 'rgba(59, 130, 246, 0.03)' : 'transparent',
                boxSizing: 'border-box',
              }}
            >
              {items.map((item, idx) => {
                const isSelected = interactive && selectedElement === item.key;
                const showSeparator = !isStacked && idx > 0 && styling.separator.length > 0;
                const isBold =
                  item.key === 'pageNumber' ||
                  item.key === 'pto' ||
                  (item.key === 'folio' && styling.boldFolio);
                return (
                  <span
                    key={item.key}
                    style={{
                      display: 'inline-flex',
                      alignItems: 'baseline',
                      gap: showSeparator ? `${Math.max(2, gapPt / 2)}pt` : 0,
                      maxWidth: '100%',
                      width: isStacked ? '100%' : undefined,
                      justifyContent: isStacked ? alignToJustify(item.align) : undefined,
                      textAlign: item.align,
                      overflowWrap: 'anywhere',
                    }}
                  >
                    {showSeparator && (
                      <span aria-hidden="true" style={{ color: '#94a3b8', userSelect: 'none', flexShrink: 0 }}>
                        {styling.separator.trim()}
                      </span>
                    )}
                    <span
                      role={interactive ? 'button' : undefined}
                      tabIndex={interactive ? 0 : undefined}
                      title={interactive ? `${item.label} — click to configure` : undefined}
                      onClick={
                        interactive && onSelectElement
                          ? (e) => {
                              e.stopPropagation();
                              onSelectElement(item.key, pageType);
                            }
                          : undefined
                      }
                      onKeyDown={
                        interactive && onSelectElement
                          ? (e) => {
                              if (e.key === 'Enter' || e.key === ' ') {
                                e.preventDefault();
                                onSelectElement(item.key, pageType);
                              }
                            }
                          : undefined
                      }
                      style={{
                        fontWeight: isBold ? 700 : 400,
                        fontStyle: item.key === 'pto' ? 'italic' : 'normal',
                        letterSpacing: item.key === 'folio' ? '0.01em' : undefined,
                        cursor: interactive ? 'pointer' : 'default',
                        borderRadius: interactive ? '2pt' : 0,
                        padding: interactive ? '0 2pt' : 0,
                        outline: isSelected ? '1.2pt solid #0f766e' : 'none',
                        background: isSelected ? 'rgba(15, 118, 110, 0.12)' : 'transparent',
                        whiteSpace: item.key === 'pageNumber' || item.key === 'pto' ? 'nowrap' : undefined,
                        overflowWrap: 'anywhere',
                      }}
                    >
                      {item.text}
                    </span>
                  </span>
                );
              })}
            </div>
          );
        })}
      </div>
    </>
  );
}
