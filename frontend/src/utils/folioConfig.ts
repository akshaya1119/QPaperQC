import type { BookletSeries } from '../api/coverPages';

export type FolioHorizontalAlign = 'left' | 'center' | 'right';

export type FolioZone = 'bottom-left' | 'bottom-center' | 'bottom-right';

export type FolioElementKey = 'folio' | 'pageNumber' | 'pto' | 'footerText';

export type FolioPageNumberFormat = 'bracket' | 'numeric' | 'page-prefix' | 'of-total' | 'dash';

export type FolioFontFamily = 'sans' | 'serif' | 'mono';

export type FolioStackMode = 'inline' | 'stacked';

export type BookletPageRole = 'front-cover' | 'front-blank' | 'content' | 'rough-work' | 'back-cover';

export interface FolioElementPlacement {
  visible: boolean;
  zone: FolioZone;
  align: FolioHorizontalAlign;
}

export interface FolioPageLayout {
  footerText: string;
  elements: Record<FolioElementKey, FolioElementPlacement>;
}

export interface FolioVariables {
  subject: string;
  semester: string;
  subjectCode: string;
  series: string;
  year: string;
  catchNumber: string;
}

export interface FolioVariableSelection {
  subject: boolean;
  semester: boolean;
  subjectCode: boolean;
  series: boolean;
  year: boolean;
  catchNumber: boolean;
}

export interface FolioCoverSettings {
  /** Whether front cover pages count toward total booklet pages. */
  includeFrontInCount: boolean;
  /** Whether folio / footer text appears on front cover pages (Yes / No). */
  showFolioOnFront: boolean;
  /** Whether page number appears on front cover pages (Yes / No). */
  showPageNumberOnFront: boolean;
  /** Whether back cover pages count toward total booklet pages. */
  includeBackInCount: boolean;
  /** Whether folio / footer text appears on back cover pages (Yes / No). */
  showFolioOnBack: boolean;
  /** Whether page number appears on back cover pages (Yes / No). */
  showPageNumberOnBack: boolean;
  /** Physical booklet page (1-based) where folio begins. 0 = auto (first page after front covers). */
  startFolioFromPage: number;
  /** Printed page number assigned to the first folio page (e.g. 1 or 2). */
  startPageNumberCount: number;
  /** Whether to show folio on blank / rough-work pages. */
  showOnRoughWork: boolean;
}

export interface FolioSeriesOverride {
  footerText?: string;
  variables?: Partial<FolioVariables>;
  pto?: Partial<FolioConfig['pto']>;
}

export interface FolioConfig {
  masterSeries: BookletSeries;
  availableSeries: BookletSeries[];
  sameForOddAndEven: boolean;
  /** Variable values used to build the folio string (auto-filled from selected document). */
  variables: FolioVariables;
  /** Which variables are included inside the folio string. */
  variableSelection: FolioVariableSelection;
  /** Separator placed between Subject & Semester (default "-"). */
  subjectSemesterSeparator: string;
  /** Separator placed between subsequent folio segments (default "\\"). */
  segmentSeparator: string;
  /** Optional custom folio template. If non-empty, overrides the auto-built formula. */
  customFolioTemplate: string;
  /** Global toggle for the assembled folio string (e.g. Physics-II\13\A\2026). */
  folioEnabled: boolean;
  /** Optional custom free-text footer message (separate from structured folio). */
  footerText: string;
  footerTextEnabled: boolean;
  pageNumber: {
    enabled: boolean;
    format: FolioPageNumberFormat;
    prefix: string;
  };
  pto: {
    enabled: boolean;
    oddEnabled: boolean;
    evenEnabled: boolean;
    text: string;
    hideOnLastPage: boolean;
  };
  covers: FolioCoverSettings;
  styling: {
    /** Vertical offset below the bottom edge of the text area, in pt. Defaults to 50 pt. */
    offsetBelowTextPt: number;
    fontSizePt: number;
    fontFamily: FolioFontFamily;
    boldFolio: boolean;
    dividerLine: boolean;
    elementGapPt: number;
    stackMode: FolioStackMode;
    separator: string;
    mutedColor: boolean;
  };
  oddLayout: FolioPageLayout;
  evenLayout: FolioPageLayout;
  /** Fallback page count for preview when no document is loaded. */
  previewTotalPages: number;
  /** Per-series overrides (cleared/unified on "Apply to All Series"). */
  seriesOverrides: Partial<Record<BookletSeries, FolioSeriesOverride>>;
  /** Optional manual per-physical-page PTO overrides. */
  pagePtoOverrides: Record<number, boolean>;
}

