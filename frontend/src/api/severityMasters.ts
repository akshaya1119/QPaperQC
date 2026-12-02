import apiClient from './client';

export interface SeverityMaster {
  severityId: string;
  severityName: string;
  rank: number;
  createdAt: string;
  updatedAt: string;
}

export interface SeverityMasterRequest {
  severityName: string;
  rank: number;
}

export async function listSeverities(): Promise<SeverityMaster[]> {
  const response = await apiClient.get<SeverityMaster[]>('/api/v1/tenant/severities');
  return response.data;
}

export async function createSeverity(request: SeverityMasterRequest): Promise<SeverityMaster> {
  const response = await apiClient.post<SeverityMaster>('/api/v1/tenant/severities', request);
  return response.data;
}

export async function updateSeverity(severityId: string, request: SeverityMasterRequest): Promise<SeverityMaster> {
  const response = await apiClient.put<SeverityMaster>(`/api/v1/tenant/severities/${severityId}`, request);
  return response.data;
}
