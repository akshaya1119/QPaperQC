import axios from 'axios';
import apiClient from './client';

export type RowFormat = 'ONE_ROW' | 'TWO_ROW';
/** Single-language papers: questions across the page, or down the left column then the right. */
export type Columns = 'ONE_COLUMN' | 'TWO_COLUMN';

/** Per-page layout and utilization metrics computed by the balanced page planner. */
export interface PageMetrics {
  pageNumber: number;
  questionCount: number;
  availableHeight: number;
  occupiedHeight: number;
  remainingHeight: number;
  minimumLineSpacing: number;
  actualLineSpacing: number;
  interQuestionSpacing: number;
  questionToOptionSpacing?: number;
  betweenOptionsSpacing?: number;
  adjustableGaps: number;
  utilizationPercent: number;
  overflow: number;
}

export interface ValidationCheckItem {
  code: string;
  label: string;
  passed: boolean;
  detail: string;
}

/** How the paper falls on pages at a font size — from "Check layout"; nothing is generated. */
export interface IdmlLayoutCheck {
  fontSize: number;
  questionCount: number;
  /** Questions on each content page, page 1 first. */
  questionsPerPage: number[];
  contentPages: number;
  roughWorkPages: number;
  expectedPages: number;
  /** The Page Count Master's questions per page — now only a guide; pages are filled by height. */
  targetQuestionsPerPage: number;
  /** Content pages beyond Expected Pages (0 = fits). */
  pagesOver: number;
  /** Questions taller than a whole page at this size — a question is never split across pages. */
  tooTallQuestions: string[];
  /** The single-language layout checked; null for a bilingual paper. */
  columns: Columns | null;
  /** True when the pages follow Page Count Master's "questions on each page" (the target), not filled by height. */
  pagePattern?: boolean;
  /** With a pattern: pages whose questions look too tall for them at this size (1 = first content page). */
  overfullPages?: number[];
  /** Per-page height utilization, spacing, and overflow diagnostics. */
  pageMetrics?: PageMetrics[];
  /** Compiled validation results for all layout, overflow, spacing, alignment, and target-page rules. */
  validationChecks?: ValidationCheckItem[];
}

/** fontSize omitted = the size this manuscript was last exported with (or 12). */
/** A question's own settings (points); null = as the paper. */
export interface QuestionFormat {
  questionNumber: string;
  fontSize: number | null;
  /** Bilingual papers: the Hindi column's size (null = as the paper). */
  otherFontSize?: number | null;
  spaceAfterQuestion: number | null;
  spaceAfterOptions: number | null;
}

/** Spacing for the whole paper (points; null = standard) and the questions with their own settings. */
export interface IdmlFormatSettings {
  spaceAfterQuestion: number | null;
  spaceAfterOptions: number | null;
  spaceBetweenOptions: number | null;
  questions: QuestionFormat[];
  /** "Questions on each page" for this manuscript: null follows Page Count Master, '' = none (filled by height). */
  pagePattern?: string | null;
  /** Bilingual papers: the Hindi column's size for the whole paper (null = same as English). */
  otherFontSize?: number | null;
}

/** The paper's settings as last exported, and every question (with the start of its text) and its own settings. */
export interface IdmlFormatView {
  fontSize: number;
  spaceAfterQuestion: number | null;
  spaceAfterOptions: number | null;
  spaceBetweenOptions: number | null;
  questions: (QuestionFormat & { text: string })[];
  /** This manuscript's own pattern (null = follows Page Count Master, '' = none). */
  pagePattern: string | null;
  /** Page Count Master's pattern for this paper type (null = none). */
  masterPagePattern: string | null;
  questionCount: number;
  expectedPages: number;
  /** Bilingual papers: the Hindi column's size as last exported (null = same as English). */
  otherFontSize: number | null;
}

/** A run of text as the export writes it; text null = line break. */
export interface PreviewRun {
  text: string | null;
  position: 'NORMAL' | 'SUPERSCRIPT' | 'SUBSCRIPT';
}

export interface PreviewText {
  stem: PreviewRun[];
  options: PreviewRun[][];
}

export interface PreviewQuestion {
  questionNumber: string;
  hasImage: boolean;
  /** Devanagari text: set in the Hindi styles (single-language papers). */
  devanagari: boolean;
  headingEnglish: string | null;
  headingOther: string | null;
  english: PreviewText;
  /** The Hindi column of a bilingual paper; null otherwise. */
  other: PreviewText | null;
}