export interface FolioPreset {
  id: string;
  name: string;
  description?: string;
  config: FolioConfig;
  createdAt: string;
  updatedAt: string;
}

export interface AppliedDocumentFolio {
  transactionId: string;
  manuscriptName?: string;
  config: FolioConfig;
  appliedScope: 'document' | 'all-series' | 'all-pages';
  presetId?: string;
  presetName?: string;
  appliedAt: string;
}

export interface ResolvedFolioItem {
  key: FolioElementKey;
  label: string;
  text: string;
  align: FolioHorizontalAlign;
  zone: FolioZone;
}

export interface BookletPageMeta {
  /** 1-based physical position in the complete booklet (including front/back covers). */
  physicalPage: number;
  /** Total physical pages in the complete booklet. */
  totalPhysicalPages: number;
  role: BookletPageRole;
  /** Number of front cover pages at start of booklet (for auto start page calculation). */
  frontCoverCount: number;
}

export interface ResolvedPageFolio {
  physicalPage: number;
  displayPageNumber: number | null;
  isOdd: boolean;
  role: BookletPageRole;
  folioActive: boolean;
  showFolio: boolean;
  showPageNumber: boolean;
  showPto: boolean;
  folioText: string;
  pageNumberText: string;
  ptoText: string;
  effectiveFooterText: string;
  zones: Record<FolioZone, ResolvedFolioItem[]>;
}

export const ALL_SERIES: BookletSeries[] = ['A', 'B', 'C', 'D'];

export const FOLIO_ELEMENT_META: { key: FolioElementKey; label: string; shortLabel: string }[] = [
  { key: 'folio', label: 'Folio String', shortLabel: 'Folio' },
  { key: 'pageNumber', label: 'Page Number', shortLabel: 'Page No.' },
  { key: 'pto', label: 'P.T.O.', shortLabel: 'PTO' },
  { key: 'footerText', label: 'Custom Text', shortLabel: 'Note' },
];

export const FOLIO_VARIABLE_META: {
  key: keyof FolioVariableSelection;
  label: string;
  token: string;
  placeholder: string;
}[] = [
  { key: 'subject', label: 'Subject', token: '{subject}', placeholder: 'Physics' },
  { key: 'semester', label: 'Semester', token: '{semester}', placeholder: 'II' },
  { key: 'subjectCode', label: 'Subject Code', token: '{subjectCode}', placeholder: '13' },
  { key: 'series', label: 'Series', token: '{series}', placeholder: 'A' },
  { key: 'year', label: 'Year', token: '{year}', placeholder: '2026' },
  { key: 'catchNumber', label: 'Catch No.', token: '{catchNumber}', placeholder: 'CN-001' },
];

export const FOLIO_ZONES: { value: FolioZone; label: string; shortLabel: string }[] = [
  { value: 'bottom-left', label: 'Left', shortLabel: 'Left' },
  { value: 'bottom-center', label: 'Centre', shortLabel: 'Centre' },
  { value: 'bottom-right', label: 'Right', shortLabel: 'Right' },
];

export const FOLIO_ALIGNMENTS: { value: FolioHorizontalAlign; label: string }[] = [
  { value: 'left', label: 'L' },
  { value: 'center', label: 'C' },
  { value: 'right', label: 'R' },
];

export function zoneToDefaultAlign(zone: FolioZone): FolioHorizontalAlign {
  if (zone === 'bottom-left') return 'left';
  if (zone === 'bottom-center') return 'center';
  return 'right';
}

export function alignToDefaultZone(align: FolioHorizontalAlign): FolioZone {
  if (align === 'left') return 'bottom-left';
  if (align === 'center') return 'bottom-center';
  return 'bottom-right';
}

