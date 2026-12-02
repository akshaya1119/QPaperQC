import apiClient from './client';
import type { MasterCompletion } from './manuscriptQc';

export interface PaperQcQuestion {
  id: string;
  questionNumber: string;
  language: string | null;
  layout: string | null;
  printColumn: string | null;
  pageNumber: number | null;
  groupNumber: number | null;
  question: string;
  options: string[];
  optionLabels: string[];
  correctAnswer: string | null;
  hasImage: boolean;
}

/** Questions fromNumber–toNumber were not found; they belong BEFORE / AFTER anchorQuestionId. */
export interface PaperQcGap {
  fromNumber: number;
  toNumber: number;
  anchorQuestionId: string;
  position: 'BEFORE' | 'AFTER';
  language: string | null;
  layout: string | null;
  pageNumber: number | null;
  printColumn: string | null;
}

export interface PaperQcData {
  transactionId: string;
  manuscriptName: string;
  programName: string | null;
  subjectName: string | null;
  code: string;
  subjectId: string | null;
  paperLanguage: string;
  /** Read-only: transferred to Master Content, or Question QC has started (see lockReason). */
  locked: boolean;
  missingCount: number;
  found: Record<string, number>;
  lastPaperConfigId: string | null;
  questions: PaperQcQuestion[];
  gaps: PaperQcGap[];
  reviewNotes: string[];
  /** Questions whose number looks misread or out of order — with the number it should probably be. */
  misreads: PaperQcMisread[];
  /** Why Paper QC is read-only, or null. */
  lockReason: string | null;
  /** Locked only because Question QC has started — an Administrator may unlock it. */
  unlockable: boolean;
  /** Questions written in a different script from their language label — the person changes or keeps the label. */
  languageChecks: PaperQcLanguageCheck[];
}

export interface PaperQcLanguageCheck {
  questionId: string;
  questionNumber: string;
  pageNumber: number | null;
  language: string | null;
  scriptLanguage: string;
}

/** A question whose number looks misread (suggestedNumber = what it probably is, null if unknown),
 * or out of order (suggestedNumber = its own number — moving it puts it in place). */
export interface PaperQcMisread {
  questionId: string;
  language: string | null;
  currentNumber: string;
  suggestedNumber: string | null;
  pageNumber: number | null;
  note: string;
}

export interface PaperQcCopy {
  questionNumber: string;
  language: string | null;
  layout: string | null;
  printColumn: string | null;
  pageNumber: number | null;
  question: string;
  options: string[];
  correctAnswer: string | null;
}

export interface PaperQcInsertion {
  anchorQuestionId: string;
  position: 'BEFORE' | 'AFTER';
  copies: PaperQcCopy[];
}

export interface PaperQcCountResult {
  passed: boolean;
  expected: number;
  found: Record<string, number>;
  problems: string[];
  addedCount: number;
  /** Set after a save: whether that completed the manuscript and sent it to Master Content. */
  completion: MasterCompletion | null;
}

export async function getPaperQc(transactionId: string): Promise<PaperQcData> {
  const response = await apiClient.get<PaperQcData>(`/api/v1/tenant/paper-qc/${transactionId}`);
  return response.data;
}

/** Saves the typed-in questions, then re-checks "Number of Questions" with the chosen Paper Config. */
export async function savePaperQcQuestions(
  transactionId: string,
  insertions: PaperQcInsertion[],
  paperConfigId: string,
): Promise<PaperQcCountResult> {
  const response = await apiClient.post<PaperQcCountResult>(`/api/v1/tenant/paper-qc/${transactionId}/questions`, {
    insertions,
    paperConfigId,
  });
  return response.data;
}

export async function checkPaperQcCount(transactionId: string, paperConfigId: string): Promise<PaperQcCountResult> {
  const response = await apiClient.get<PaperQcCountResult>(`/api/v1/tenant/paper-qc/${transactionId}/count-check`, {
    params: { paperConfigId },
  });
  return response.data;
}

/** Changes a question's number; it moves to its place (beside its translation, or in number order).
 * The same number again just moves an out-of-order question into place. Returns the paper as it now is. */
export async function renumberPaperQuestion(
  transactionId: string,
  questionId: string,
  questionNumber: string,
): Promise<PaperQcData> {
  const response = await apiClient.put<PaperQcData>(
    `/api/v1/tenant/paper-qc/${transactionId}/questions/${questionId}/number`,
    { questionNumber },
  );
  return response.data;
}

/** Deletes question copies completely (with their error-check results). */
export async function deletePaperQuestions(transactionId: string, questionIds: string[]): Promise<void> {
  await apiClient.post(`/api/v1/tenant/paper-qc/${transactionId}/questions/delete`, { questionIds });
}

/** Rewrites one question copy's text and options (at least two). */
export async function editPaperQuestion(transactionId: string, questionId: string, question: string, options: string[]): Promise<void> {
  await apiClient.put(`/api/v1/tenant/paper-qc/${transactionId}/questions/${questionId}`, { question, options });
}

/** The answer to the language check: change = use the script's language, otherwise keep the label. */
export async function decidePaperLanguage(transactionId: string, questionIds: string[], change: boolean): Promise<PaperQcData> {
  const response = await apiClient.post<PaperQcData>(`/api/v1/tenant/paper-qc/${transactionId}/language-check`, {
    questionIds,
    change,
  });
  return response.data;
}

/** Administrator only: reopens Paper QC after Question QC has started — Question QC's reviewed work is lost. */
export async function unlockPaperQc(transactionId: string, reason: string): Promise<PaperQcData> {
  const response = await apiClient.post<PaperQcData>(`/api/v1/tenant/paper-qc/${transactionId}/unlock`, { reason });
  return response.data;
}

/** Corrects the subject chosen at Receiving Manuscript; Question QC then waits for "Relevant Questions" to run again. */
export async function changePaperSubject(transactionId: string, subjectId: string): Promise<PaperQcData> {
  const response = await apiClient.put<PaperQcData>(`/api/v1/tenant/paper-qc/${transactionId}/subject`, { subjectId });
  return response.data;
}
