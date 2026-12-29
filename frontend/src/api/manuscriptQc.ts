import apiClient from './client';

export type ErrorProcessingStatus = 'PENDING' | 'PARTIAL' | 'DONE';

export interface EligibleManuscript {
  transactionId: string;
  groupName: string | null;
  code: string;
  manuscriptName: string;
  subjectName: string | null;
  errorProcessingStatus: ErrorProcessingStatus;
  rulesCheckedCount: number;
  totalRulesCount: number;
}

export interface EligibleForReview {
  transactionId: string;
  programName: string | null;
  subjectName: string | null;
  code: string;
  manuscriptName: string;
  /** Question numbers that look missing (Paper QC) — null if nothing was extracted. */
  missingQuestions: number | null;
  /** Why Question QC can't be done yet (Paper QC → Error Processing → Question QC); null when it can. */
  questionQcBlockedReason: string | null;
  /** Who has the manuscript open in Paper QC or Question QC right now — null when nobody. */
  qcOpenBy: string | null;
  qcOpenScreen: string | null;
  qcOpenSince: string | null;
  /** When Question QC was completed (the manuscript went to Master Content) — null until then. */
  qcDoneAt: string | null;
}

export interface EligibleForReviewFilters {
  programId?: string;
  subjectId?: string;
  code?: string;
  fileName?: string;
}

export type QcVerdict = 'PASS' | 'FAIL' | 'NOT_AUTOMATED';

export interface QcRunRule {
  ruleId: string;
  ruleName: string;
  parameter: number | null;
  visual: boolean;
  verdict: QcVerdict;
  /** Language groups the rule examined — null for runs recorded before this was tracked. */
  languagesChecked: string[] | null;
}

export interface RuleSelection {
  ruleId: string;
  parameter: number | null;
  visual: boolean;
}

export interface QcError {
  errorId: string;
  ruleId: string;
  ruleName: string;
  questionNumber: string | null;
  questionId: string | null;
  relatedQuestionId: string | null;
  language: string | null;
  category: string;
  severity: string;
  detectedText: string | null;
  suggestedCorrection: string | null;
  description: string | null;
  expectedValue: string | null;
  actualValue: string | null;
  status: string;
}

export interface QcRun {
  runId: string;
  transactionId: string;
  executedBy: string;
  executedAt: string;
  paperConfigId: string | null;
  paperConfigCode: string | null;
  paperConfigName: string | null;
  rules: QcRunRule[];
  errors: QcError[];
}

export type QcRunStatus = 'RUNNING' | 'COMPLETED' | 'FAILED';

export interface QcCompletedRule {
  ruleName: string;
  durationMs: number;
  errorCount: number;
}

export interface QcRunProgress {
  runId: string;
  status: QcRunStatus;
  startedAt: string;
  completedRules: QcCompletedRule[];
  allRuleNames: string[];
  currentRuleName: string | null;
  currentPhase: string | null;
  totalDurationMs: number | null;
  errorMessage: string | null;
}

export async function getEligibleManuscripts(): Promise<EligibleManuscript[]> {
  const response = await apiClient.get<EligibleManuscript[]>('/api/v1/tenant/manuscript-qc/eligible');
  return response.data;
}

export async function getEligibleForReview(filters: EligibleForReviewFilters): Promise<EligibleForReview[]> {
  const response = await apiClient.get<EligibleForReview[]>('/api/v1/tenant/manuscript-qc/eligible-for-review', {
    params: filters,
  });
  return response.data;
}

export async function updateQcError(
  errorId: string,
  updates: { status?: string; suggestedCorrection?: string },
): Promise<QcError> {
  const response = await apiClient.put<QcError>(`/api/v1/tenant/manuscript-qc/errors/${errorId}`, updates);
  return response.data;
}

export async function runQcCheck(
  transactionId: string,
  paperConfigId: string | null,
  rules: RuleSelection[],
): Promise<QcRun> {
  const response = await apiClient.post<QcRun>(`/api/v1/tenant/manuscript-qc/${transactionId}/runs`, {
    paperConfigId,
    rules,
  });
  return response.data;
}

export async function getQcRunProgress(runId: string): Promise<QcRunProgress | null> {
  try {
    const response = await apiClient.get<QcRunProgress>(`/api/v1/tenant/manuscript-qc/runs/${runId}/progress`);
    return response.data;
  } catch (err) {
    if (typeof err === 'object' && err !== null && 'response' in err) {
      const status = (err as { response?: { status?: number } }).response?.status;
      if (status === 404) {
        return null;
      }
    }
    throw err;
  }
}