export function createDefaultFolioConfig(): FolioConfig {
  const oddElements: Record<FolioElementKey, FolioElementPlacement> = {
    folio: { visible: true, zone: 'bottom-left', align: 'left' },
    pageNumber: { visible: true, zone: 'bottom-right', align: 'right' },
    pto: { visible: true, zone: 'bottom-center', align: 'center' },
    footerText: { visible: false, zone: 'bottom-center', align: 'center' },
  };
  const evenElements: Record<FolioElementKey, FolioElementPlacement> = {
    folio: { visible: true, zone: 'bottom-left', align: 'left' },
    pageNumber: { visible: true, zone: 'bottom-right', align: 'right' },
    pto: { visible: true, zone: 'bottom-center', align: 'center' },
    footerText: { visible: false, zone: 'bottom-center', align: 'center' },
  };

  return {
    masterSeries: 'A',
    availableSeries: ['A', 'B', 'C', 'D'],
    sameForOddAndEven: true,
    variables: {
      subject: 'Physics',
      semester: 'II',
      subjectCode: '13',
      series: 'A',
      year: String(new Date().getFullYear()),
      catchNumber: '',
    },
    variableSelection: {
      subject: true,
      semester: true,
      subjectCode: true,
      series: true,
      year: true,
      catchNumber: false,
    },
    subjectSemesterSeparator: '-',
    segmentSeparator: '\\',
    customFolioTemplate: '',
    folioEnabled: true,
    footerText: '',
    footerTextEnabled: false,
    pageNumber: {
      enabled: true,
      format: 'bracket',
      prefix: 'Page ',
    },
    pto: {
      enabled: false,
      oddEnabled: true,
      evenEnabled: false,
      text: 'P.T.O.',
      hideOnLastPage: true,
    },
    covers: {
      includeFrontInCount: true,
      showFolioOnFront: false,
      showPageNumberOnFront: false,
      includeBackInCount: true,
      showFolioOnBack: false,
      showPageNumberOnBack: false,
      startFolioFromPage: 0, // 0 = auto right after front covers
      startPageNumberCount: 2, // common exam booklet convention: content page 1 prints [ 2 ] after cover
      showOnRoughWork: false,
    },
    styling: {
      offsetBelowTextPt: 50,
      fontSizePt: 10,
      fontFamily: 'sans',
      boldFolio: true,
      dividerLine: false,
      elementGapPt: 8,
      stackMode: 'inline',
      separator: ' · ',
      mutedColor: false,
    },
    oddLayout: {
      footerText: '',
      elements: oddElements,
    },
    evenLayout: {
      footerText: '',
      elements: evenElements,
    },
    previewTotalPages: 32,
    seriesOverrides: {},
    pagePtoOverrides: {},
  };
}

export function cloneFolioConfig(config: FolioConfig): FolioConfig {
  const overrides: Partial<Record<BookletSeries, FolioSeriesOverride>> = {};
  for (const [k, v] of Object.entries(config.seriesOverrides ?? {})) {
    if (v) {
      overrides[k as BookletSeries] = {
        ...v,
        variables: v.variables ? { ...v.variables } : undefined,
        pto: v.pto ? { ...v.pto } : undefined,
      };
    }
  }
  return {
    ...config,
    availableSeries: [...(config.availableSeries ?? ALL_SERIES)],
    variables: { ...config.variables },
    variableSelection: { ...config.variableSelection },
    pageNumber: { ...config.pageNumber },
    pto: { ...config.pto },
    covers: { ...config.covers },
    styling: { ...config.styling },
    oddLayout: {
      footerText: config.oddLayout.footerText,
      elements: {
        folio: { ...config.oddLayout.elements.folio },
        pageNumber: { ...config.oddLayout.elements.pageNumber },
        pto: { ...config.oddLayout.elements.pto },
        footerText: { ...config.oddLayout.elements.footerText },
      },
    },
    evenLayout: {
      footerText: config.evenLayout.footerText,
      elements: {
        folio: { ...config.evenLayout.elements.folio },
        pageNumber: { ...config.evenLayout.elements.pageNumber },
        pto: { ...config.evenLayout.elements.pto },
        footerText: { ...config.evenLayout.elements.footerText },
      },
    },
    seriesOverrides: overrides,
    pagePtoOverrides: { ...(config.pagePtoOverrides ?? {}) },
  };
}