/** What the live preview draws for the settings on the screen — nothing is generated or saved. */
export interface PreviewData {
  language: 'SINGLE' | 'BILINGUAL';
  rowFormat: RowFormat | null;
  columns: Columns | null;
  headingLayout: boolean;
  check: IdmlLayoutCheck;
  /** Each question's estimated height (points) — where the export splits columns and places boxes. */
  heights: number[];
  questions: PreviewQuestion[];
  /** Effective minimum-20pt line spacing (leading) in points. */
  lineSpacing?: number;
  /** Effective spaceAfterOptions per question (including auto-balanced inter-question gaps). */
  appliedAfterOptions?: (number | null)[];
  /** Effective spaceAfterQuestion per question (including auto-balanced stem-to-option gaps). */
  appliedAfterQuestion?: (number | null)[];
  /** Effective spaceBetweenOptions per question (including auto-balanced option gaps). */
  appliedBetweenOptions?: (number | null)[];
  /** Dedicated numbering-column width (pt) for English / single-language stems. */
  stemIndent?: number;
  /** Dedicated numbering-column width (pt) for Hindi stems in bilingual mode. */
  otherStemIndent?: number;
}

export async function previewIdml(
  transactionId: string,
  rowFormat?: RowFormat,
  fontSize?: number,
  columns?: Columns,
  format?: IdmlFormatSettings,
  targetPages?: number | null,
): Promise<PreviewData> {
  const response = await apiClient.post<PreviewData>(
    `/api/v1/tenant/master-content/${transactionId}/export-idml/preview`,
    {
      rowFormat: rowFormat ?? null,
      fontSize: fontSize ?? null,
      columns: columns ?? null,
      format: format ?? null,
      targetPages: targetPages ?? null,
    },
  );
  return response.data;
}

export async function getIdmlFormat(transactionId: string): Promise<IdmlFormatView> {
  const response = await apiClient.get<IdmlFormatView>(`/api/v1/tenant/master-content/${transactionId}/export-idml/format`);
  return response.data;
}

/** columns omitted = as this manuscript was last exported (or one column); format omitted = as last exported. */
export async function checkIdmlLayout(
  transactionId: string,
  rowFormat?: RowFormat,
  fontSize?: number,
  columns?: Columns,
  format?: IdmlFormatSettings,
  targetPages?: number | null,
): Promise<IdmlLayoutCheck> {
  const response = await apiClient.post<IdmlLayoutCheck>(
    `/api/v1/tenant/master-content/${transactionId}/export-idml/layout`,
    {
      rowFormat: rowFormat ?? null,
      fontSize: fontSize ?? null,
      columns: columns ?? null,
      format: format ?? null,
      targetPages: targetPages ?? null,
    },
  );
  return response.data;
}

export interface SwappedQuestion {
  fromQuestionNumber: string;
  toQuestionNumber: string;
}

export interface RebalanceResult {
  swapsApplied: number;
  swaps: SwappedQuestion[];
  check: IdmlLayoutCheck;
}

export async function rebalanceIdmlQuestions(
  transactionId: string,
  rowFormat?: RowFormat,
  fontSize?: number,
  columns?: Columns,
  format?: IdmlFormatSettings,
  targetPages?: number | null,
): Promise<RebalanceResult> {
  const response = await apiClient.post<RebalanceResult>(
    `/api/v1/tenant/master-content/${transactionId}/export-idml/rebalance`,
    {
      rowFormat: rowFormat ?? null,
      fontSize: fontSize ?? null,
      columns: columns ?? null,
      format: format ?? null,
      targetPages: targetPages ?? null,
    },
  );
  return response.data;
}

export interface ResolvedQuestion {
  questionNumber: string;
  spaceAfterQuestion: number | null;
  spaceAfterOptions: number | null;
  spaceBetweenOptions: number | null;
  height: number | null;
  pairedRowHeight: number | null;
  bilingualEnHeight: number | null;
  bilingualHiHeight: number | null;
}

export interface ResolvedLayout {
  questionsPerPage: number[];
  leftCounts: number[] | null;
  pairedPages: boolean[] | null;
  questions: ResolvedQuestion[];
}

export async function exportIdml(
  transactionId: string,
  rowFormat?: RowFormat,
  fontSize?: number,
  columns?: Columns,
  format?: IdmlFormatSettings,
  targetPages?: number | null,
  resolvedLayout?: ResolvedLayout | null,
): Promise<void> {
  try {
    const response = await apiClient.post(
      `/api/v1/tenant/master-content/${transactionId}/export-idml`,
      {
        rowFormat: rowFormat ?? null,
        fontSize: fontSize ?? null,
        columns: columns ?? null,
        format: format ?? null,
        targetPages: targetPages ?? null,
        resolvedLayout: resolvedLayout ?? null,
      },
      { responseType: 'blob' },
    );

    const url = URL.createObjectURL(response.data as Blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `${transactionId}.idml`;
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
  } catch (err) {
    // responseType: 'blob' means an error body (the {"error": "..."} JSON every hard-block in
    // IdmlExportController returns) arrives as a Blob too, not parsed JSON — unwrap it so the
    // real message (e.g. "No Page Count Master configured for...") reaches the caller instead of
    // a generic failure.
    if (axios.isAxiosError(err) && err.response?.data instanceof Blob) {
      try {
        const text = await err.response.data.text();
        const parsed = JSON.parse(text) as { error?: string };
        if (parsed.error) {
          throw new Error(parsed.error);
        }
      } catch {
        // fall through to rethrowing the original error below
      }
    }
    throw err;
  }
}
