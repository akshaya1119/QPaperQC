import apiClient from './client';

export interface SessionMaster {
  sessionId: string;
  sessionName: string;
  startDate: string;
  endDate: string;
  createdAt: string;
  updatedAt: string;
}

export interface SessionMasterRequest {
  sessionName: string;
  startDate: string;
  endDate: string;
}

export async function listSessions(): Promise<SessionMaster[]> {
  const response = await apiClient.get<SessionMaster[]>('/api/v1/tenant/sessions');
  return response.data;
}

export async function createSession(request: SessionMasterRequest): Promise<SessionMaster> {
  const response = await apiClient.post<SessionMaster>('/api/v1/tenant/sessions', request);
  return response.data;
}

export async function updateSession(sessionId: string, request: SessionMasterRequest): Promise<SessionMaster> {
  const response = await apiClient.put<SessionMaster>(`/api/v1/tenant/sessions/${sessionId}`, request);
  return response.data;
}