/**
 * Builds the default folio formula template from the toggled variables and separators.
 * Default matches: Physics-II\13\A\2026
 */
export function buildAutoFolioTemplate(config: FolioConfig): string {
  const sel = config.variableSelection;
  const subSemSep = config.subjectSemesterSeparator;
  const segSep = config.segmentSeparator;
  const segments: string[] = [];

  if (sel.subject && sel.semester) {
    segments.push(`{subject}${subSemSep}{semester}`);
  } else if (sel.subject) {
    segments.push('{subject}');
  } else if (sel.semester) {
    segments.push('{semester}');
  }
  if (sel.subjectCode) segments.push('{subjectCode}');
  if (sel.series) segments.push('{series}');
  if (sel.year) segments.push('{year}');
  if (sel.catchNumber) segments.push('{catchNumber}');

  return segments.join(segSep);
}

/** Interpolates `{subject}`, `{semester}`, `{subjectCode}`, `{series}`, `{year}`, `{catchNumber}`, `{page}`, `{total}`. */
export function interpolateFolioTokens(
  template: string,
  vars: FolioVariables,
  pageStr: string,
  totalStr: string,
): string {
  if (!template) return '';
  return template
    .replace(/\{subject\}/gi, vars.subject)
    .replace(/\{semester\}/gi, vars.semester)
    .replace(/\{subjectCode\}/gi, vars.subjectCode)
    .replace(/\{code\}/gi, vars.subjectCode)
    .replace(/\{series\}/gi, vars.series)
    .replace(/\{year\}/gi, vars.year)
    .replace(/\{catchNumber\}/gi, vars.catchNumber)
    .replace(/\{catch\}/gi, vars.catchNumber)
    .replace(/\{page\}/gi, pageStr)
    .replace(/\{total\}/gi, totalStr);
}

export function resolveFolioString(
  config: FolioConfig,
  series: BookletSeries,
  pageNumberDisplay: number | null,
  totalPages: number,
): string {
  const overrideVars = config.seriesOverrides?.[series]?.variables;
  const vars: FolioVariables = {
    ...config.variables,
    ...(overrideVars ?? {}),
    series: overrideVars?.series?.trim() || series,
  };
  if (config.customFolioTemplate.trim()) {
    const raw = interpolateFolioTokens(
      config.customFolioTemplate.trim(),
      vars,
      pageNumberDisplay != null ? String(pageNumberDisplay) : '',
      String(totalPages),
    );
    return raw.trim();
  }

  // Assemble cleanly from non-empty selected segments so no stray leading/double separators ever appear
  const sel = config.variableSelection;
  const segments: string[] = [];
  const sub = sel.subject ? vars.subject.trim() : '';
  const sem = sel.semester ? vars.semester.trim() : '';
  if (sub && sem) segments.push(`${sub}${config.subjectSemesterSeparator}${sem}`);
  else if (sub) segments.push(sub);
  else if (sem) segments.push(sem);

  if (sel.subjectCode && vars.subjectCode.trim()) segments.push(vars.subjectCode.trim());
  if (sel.series && vars.series.trim()) segments.push(vars.series.trim());
  if (sel.year && vars.year.trim()) segments.push(vars.year.trim());
  if (sel.catchNumber && vars.catchNumber.trim()) segments.push(vars.catchNumber.trim());

  return segments.join(config.segmentSeparator).trim();
}

export function formatPageNumber(
  config: FolioConfig,
  displayNumber: number,
  totalDisplayCount: number,
): string {
  switch (config.pageNumber.format) {
    case 'bracket':
      return `[ ${displayNumber} ]`;
    case 'page-prefix':
      return `${config.pageNumber.prefix || 'Page '}${displayNumber}`;
    case 'of-total':
      return `${displayNumber} / ${totalDisplayCount}`;
    case 'dash':
      return `– ${displayNumber} –`;
    case 'numeric':
    default:
      return String(displayNumber);
  }
}

