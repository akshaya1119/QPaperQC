import axios from 'axios';
import apiClient from './client';

export interface IdmlImportQuestionPreview {
  questionNumber: string;
  renderedHeightPoints: number;
  hasRealImage: boolean;
  imagePlacedButNotEmbedded: boolean;
}

export interface IdmlImportResult {
  actualPageCount: number;
  questions: IdmlImportQuestionPreview[];
  /** Questions on each content page as the file now stands (the reviewer may have moved some). */
  questionsPerPage: number[];
  roughWorkPages: number;
}

async function postIdml(
  transactionId: string,
  file: File,
  linkedImages: File[] | undefined,
  frontCoverPageCount: number,
  backCoverPageCount: number,
  step: 'preview' | 'confirm',
): Promise<IdmlImportResult> {
  const formData = new FormData();
  formData.append('file', file);
  (linkedImages ?? []).forEach((image) => formData.append('images', image));
  formData.append('frontCoverPageCount', String(frontCoverPageCount));
  formData.append('backCoverPageCount', String(backCoverPageCount));
  const response = await apiClient.post<IdmlImportResult>(
    `/api/v1/tenant/master-content/${transactionId}/import-idml/${step}`,
    formData,
  );
  return response.data;
}

export async function previewIdmlImport(
  transactionId: string,
  file: File,
  frontCoverPageCount: number,
  backCoverPageCount: number,
  linkedImages?: File[],
): Promise<IdmlImportResult> {
  return postIdml(transactionId, file, linkedImages, frontCoverPageCount, backCoverPageCount, 'preview');
}

export async function confirmIdmlImport(
  transactionId: string,
  file: File,
  frontCoverPageCount: number,
  backCoverPageCount: number,
  linkedImages?: File[],
): Promise<IdmlImportResult> {
  return postIdml(transactionId, file, linkedImages, frontCoverPageCount, backCoverPageCount, 'confirm');
}

export function idmlImportErrorMessage(err: unknown): string {
  if (axios.isAxiosError(err) && err.response?.data?.error) {
    return err.response.data.error as string;
  }
  return 'Could not process the file';
}
