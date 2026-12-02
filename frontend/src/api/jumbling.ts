import axios from 'axios';
import apiClient from './client';

export const USER_DEFINED_PAGE_REORDER = 'USER_DEFINED_PAGE_REORDER';
export const USER_DEFINED_PAGE_AND_QUESTION_REORDER = 'USER_DEFINED_PAGE_AND_QUESTION_REORDER';
export const USER_DEFINED_PAGE_QUESTION_AND_OPTION_REORDER = 'USER_DEFINED_PAGE_QUESTION_AND_OPTION_REORDER';
export const AS_PER_EXCEL = 'AS_PER_EXCEL';

export interface OptionMapping {
  optionNumberInCopy: string;
  optionInMaster: string;
}

export interface QuestionMapping {
  originalQuestionNumber: string;
  newQuestionNumber: string;
  options: OptionMapping[];
  pageNumberInMaster: number;
  pageNumberInCopy: number;
}

export interface JumblingCopy {
  copyIndex: number;
  pageOrder: number[];
  questionMapping: QuestionMapping[];
  /** As Per Excel only: spacing (pt) the set was tightened to so it keeps the original page count; null if not needed. */
  tightSpacing?: number | null;
}

export interface JumblingResult {
  transactionId: string;
  logicType: string;
  positions: number[];
  questionPositions: number[];
  optionPositions: string[];
  copies: JumblingCopy[];
  acceptedBy: string | null;
  acceptedAt: string | null;
  /** Questions whose options were left in place because one of them is a Pinned Option Master phrase. */
  optionsKeptInPlace?: string[];
  /** As Per Excel only: the sheet's set name (B, C, D…) of each copy, in copy order. */
  setLabels?: string[];
  /** As Per Excel only: sets in the sheet left out because they keep the original order. */
  skippedSets?: string[];
}

export async function generateJumbling(
  transactionId: string,
  logicType: string,
  positions: number[],
  questionPositions: number[] | undefined,
  optionPositions: string[] | undefined,
  copyCount: number,
): Promise<JumblingResult> {
  const response = await apiClient.post<JumblingResult>(
    `/api/v1/tenant/master-content/${transactionId}/jumbling/generate`,
    { logicType, positions, questionPositions, optionPositions, copyCount },
  );
  return response.data;
}

/** "As Per Excel" — the sets come from an uploaded jumble chart (Question Number + Set A, Set B… columns). */
export async function generateJumblingFromExcel(
  transactionId: string,
  file: File,
  optionPositions: string[],
): Promise<JumblingResult> {
  const form = new FormData();
  form.append('file', file);
  if (optionPositions.length > 0) form.append('optionPositions', optionPositions.join(','));
  const response = await apiClient.post<JumblingResult>(
    `/api/v1/tenant/master-content/${transactionId}/jumbling/generate-from-excel`,
    form,
  );
  return response.data;
}

export async function getLatestJumbling(transactionId: string): Promise<JumblingResult | null> {
  try {
    const response = await apiClient.get<JumblingResult>(
      `/api/v1/tenant/master-content/${transactionId}/jumbling/latest`,
    );
    return response.data;
  } catch (err) {
    if (axios.isAxiosError(err) && err.response?.status === 404) {
      return null;
    }
    throw err;
  }
}

export function jumblingErrorMessage(err: unknown): string {
  if (axios.isAxiosError(err) && err.response?.data?.error) {
    return err.response.data.error as string;
  }
  return 'Could not generate jumbling';
}

export async function acceptJumbling(transactionId: string): Promise<void> {
  await apiClient.post(`/api/v1/tenant/master-content/${transactionId}/jumbling/accept`);
}

export interface CopyExportInput {
  copyIndex: number;
  filename: string;
  series: string;
  header: string;
  footer: string;
}

export interface CopyExportResult {
  copyId: string;
  copyIndex: number;
  filename: string;
  success: boolean;
  storagePath: string | null;
  error: string | null;
}

export interface JumblingExportStartResult {
  batchId: string;
  results: CopyExportResult[];
}

/** The latest export of a manuscript's jumbled copies — null if none yet. */
export interface JumblingExportSummary {
  batchId: string;
  exportedAt: string;
  exportedBy: string;
  copies: { copyId: string; copyIndex: number; filename: string; success: boolean; error: string | null }[];
}

export async function getLatestJumblingExport(transactionId: string): Promise<JumblingExportSummary | null> {
  const response = await apiClient.get<JumblingExportSummary>(
    `/api/v1/tenant/master-content/${transactionId}/jumbling/export/latest`,
  );
  return response.status === 204 ? null : response.data;
}