export function getEffectivePageLayout(config: FolioConfig, displayPageNumber: number): FolioPageLayout {
  const isOdd = displayPageNumber % 2 !== 0;
  if (config.sameForOddAndEven || isOdd) {
    return config.oddLayout;
  }
  return config.evenLayout;
}

/**
 * Computes which physical booklet page folio numbering starts on, and the printed page number
 * for any given physical page (handling front/back cover inclusion & start overrides).
 */
export function getStartFolioPhysicalPage(config: FolioConfig, frontCoverCount: number): number {
  if (config.covers.startFolioFromPage > 0) {
    return config.covers.startFolioFromPage;
  }
  if (config.covers.showFolioOnFront || config.covers.showPageNumberOnFront) {
    return 1;
  }
  return Math.max(1, frontCoverCount + 1);
}

export function resolveBookletPageFolio(
  config: FolioConfig,
  meta: BookletPageMeta,
  activeSeries: BookletSeries = config.masterSeries,
): ResolvedPageFolio {
  const { physicalPage, totalPhysicalPages, role, frontCoverCount } = meta;
  const startPhysical = getStartFolioPhysicalPage(config, frontCoverCount);
  const startCount = Math.max(0, Math.floor(config.covers.startPageNumberCount));

  const isFront = role === 'front-cover';
  const isBack = role === 'back-cover';
  const isRough = role === 'rough-work' || role === 'front-blank';

  const folioStartReached = physicalPage >= startPhysical;

  let displayPageNumber: number | null = null;
  if (isFront && !config.covers.includeFrontInCount) {
    displayPageNumber = null;
  } else if (isBack && !config.covers.includeBackInCount) {
    displayPageNumber = null;
  } else if (folioStartReached) {
    displayPageNumber = startCount + (physicalPage - startPhysical);
  } else if (isFront && config.covers.showPageNumberOnFront) {
    displayPageNumber = physicalPage;
  }

  const effectiveBackExcluded = !config.covers.includeBackInCount && role === 'back-cover';
  const totalDisplay = Math.max(
    1,
    startCount + Math.max(0, totalPhysicalPages - startPhysical - (effectiveBackExcluded ? 1 : 0)),
  );

  let allowFolioByRole = true;
  let allowPageNumberByRole = true;
  let allowPtoByRole = true;

  if (isFront) {
    allowFolioByRole = config.covers.showFolioOnFront;
    allowPageNumberByRole = config.covers.showPageNumberOnFront;
    allowPtoByRole = false;
  } else if (isBack) {
    allowFolioByRole = config.covers.showFolioOnBack;
    allowPageNumberByRole = config.covers.showPageNumberOnBack;
    allowPtoByRole = false;
  } else if (isRough) {
    allowFolioByRole = config.covers.showOnRoughWork && folioStartReached;
    allowPageNumberByRole = config.covers.showOnRoughWork && folioStartReached;
    allowPtoByRole = false;
  } else {
    allowFolioByRole = folioStartReached;
    allowPageNumberByRole = folioStartReached;
  }

  const numForParity = displayPageNumber ?? physicalPage;
  const isOdd = numForParity % 2 !== 0;
  const layout = getEffectivePageLayout(config, numForParity);

  const showFolio =
    config.folioEnabled &&
    allowFolioByRole &&
    layout.elements.folio.visible;

  const showPageNumber =
    config.pageNumber.enabled &&
    allowPageNumberByRole &&
    displayPageNumber != null &&
    layout.elements.pageNumber.visible;

  const ptoSettings = {
    ...config.pto,
    ...(config.seriesOverrides?.[activeSeries]?.pto ?? {}),
  };
  const manualPto = config.pagePtoOverrides?.[physicalPage];
  const isLastPage = physicalPage >= totalPhysicalPages;
  const showPto =
    ptoSettings.enabled &&
    allowPtoByRole &&
    layout.elements.pto.visible &&
    !(ptoSettings.hideOnLastPage && isLastPage) &&
    (typeof manualPto === 'boolean'
      ? manualPto
      : isOdd
        ? ptoSettings.oddEnabled
        : ptoSettings.evenEnabled);

  const folioText = showFolio
    ? resolveFolioString(config, activeSeries, displayPageNumber, totalDisplay)
    : '';
  const pageNumberText = showPageNumber && displayPageNumber != null
    ? formatPageNumber(config, displayPageNumber, totalDisplay)
    : '';
  const ptoText = showPto ? (ptoSettings.text.trim() || 'P.T.O.') : '';

  const seriesFooterOverride = config.seriesOverrides?.[activeSeries]?.footerText;
  const rawFooterTemplate =
    seriesFooterOverride !== undefined
      ? seriesFooterOverride
      : config.sameForOddAndEven
        ? config.footerText
        : (layout.footerText || config.footerText);

  const overrideVars = config.seriesOverrides?.[activeSeries]?.variables;
  const effectiveVars: FolioVariables = {
    ...config.variables,
    ...(overrideVars ?? {}),
    series: overrideVars?.series?.trim() || activeSeries,
  };
  const effectiveFooterText =
    config.footerTextEnabled && allowFolioByRole && layout.elements.footerText.visible
      ? interpolateFolioTokens(
          rawFooterTemplate,
          effectiveVars,
          displayPageNumber != null ? String(displayPageNumber) : '',
          String(totalDisplay),
        )
      : '';

  const values: Record<FolioElementKey, string> = {
    folio: folioText,
    pageNumber: pageNumberText,
    pto: ptoText,
    footerText: effectiveFooterText,
  };

  const labels: Record<FolioElementKey, string> = {
    folio: 'Folio String',
    pageNumber: 'Page Number',
    pto: 'P.T.O.',
    footerText: 'Custom Text',
  };

  const zones: Record<FolioZone, ResolvedFolioItem[]> = {
    'bottom-left': [],
    'bottom-center': [],
    'bottom-right': [],
  };

  const order: FolioElementKey[] = ['folio', 'footerText', 'pto', 'pageNumber'];
  for (const key of order) {
    const text = values[key];
    if (!text) continue;
    const placement = layout.elements[key];
    zones[placement.zone].push({
      key,
      label: labels[key],
      text,
      align: placement.align,
      zone: placement.zone,
    });
  }

  return {
    physicalPage,
    displayPageNumber,
    isOdd,
    role,
    folioActive: allowFolioByRole || allowPageNumberByRole,
    showFolio,
    showPageNumber,
    showPto,
    folioText,
    pageNumberText,
    ptoText,
    effectiveFooterText,
    zones,
  };
}

