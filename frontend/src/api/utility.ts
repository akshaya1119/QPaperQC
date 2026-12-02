import apiClient from './client';

/** Must match UploadLimits.COMPRESS_PDF_MAX_BYTES on the backend. */
export const COMPRESS_PDF_MAX_MB = 100;

/** Uploads a PDF and returns the compressed copy (the original, unchanged, if it couldn't be reduced). */
export async function compressPdf(file: File, onUploadPercent: (percent: number) => void): Promise<Blob> {
  const formData = new FormData();
  formData.append('file', file);
  const response = await apiClient.post<Blob>('/api/v1/tenant/utility/compress-pdf', formData, {
    responseType: 'blob',
    onUploadProgress: (event) => {
      if (event.total) onUploadPercent(Math.round((event.loaded / event.total) * 100));
    },
  });
  return response.data;
}
