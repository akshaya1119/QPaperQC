import apiClient from './client';

export type PaperLanguage = 'ENGLISH' | 'HINDI' | 'MARATHI' | 'GUJARATI' | 'BILINGUAL';

export interface ManuscriptProcessingTransaction {
  transactionId: string;
  programId: string;
  programName: string | null;
  subjectId: string;
  subjectName: string | null;
  code: string;
  processingDate: string;
  language: PaperLanguage;
  imageCaptureEnabled: boolean;
  /** A school-style paper in sections (प्र.१ अ) / ब) …) — sections and their instructions are captured. */
  sectionedPaper: boolean;
  field1: string | null;
  field2: string | null;
  field3: string | null;
  field4: string | null;
  field5: string | null;
  originalFileName: string;
  status: 'PENDING_PROCESSING' | 'UNDER_PROCESSING' | 'PROCESSED' | 'FAILED';
  failureReason: string | null;
  totalChunks: number | null;
  completedChunks: number;
  totalPages: number | null;
  pagesProcessed: number;
  questionsFound: number;
  uploadedBy: string;
  priority: number;
  prioritizedBy: string | null;
  prioritizedAt: string | null;
  processingStartedBy: string | null;
  processingStartedAt: string | null;
  createdAt: string;
  /** Preview Manuscript saved — Digital Typing won't claim the manuscript until it is. */
  previewConfirmed: boolean;
  previewConfirmedBy: string | null;
  previewConfirmedAt: string | null;
}

export interface ManuscriptLogFilters {
  uploadedBy?: string;
  fromDate?: string;
  toDate?: string;
  fileName?: string;
  code?: string;
}

export interface ManuscriptStatusReportFilters {
  fileName?: string;
  receivedFromDate?: string;
  receivedToDate?: string;
  processedBy?: string;
  processedFromDate?: string;
  processedToDate?: string;
}

export interface ExtractedQuestion {
  id: string;
  questionNumber: string;
  language: string | null;
  question: string;
  options: string[];
  correctAnswer: string | null;
  pageNumber: number | null;
  hasImage: boolean;
  /** The question group (G{n}) this question belongs to — null for a standalone question. */
  groupNumber: number | null;
  /** PAIRED (translated pair) / SINGLE (printed once) on a bilingual paper — null if not recorded. */
  layout: 'PAIRED' | 'SINGLE' | null;
  /** The printed column the question starts in — null if not recorded. */
  printColumn: 'LEFT' | 'RIGHT' | null;
}

export type QuestionGroupKind = 'PASSAGE' | 'FIGURE' | 'SECTION';

/** One language's copy of a question group: a passage printed before its questions, or a figure
 * shared by several questions (printed after the first of them). */
export interface QuestionGroup {
  groupNumber: number;
  language: string | null;
  kind: QuestionGroupKind;
  heading: string | null;
  passageText: string | null;
  pageNumber: number | null;
  hasImage: boolean;
}

/** One group as the reviewer wants it — see updateQuestionGroups. */
export interface QuestionGroupEdit {
  sourceGroupNumber: number | null;
  kind: QuestionGroupKind;
  fromQuestion: string;
  toQuestion: string;
  texts: { language: string | null; heading: string; passageText: string }[];
}

/** Backs an authenticated blob-fetch for a question's cropped diagram/image — see
 * QuestionImageThumbnail, which fetches this the same way ManuscriptDocumentViewer fetches
 * the source file, since a plain <img src> can't carry the JWT. */
export function extractedQuestionImageUrl(transactionId: string, questionId: string): string {
  return `/api/v1/tenant/manuscript-transactions/${transactionId}/questions/${questionId}/image`;
}

export interface ExtractionResult {
  fileName: string;
  language: string;
  questionCount: number;
  createdAt: string;
  questions: ExtractedQuestion[];
  groups: QuestionGroup[];
  /** Consistency findings from extraction (numbering gaps, broken translation pairs) to check. */
  reviewNotes: string[];
}

export async function submitManuscriptProcessing(formData: FormData): Promise<ManuscriptProcessingTransaction> {
  const response = await apiClient.post<ManuscriptProcessingTransaction>(
    '/api/v1/tenant/manuscript-transactions',
    formData,
  );
  return response.data;
}

export async function getManuscriptTransaction(transactionId: string): Promise<ManuscriptProcessingTransaction> {
  const response = await apiClient.get<ManuscriptProcessingTransaction>(
    `/api/v1/tenant/manuscript-transactions/${transactionId}`,
  );
  return response.data;
}

export async function searchManuscriptLogs(
  filters: ManuscriptLogFilters,
): Promise<ManuscriptProcessingTransaction[]> {
  const response = await apiClient.get<ManuscriptProcessingTransaction[]>('/api/v1/tenant/manuscript-transactions', {
    params: filters,
  });
  return response.data;
}

export interface ManuscriptLogPage {
  items: ManuscriptProcessingTransaction[];
  page: number; // 0-based
  size: number;
  totalElements: number;
  totalPages: number;
}

/** One page of the Manuscript Log search (page is 0-based), newest first. */
export async function searchManuscriptLogsPage(
  filters: ManuscriptLogFilters,
  page: number,
  size: number,
): Promise<ManuscriptLogPage> {
  const response = await apiClient.get<ManuscriptLogPage>('/api/v1/tenant/manuscript-transactions/page', {
    params: { ...filters, page, size },
  });
  return response.data;
}

export async function getManuscriptStatusReport(
  filters: ManuscriptStatusReportFilters,
): Promise<ManuscriptProcessingTransaction[]> {
  const response = await apiClient.get<ManuscriptProcessingTransaction[]>(
    '/api/v1/tenant/manuscript-transactions/status-report',
    { params: filters },
  );
  return response.data;
}