async function saveBlob(url: string, fileName: string): Promise<void> {
  const response = await apiClient.get(url, { responseType: 'blob' });
  const objectUrl = URL.createObjectURL(response.data as Blob);
  const link = document.createElement('a');
  link.href = objectUrl;
  link.download = fileName;
  document.body.appendChild(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(objectUrl);
}

/** One jumbled copy's IDML file. */
export async function downloadJumbledCopy(transactionId: string, copyId: string, fileName: string): Promise<void> {
  await saveBlob(`/api/v1/tenant/master-content/${transactionId}/jumbling/export/copies/${copyId}/file`, fileName);
}

/** Every saved copy of an export, as one ZIP. */
export async function downloadJumbledCopiesZip(transactionId: string, batchId: string): Promise<void> {
  await saveBlob(`/api/v1/tenant/master-content/${transactionId}/jumbling/export/batches/${batchId}/zip`,
    `${transactionId}-jumbled-copies.zip`);
}

export async function startJumblingExport(
  transactionId: string,
  destinationSubfolder: string,
  copies: CopyExportInput[],
): Promise<JumblingExportStartResult> {
  const response = await apiClient.post<JumblingExportStartResult>(
    `/api/v1/tenant/master-content/${transactionId}/jumbling/export/start`,
    { destinationSubfolder, copies },
  );
  return response.data;
}

export interface JumblingExportRow {
  copyNumber: number;
  pageNumberInCopy: string;
  positionInCopy: string;
  optionNumberInCopy: string;
  pageNumberInMaster: string;
  questionNumberInMaster: string;
  optionInMaster: string;
}

async function downloadJumblingExport(
  manuscriptName: string,
  rows: JumblingExportRow[],
  format: 'excel' | 'pdf',
  extension: string,
): Promise<void> {
  try {
    const response = await apiClient.post(
      `/api/v1/tenant/master-content/jumbling/export/${format}`,
      { manuscriptName, rows },
      { responseType: 'blob' },
    );

    const url = URL.createObjectURL(response.data as Blob);
    const link = document.createElement('a');
    link.href = url;
    const baseName = manuscriptName.includes('.') ? manuscriptName.slice(0, manuscriptName.lastIndexOf('.')) : manuscriptName;
    link.download = `${baseName}-jumbling.${extension}`;
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
  } catch (err) {
    // Same as Export to IDML: a 'blob' responseType means an error body arrives as a Blob too, not
    // parsed JSON — unwrap it so the real backend message reaches the caller.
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

export async function exportJumblingExcel(manuscriptName: string, rows: JumblingExportRow[]): Promise<void> {
  return downloadJumblingExport(manuscriptName, rows, 'excel', 'xlsx');
}

export async function exportJumblingPdf(manuscriptName: string, rows: JumblingExportRow[]): Promise<void> {
  return downloadJumblingExport(manuscriptName, rows, 'pdf', 'pdf');
}

export async function downloadAnswerKeyTemplate(transactionId: string): Promise<void> {
  const response = await apiClient.get(
    `/api/v1/tenant/master-content/${transactionId}/jumbling/answer-key/template`,
    { responseType: 'blob' },
  );
  const url = URL.createObjectURL(response.data as Blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = 'answer-key-template.csv';
  document.body.appendChild(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(url);
}

export interface AnswerKeyUploadResult {
  questionCount: number;
  uploadedBy: string;
  uploadedAt: string;
}

export async function uploadMasterKey(transactionId: string, file: File): Promise<AnswerKeyUploadResult> {
  const formData = new FormData();
  formData.append('file', file);
  const response = await apiClient.post<AnswerKeyUploadResult>(
    `/api/v1/tenant/master-content/${transactionId}/jumbling/answer-key/upload`,
    formData,
    { headers: { 'Content-Type': 'multipart/form-data' } },
  );
  return response.data;
}

export interface AnswerKeyStatus {
  uploaded: boolean;
  questionCount: number;
  uploadedBy: string | null;
  uploadedAt: string | null;
}

export async function getLatestAnswerKeyStatus(transactionId: string): Promise<AnswerKeyStatus> {
  const response = await apiClient.get<AnswerKeyStatus>(
    `/api/v1/tenant/master-content/${transactionId}/jumbling/answer-key/latest`,
  );
  return response.data;
}

export interface CopyKeyInput {
  copyIndex: number;
  filename: string;
}

export interface CopyKeyResult {
  copyIndex: number;
  filename: string;
  success: boolean;
  storagePath: string | null;
  error: string | null;
}

export interface AnswerKeyGenerateResult {
  batchId: string;
  results: CopyKeyResult[];
}

export async function generateAnswerKeys(
  transactionId: string,
  destinationSubfolder: string,
  copies: CopyKeyInput[],
): Promise<AnswerKeyGenerateResult> {
  const response = await apiClient.post<AnswerKeyGenerateResult>(
    `/api/v1/tenant/master-content/${transactionId}/jumbling/answer-key/generate`,
    { destinationSubfolder, copies },
  );
  return response.data;
}

/** What a rule is checked against: content pages (and whether the last may move), questions per page, options. */
export interface JumblingSetup {
  contentPages: number;
  lastPageMovable: boolean;
  /** Why the last page may or may not be part of the page rule — shown to the user. */
  lastPageNote: string | null;
  maxQuestionsPerPage: number;
  optionCount: number;
  /** A two-column paper: only page reordering and "As Per Excel" are offered. */
  twoColumns: boolean;
}

export async function getJumblingSetup(transactionId: string): Promise<JumblingSetup> {
  const response = await apiClient.get<JumblingSetup>(`/api/v1/tenant/master-content/${transactionId}/jumbling/setup`);
  return response.data;
}
