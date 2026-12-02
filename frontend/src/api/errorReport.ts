import apiClient from './client';

export type ErrorReportLevel = 'DOCUMENT' | 'QUESTION';

export interface ErrorReportRow {
  transactionId: string;
  programName: string;
  subjectName: string;
  manuscriptName: string;
  code: string;
  runExecutedAt: string;
  level: ErrorReportLevel;
  questionNumber: string | null;
  language: string | null;
  ruleName: string;
  category: string;
  severity: string;
  description: string | null;
  originalText: string | null;
  suggestedCorrection: string | null;
  status: string;
  pageNumber: number | null;
}

export interface ErrorReportSeverityCount {
  severity: string;
  count: number;
}

export interface ErrorReportManuscriptSummary {
  transactionId: string;
  programName: string;
  subjectName: string;
  manuscriptName: string;
  code: string;
  runExecutedAt: string;
  errorCount: number;
  severityBreakdown: ErrorReportSeverityCount[];
}

export interface ErrorReportFilters {
  programId?: string;
  subjectId?: string;
  fileName?: string;
  runFromDate?: string;
  runToDate?: string;
}

export async function getErrorReportManuscripts(filters: ErrorReportFilters): Promise<ErrorReportManuscriptSummary[]> {
  const response = await apiClient.get<ErrorReportManuscriptSummary[]>('/api/v1/tenant/reports/errors/manuscripts', {
    params: filters,
  });
  return response.data;
}

export async function getErrorReport(
  filters: ErrorReportFilters & { transactionId?: string },
): Promise<ErrorReportRow[]> {
  const response = await apiClient.get<ErrorReportRow[]>('/api/v1/tenant/reports/errors', {
    params: filters,
  });
  return response.data;
}

export interface ErrorReportExportRow {
  level: string;
  questionNumber: string | null;
  language: string | null;
  ruleName: string;
  category: string;
  severity: string;
  description: string | null;
  originalText: string | null;
  suggestedCorrection: string | null;
  status: string;
}

export interface ErrorReportExportRequest {
  manuscriptName: string;
  columns: string[];
  rows: ErrorReportExportRow[];
}

function baseFilename(manuscriptName: string): string {
  const dot = manuscriptName.lastIndexOf('.');
  return dot > 0 ? manuscriptName.slice(0, dot) : manuscriptName;
}

async function downloadExport(path: string, request: ErrorReportExportRequest, extension: string): Promise<void> {
  const response = await apiClient.post(path, request, { responseType: 'blob' });
  const url = URL.createObjectURL(response.data as Blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = `${baseFilename(request.manuscriptName)}-errors.${extension}`;
  document.body.appendChild(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(url);
}

export function exportErrorReportExcel(request: ErrorReportExportRequest): Promise<void> {
  return downloadExport('/api/v1/tenant/reports/errors/export/excel', request, 'xlsx');
}

export function exportErrorReportPdf(request: ErrorReportExportRequest): Promise<void> {
  return downloadExport('/api/v1/tenant/reports/errors/export/pdf', request, 'pdf');
}
