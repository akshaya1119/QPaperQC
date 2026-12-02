import apiClient from './client';

export type ChangeType = 'ADD' | 'EDIT' | 'DELETE';

export interface TransactionLog {
  id: string;
  entityType: string;
  recordId: string;
  changeType: ChangeType;
  beforeData: string | null;
  afterData: string | null;
  changedByUsername: string;
  changedAt: string;
}

export interface TransactionLogSearchParams {
  fromDate?: string;
  toDate?: string;
  username?: string;
  entityType?: string;
  recordId?: string;
  beforeText?: string;
  afterText?: string;
}

export async function searchTransactionLogs(params: TransactionLogSearchParams): Promise<TransactionLog[]> {
  const response = await apiClient.get<TransactionLog[]>('/api/v1/tenant/transaction-logs', { params });
  return response.data;
}

export interface TransactionLogPage {
  items: TransactionLog[];
  page: number; // 0-based
  size: number;
  totalElements: number;
  totalPages: number;
}

/** One page of the log (page is 0-based), newest first — for screens that must not load the whole log. */
export async function searchTransactionLogsPage(
  params: TransactionLogSearchParams,
  page: number,
  size: number,
): Promise<TransactionLogPage> {
  const response = await apiClient.get<TransactionLogPage>('/api/v1/tenant/transaction-logs/page', {
    params: { ...params, page, size },
  });
  return response.data;
}
