import apiClient from './client';

/** The Dashboard's figures for a date range (whole days, both ends included). */
export interface DashboardSummary {
  from: string;
  to: string;
  /** Manuscripts whose Digital Typing finished in the range. */
  digitallyTyped: number;
  /** Manuscripts whose QC was completed (sent to Master Content) in the range. */
  qcDone: number;
  /** Errors the error checks found in the range (errors replaced by a later re-run left out). */
  errorsFound: number;
  /** Manuscripts digitally typed but QC not yet done — now, whatever the range. */
  qcPending: number;
}

/** Dates as YYYY-MM-DD. */
export async function getDashboardSummary(from: string, to: string): Promise<DashboardSummary> {
  const response = await apiClient.get<DashboardSummary>('/api/v1/tenant/dashboard/summary', { params: { from, to } });
  return response.data;
}