/**
 * Extracts folio variable defaults from the selected manuscript's backend cover variables & code.
 */
export function extractVariablesFromDocument(input: {
  subjectName?: string | null;
  code?: string | null;
  sessionName?: string | null;
  paperCode?: string | null;
  examTitle?: string | null;
  series?: BookletSeries | null;
  tokens?: Record<string, string> | null;
}): Partial<FolioVariables> {
  const out: Partial<FolioVariables> = {};
  const rawSubject = input.subjectName?.trim() ?? '';
  const rawPaperCode = input.paperCode?.trim() ?? '';

  // Split paperCode like "9046 Sociology" into code + subject when present
  const splitPaperCode = rawPaperCode.match(/^(\d+[A-Za-z0-9-]*)\s+(.+)$/);
  if (splitPaperCode) {
    out.subjectCode = splitPaperCode[1].trim();
    if (!rawSubject) out.subject = splitPaperCode[2].trim();
  } else if (rawPaperCode) {
    out.subjectCode = rawPaperCode;
  }

  if (rawSubject) out.subject = rawSubject;
  if (input.series) out.series = input.series;

  const searchPool = [
    input.examTitle,
    input.sessionName,
    ...Object.values(input.tokens ?? {}),
  ].filter(Boolean).join(' ');

  const yearMatch = searchPool.match(/\b(20\d{2})\b/);
  if (yearMatch) out.year = yearMatch[1];

  const semMatch = searchPool.match(/\b(VIII|VII|VI|IV|V|III|II|I)\s*(?:Sem|Semester)\b/i)
    ?? [input.tokens?.semester, input.tokens?.SEMESTER, input.sessionName]
      .filter(Boolean)
      .join(' ')
      .match(/\b(VIII|VII|VI|IV|V|III|II|I)\b/);
  if (semMatch) out.semester = semMatch[1].toUpperCase();

  if (input.code?.trim()) {
    out.catchNumber = input.code.trim();
    if (!out.subjectCode) out.subjectCode = input.code.trim();
  }
  return out;
}

