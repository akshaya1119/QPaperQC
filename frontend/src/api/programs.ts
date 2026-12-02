import apiClient from './client';

export interface ProgramMaster {
  programId: string;
  programCode: string;
  programName: string;
  groupId: string;
  groupName: string | null;
  sessionId: string;
  sessionName: string | null;
  examTypeId: string;
  examTypeName: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface ProgramMasterRequest {
  programCode: string;
  programName: string;
  groupId: string;
  sessionId: string;
  examTypeId: string;
}

export async function listPrograms(): Promise<ProgramMaster[]> {
  const response = await apiClient.get<ProgramMaster[]>('/api/v1/tenant/programs');
  return response.data;
}

export async function createProgram(request: ProgramMasterRequest): Promise<ProgramMaster> {
  const response = await apiClient.post<ProgramMaster>('/api/v1/tenant/programs', request);
  return response.data;
}

export async function updateProgram(programId: string, request: ProgramMasterRequest): Promise<ProgramMaster> {
  const response = await apiClient.put<ProgramMaster>(`/api/v1/tenant/programs/${programId}`, request);
  return response.data;
}