export async function getPendingQueue(): Promise<ManuscriptProcessingTransaction[]> {
  const response = await apiClient.get<ManuscriptProcessingTransaction[]>(
    '/api/v1/tenant/manuscript-transactions/pending-queue',
  );
  return response.data;
}

export async function updatePriority(transactionId: string, priority: number): Promise<ManuscriptProcessingTransaction> {
  const response = await apiClient.put<ManuscriptProcessingTransaction>(
    `/api/v1/tenant/manuscript-transactions/${transactionId}/priority`,
    { priority },
  );
  return response.data;
}

/** Digital Typing's failed manuscripts, newest first (with their failure reasons). */
export async function getFailedManuscripts(): Promise<ManuscriptProcessingTransaction[]> {
  const response = await apiClient.get<ManuscriptProcessingTransaction[]>('/api/v1/tenant/manuscript-transactions/failed');
  return response.data;
}

/** Runs a failed manuscript's extraction again from the start; returns it as now being typed. */
export async function retryExtraction(transactionId: string): Promise<ManuscriptProcessingTransaction> {
  const response = await apiClient.post<ManuscriptProcessingTransaction>(
    `/api/v1/tenant/manuscript-transactions/${transactionId}/retry-extraction`,
  );
  return response.data;
}

export async function startProcessing(transactionId: string): Promise<ManuscriptProcessingTransaction> {
  const response = await apiClient.post<ManuscriptProcessingTransaction>(
    `/api/v1/tenant/manuscript-transactions/${transactionId}/start-processing`,
  );
  return response.data;
}

/** Replaces the manuscript's whole set of question groups; returns the refreshed result. */
export async function updateQuestionGroups(transactionId: string, groups: QuestionGroupEdit[]): Promise<ExtractionResult> {
  const response = await apiClient.put<ExtractionResult>(
    `/api/v1/tenant/manuscript-transactions/${transactionId}/question-groups`,
    { groups },
  );
  return response.data;
}

export async function getExtractionResult(transactionId: string): Promise<ExtractionResult> {
  const response = await apiClient.get<ExtractionResult>(
    `/api/v1/tenant/manuscript-transactions/${transactionId}/questions`,
  );
  return response.data;
}

export async function downloadExtractionExcel(transactionId: string): Promise<void> {
  const response = await apiClient.get(`/api/v1/tenant/manuscript-transactions/${transactionId}/questions/excel`, {
    responseType: 'blob',
  });

  const url = URL.createObjectURL(response.data as Blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = `${transactionId}-questions.xlsx`;
  document.body.appendChild(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(url);
}

/**
 * The manuscript's questions as they are saved now — including Paper QC additions and Question QC
 * corrections — as Excel or PDF, downloaded under {@code fileName}.
 */
export async function downloadCorrectedQuestions(transactionId: string, format: 'excel' | 'pdf', fileName: string): Promise<void> {
  const response = await apiClient.get(`/api/v1/tenant/manuscript-transactions/${transactionId}/questions/${format}`, {
    responseType: 'blob',
  });
  const url = URL.createObjectURL(response.data as Blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = fileName;
  document.body.appendChild(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(url);
}

/** Preview Manuscript: per page, the clockwise turn (0/90/180/270) the AI suggests, null where it couldn't tell. */
export type OrientationSuggestions = (number | null)[];

export interface ManuscriptPreview {
  manuscript: ManuscriptProcessingTransaction;
  /** null until the orientation check has run on the current file. */
  suggestions: OrientationSuggestions | null;
  /** Pages were turned by an earlier save (the uploaded file is kept). */
  turned: boolean;
}

export async function getPreviewQueue(): Promise<ManuscriptProcessingTransaction[]> {
  const response = await apiClient.get<ManuscriptProcessingTransaction[]>(
    '/api/v1/tenant/manuscript-transactions/preview-queue',
  );
  return response.data;
}

export async function getManuscriptPreview(transactionId: string): Promise<ManuscriptPreview> {
  const response = await apiClient.get<ManuscriptPreview>(`/api/v1/tenant/manuscript-transactions/${transactionId}/preview`);
  return response.data;
}

export async function detectPageOrientation(transactionId: string): Promise<OrientationSuggestions> {
  const response = await apiClient.post<{ suggestions: OrientationSuggestions }>(
    `/api/v1/tenant/manuscript-transactions/${transactionId}/preview/detect-orientation`,
    undefined,
    { timeout: 300_000 },
  );
  return response.data.suggestions;
}

/** Saves the preview: turns the given pages (clockwise degrees) and releases the manuscript to Digital Typing. */
export async function saveManuscriptPreview(
  transactionId: string,
  turns: { page: number; degrees: number }[],
): Promise<ManuscriptPreview> {
  const response = await apiClient.post<ManuscriptPreview>(
    `/api/v1/tenant/manuscript-transactions/${transactionId}/preview`,
    { turns },
    { timeout: 300_000 },
  );
  return response.data;
}

/** Whether this system lets an Administrator permanently delete a manuscript (switched on per instance). */
export async function getManuscriptDeletionEnabled(): Promise<boolean> {
  try {
    const response = await apiClient.get<{ enabled: boolean }>('/api/v1/tenant/manuscript-deletion/status');
    return response.data.enabled;
  } catch {
    return false;
  }
}

/** Permanently deletes one manuscript and all its data. Throws with the server's message on a wrong password. */
export async function deleteManuscript(transactionId: string, password: string): Promise<void> {
  await apiClient.post(`/api/v1/tenant/manuscript-deletion/${transactionId}`, { password });
}