// ---------------------------------------------------------------------------
// Local persistence (presets + per-document + global default)
// ---------------------------------------------------------------------------

const PRESETS_KEY = 'qpaperqc:folio:presets:v2';
const DOC_FOLIOS_KEY = 'qpaperqc:folio:documents:v2';
const GLOBAL_ALL_PAGES_KEY = 'qpaperqc:folio:all-pages:v2';

function buildStarterPresets(): FolioPreset[] {
  const now = new Date().toISOString();

  const examStandard = createDefaultFolioConfig();
  examStandard.variables = {
    subject: 'Physics',
    semester: 'II',
    subjectCode: '13',
    series: 'A',
    year: '2026',
    catchNumber: '',
  };

  const withPtoAndCenterPage = createDefaultFolioConfig();
  withPtoAndCenterPage.pto.enabled = true;
  withPtoAndCenterPage.pto.oddEnabled = true;
  withPtoAndCenterPage.pto.evenEnabled = false;
  withPtoAndCenterPage.oddLayout.elements.pageNumber = { visible: true, zone: 'bottom-center', align: 'center' };
  withPtoAndCenterPage.oddLayout.elements.pto = { visible: true, zone: 'bottom-right', align: 'right' };
  withPtoAndCenterPage.pageNumber.format = 'numeric';
  withPtoAndCenterPage.styling.dividerLine = true;

  return [
    {
      id: 'preset-exam-classic',
      name: 'Exam Booklet (Subject-Sem\\Code\\Series\\Year)',
      description: 'Left folio string + right bracketed page number [ 2 ], 50 pt below text area.',
      config: examStandard,
      createdAt: now,
      updatedAt: now,
    },
    {
      id: 'preset-center-pto',
      name: 'Centered Page No. + Odd PTO',
      description: 'Left folio, centered page number, P.T.O. on odd pages, hairline divider.',
      config: withPtoAndCenterPage,
      createdAt: now,
      updatedAt: now,
    },
  ];
}

function normalizeConfig(raw: Partial<FolioConfig> | undefined): FolioConfig {
  const def = createDefaultFolioConfig();
  if (!raw || typeof raw !== 'object') return def;
  const mergeLayout = (base: FolioPageLayout, inc: Partial<FolioPageLayout> | undefined): FolioPageLayout => ({
    footerText: typeof inc?.footerText === 'string' ? inc.footerText : base.footerText,
    elements: {
      folio: { ...base.elements.folio, ...(inc?.elements?.folio ?? {}) },
      pageNumber: { ...base.elements.pageNumber, ...(inc?.elements?.pageNumber ?? {}) },
      pto: { ...base.elements.pto, ...(inc?.elements?.pto ?? {}) },
      footerText: { ...base.elements.footerText, ...(inc?.elements?.footerText ?? {}) },
    },
  });
  return {
    ...def,
    ...raw,
    variables: { ...def.variables, ...(raw.variables ?? {}) },
    variableSelection: { ...def.variableSelection, ...(raw.variableSelection ?? {}) },
    pageNumber: { ...def.pageNumber, ...(raw.pageNumber ?? {}) },
    pto: { ...def.pto, ...(raw.pto ?? {}) },
    covers: { ...def.covers, ...(raw.covers ?? {}) },
    styling: { ...def.styling, ...(raw.styling ?? {}) },
    oddLayout: mergeLayout(def.oddLayout, raw.oddLayout),
    evenLayout: mergeLayout(def.evenLayout, raw.evenLayout),
    seriesOverrides: raw.seriesOverrides && typeof raw.seriesOverrides === 'object' ? { ...raw.seriesOverrides } : {},
    pagePtoOverrides: raw.pagePtoOverrides && typeof raw.pagePtoOverrides === 'object' ? { ...raw.pagePtoOverrides } : {},
  };
}

