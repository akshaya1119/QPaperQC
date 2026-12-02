import apiClient from './client';

export interface PaperConfigMaster {
  paperConfigId: string;
  code: string;
  configName: string;
  numberOfQuestions: number;
  numberOfOptions: number;
  paperType: string;
  field1: string | null;
  field2: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface PaperConfigMasterRequest {
  code: string;
  configName: string;
  numberOfQuestions: number;
  numberOfOptions: number;
  paperType: string;
  field1: string | null;
  field2: string | null;
}

export async function listPaperConfigs(): Promise<PaperConfigMaster[]> {
  const response = await apiClient.get<PaperConfigMaster[]>('/api/v1/tenant/paper-configs');
  return response.data;
}

export async function createPaperConfig(request: PaperConfigMasterRequest): Promise<PaperConfigMaster> {
  const response = await apiClient.post<PaperConfigMaster>('/api/v1/tenant/paper-configs', request);
  return response.data;
}

export async function updatePaperConfig(
  paperConfigId: string,
  request: PaperConfigMasterRequest,
): Promise<PaperConfigMaster> {
  const response = await apiClient.put<PaperConfigMaster>(`/api/v1/tenant/paper-configs/${paperConfigId}`, request);
  return response.data;
}