export async function getLatestQcRun(transactionId: string): Promise<QcRun | null> {
  try {
    const response = await apiClient.get<QcRun>(`/api/v1/tenant/manuscript-qc/${transactionId}/runs/latest`);
    return response.data;
  } catch (err) {
    if (typeof err === 'object' && err !== null && 'response' in err) {
      const status = (err as { response?: { status?: number } }).response?.status;
      if (status === 404) {
        return null;
      }
    }
    throw err;
  }
}

export async function downloadQcRunExcel(runId: string, transactionId: string): Promise<void> {
  await downloadQcRunFile(runId, 'excel', `${transactionId}-qc-errors.xlsx`);
}

/** Landscape, gridded PDF — headed by the rules processed and how long the run took. */
export async function downloadQcRunPdf(runId: string, transactionId: string): Promise<void> {
  await downloadQcRunFile(runId, 'pdf', `${transactionId}-qc-errors.pdf`);
}

async function downloadQcRunFile(runId: string, format: 'excel' | 'pdf', fileName: string): Promise<void> {
  const response = await apiClient.get(`/api/v1/tenant/manuscript-qc/runs/${runId}/${format}`, {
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

/** Whether the manuscript has gone to Master Content — or what is left before it goes automatically. */
export interface MasterCompletion {
  transferred: boolean;
  transferredAt: string | null;
  transferredBy: string | null;
  /** Transferred by the action just taken. */
  transferredNow: boolean;
  openErrors: number;
  expectedQuestions: number | null;
  foundQuestions: string | null;
  countPassed: boolean;
  remaining: string[];
  /** Questions changed in Question QC since the last error check — when everything else is done, the
   * person re-checks them or finishes, and the transfer waits for that choice. */
  editedQuestions: number;
}

/** Re-checks only the questions edited in Question QC; poll getQcRunProgress(progressId). */
export async function recheckEditedQuestions(transactionId: string): Promise<{ progressId: string; questions: number }> {
  const response = await apiClient.post<{ progressId: string; questions: number }>(
    `/api/v1/tenant/manuscript-qc/${transactionId}/recheck-edited`,
  );
  return response.data;
}

/** "I am confident — finish": the edited questions are not re-checked (recorded), then the transfer goes ahead. */
export async function finishQuestionQcConfident(transactionId: string): Promise<MasterCompletion> {
  const response = await apiClient.post<MasterCompletion>(`/api/v1/tenant/manuscript-qc/${transactionId}/finish-confident`);
  return response.data;
}

export async function getMasterCompletion(transactionId: string): Promise<MasterCompletion> {
  const response = await apiClient.get<MasterCompletion>(`/api/v1/tenant/manuscript-qc/${transactionId}/completion`);
  return response.data;
}

/** Sends a finished manuscript to Master Content (no-op unless the review is complete). */
export async function transferIfComplete(transactionId: string): Promise<MasterCompletion> {
  const response = await apiClient.post<MasterCompletion>(`/api/v1/tenant/manuscript-qc/${transactionId}/completion/transfer`);
  return response.data;
}

export interface ReviewResult {
  error: QcError;
  /** Where the correction was written into the question ("question", "option B") — null if it wasn't. */
  appliedTo: string | null;
  /** Why the correction wasn't written in, when that was asked for. */
  applyNote: string | null;
  completion: MasterCompletion | null;
  /** The question as saved, when the correction was written into it. */
  question: { id: string; question: string; options: string[] } | null;
}

/** Question QC: change an error's status and/or correction; when it ends up FIXED and
 * applyToQuestion is set, the correction is also written into the question text. */
export async function reviewQcError(
  errorId: string,
  review: { status?: string; suggestedCorrection?: string; applyToQuestion?: boolean },
): Promise<ReviewResult> {
  const response = await apiClient.put<ReviewResult>(`/api/v1/tenant/manuscript-qc/errors/${errorId}/review`, {
    status: review.status ?? null,
    suggestedCorrection: review.suggestedCorrection ?? null,
    applyToQuestion: review.applyToQuestion ?? false,
  });
  return response.data;
}

export interface QcHistoryEntry {
  at: string;
  by: string;
  text: string;
}

/** Every logged change to each of the run's errors, newest first — keyed by error id. */
export async function getQcRunHistory(runId: string): Promise<Record<string, QcHistoryEntry[]>> {
  const response = await apiClient.get<Record<string, QcHistoryEntry[]>>(`/api/v1/tenant/manuscript-qc/runs/${runId}/history`);
  return response.data;
}

/** One error's history, newest first — refreshed after reviewing that error. */
export async function getQcErrorHistory(errorId: string): Promise<QcHistoryEntry[]> {
  const response = await apiClient.get<QcHistoryEntry[]>(`/api/v1/tenant/manuscript-qc/errors/${errorId}/history`);
  return response.data;
}

/** What "Accept suggestions for N selected" did: errors Fixed with their corrections written in;
 * left open — no suggestion, or the correction couldn't be written; already closed and skipped. */
export interface AcceptSelectedResult {
  result: { fixed: number; noSuggestion: number; notWritten: number; skipped: number; failed: number; notes: string[] };
  completion: MasterCompletion;
}

/** Marks the chosen open / in-review errors Fixed and writes their suggested corrections into the questions. */
export async function acceptSelectedQcSuggestions(transactionId: string, errorIds: string[]): Promise<AcceptSelectedResult> {
  const response = await apiClient.post<AcceptSelectedResult>(
    `/api/v1/tenant/manuscript-qc/${transactionId}/accept-selected`,
    { errorIds },
  );
  return response.data;
}

/** Question QC's "Edit question": saves one copy's question text and options as typed (same number of
 * options). Not possible after transfer to Master Content. */
export async function editExtractedQuestion(
  questionId: string,
  question: string,
  options: string[],
): Promise<{ id: string; question: string; options: string[] }> {
  const response = await apiClient.put<{ id: string; question: string; options: string[] }>(
    `/api/v1/tenant/manuscript-qc/questions/${questionId}`,
    { question, options },
  );
  return response.data;
}

/** Whether Question QC may be done yet: Paper QC complete, and an error check run after its last change. */
export interface QuestionQcGate {
  allowed: boolean;
  reason: string | null;
  toFix: number | null;
}

export async function getQuestionQcGate(transactionId: string): Promise<QuestionQcGate> {
  const response = await apiClient.get<QuestionQcGate>(`/api/v1/tenant/manuscript-qc/${transactionId}/question-qc-gate`);
  return response.data;
}

export type QcScreen = 'Paper QC' | 'Question QC';

/** Opening Paper QC / Question QC (and every half minute while open): only one person works on a
 * manuscript's QC at a time. `held` false says who has it open. */
export interface QcLock {
  held: boolean;
  lockedBy: string;
  screen: QcScreen;
  since: string;
  /** Administrators may take over a manuscript someone left open. */
  canTakeOver: boolean;
}

export async function lockManuscriptQc(transactionId: string, screen: QcScreen, takeOver = false): Promise<QcLock> {
  const response = await apiClient.post<QcLock>(
    `/api/v1/tenant/manuscript-qc/${encodeURIComponent(transactionId)}/lock`, { screen, takeOver });
  return response.data;
}

/** Leaving the screen. `closing`: the tab is closing — sent so it still goes out as the page unloads. */
export function unlockManuscriptQc(transactionId: string, closing = false): void {
  const path = `/api/v1/tenant/manuscript-qc/${encodeURIComponent(transactionId)}/lock`;
  if (!closing) {
    apiClient.delete(path).catch(() => {});
    return;
  }
  const token = localStorage.getItem('jwt');
  fetch(`${apiClient.defaults.baseURL ?? ''}${path}`, {
    method: 'DELETE',
    keepalive: true,
    headers: token ? { Authorization: `Bearer ${token}` } : {},
  }).catch(() => {});
}

/** A Manuscript QC row's live status — refreshed every 30 seconds without re-running the search. */
export interface LiveStatus {
  transactionId: string;
  qcOpenBy: string | null;
  qcOpenScreen: string | null;
  qcOpenSince: string | null;
  qcDoneAt: string | null;
}

export async function getLiveStatus(transactionIds: string[]): Promise<LiveStatus[]> {
  const response = await apiClient.get<LiveStatus[]>('/api/v1/tenant/manuscript-qc/live-status', {
    params: { ids: transactionIds.join(',') },
  });
  return response.data;
}