export function loadFolioPresets(): FolioPreset[] {
  try {
    const raw = localStorage.getItem(PRESETS_KEY);
    if (!raw) {
      const starters = buildStarterPresets();
      localStorage.setItem(PRESETS_KEY, JSON.stringify(starters));
      return starters;
    }
    const parsed = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    return parsed.map((p: FolioPreset) => ({ ...p, config: normalizeConfig(p.config) }));
  } catch {
    return buildStarterPresets();
  }
}

export function saveFolioPreset(
  name: string,
  config: FolioConfig,
  existingId?: string,
  description?: string,
): FolioPreset {
  const presets = loadFolioPresets();
  const now = new Date().toISOString();
  const cleanName = name.trim();
  const safeConfig = cloneFolioConfig(config);

  let saved: FolioPreset;
  if (existingId) {
    const idx = presets.findIndex((p) => p.id === existingId);
    if (idx >= 0) {
      saved = {
        ...presets[idx],
        name: cleanName,
        description: description?.trim() || presets[idx].description,
        config: safeConfig,
        updatedAt: now,
      };
      presets[idx] = saved;
    } else {
      saved = {
        id: existingId,
        name: cleanName,
        description: description?.trim() || undefined,
        config: safeConfig,
        createdAt: now,
        updatedAt: now,
      };
      presets.unshift(saved);
    }
  } else {
    saved = {
      id: `preset-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
      name: cleanName,
      description: description?.trim() || undefined,
      config: safeConfig,
      createdAt: now,
      updatedAt: now,
    };
    presets.unshift(saved);
  }

  try {
    localStorage.setItem(PRESETS_KEY, JSON.stringify(presets));
  } catch {
    // ignore storage quota errors
  }
  return saved;
}

export function deleteFolioPreset(id: string): FolioPreset[] {
  const next = loadFolioPresets().filter((p) => p.id !== id);
  try {
    localStorage.setItem(PRESETS_KEY, JSON.stringify(next));
  } catch {
    // ignore
  }
  return next;
}

export function loadAllDocumentFolios(): Record<string, AppliedDocumentFolio> {
  try {
    const raw = localStorage.getItem(DOC_FOLIOS_KEY);
    if (!raw) return {};
    const parsed = JSON.parse(raw) as Record<string, AppliedDocumentFolio>;
    const normalized: Record<string, AppliedDocumentFolio> = {};
    for (const [k, v] of Object.entries(parsed)) {
      if (v && typeof v === 'object') {
        normalized[k] = { ...v, config: normalizeConfig(v.config) };
      }
    }
    return normalized;
  } catch {
    return {};
  }
}

export function loadDocumentFolio(transactionId: string): AppliedDocumentFolio | null {
  if (!transactionId) return null;
  return loadAllDocumentFolios()[transactionId] ?? null;
}

export function saveDocumentFolio(entry: AppliedDocumentFolio): void {
  const all = loadAllDocumentFolios();
  all[entry.transactionId] = {
    ...entry,
    config: cloneFolioConfig(entry.config),
    appliedAt: entry.appliedAt || new Date().toISOString(),
  };
  try {
    localStorage.setItem(DOC_FOLIOS_KEY, JSON.stringify(all));
  } catch {
    // ignore
  }
}

export function loadDefaultAllPagesFolio(): FolioConfig | null {
  try {
    const raw = localStorage.getItem(GLOBAL_ALL_PAGES_KEY);
    if (!raw) return null;
    return normalizeConfig(JSON.parse(raw) as Partial<FolioConfig>);
  } catch {
    return null;
  }
}

export function saveDefaultAllPagesFolio(config: FolioConfig): void {
  try {
    localStorage.setItem(GLOBAL_ALL_PAGES_KEY, JSON.stringify(cloneFolioConfig(config)));
  } catch {
    // ignore
  }
}

export function getFolioFontStack(family: FolioFontFamily): string {
  switch (family) {
    case 'serif':
      return "'Minion Pro', 'Crimson Pro', 'Times New Roman', serif";
    case 'mono':
      return "'JetBrains Mono', ui-monospace, monospace";
    case 'sans':
    default:
      return "'Public Sans', 'Arial', system-ui, sans-serif";
  }
}
