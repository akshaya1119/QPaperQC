import apiClient from './client';

export interface PinnedOptionMaster {
  pinnedOptionId: string;
  optionText: string;
  position: string;
  language: string;
  createdAt: string;
  updatedAt: string;
}

export interface PinnedOptionMasterRequest {
  optionText: string;
  position: string;
  language: string;
}

export async function listPinnedOptions(): Promise<PinnedOptionMaster[]> {
  const response = await apiClient.get<PinnedOptionMaster[]>('/api/v1/tenant/pinned-options');
  return response.data;
}

export async function createPinnedOption(request: PinnedOptionMasterRequest): Promise<PinnedOptionMaster> {
  const response = await apiClient.post<PinnedOptionMaster>('/api/v1/tenant/pinned-options', request);
  return response.data;
}

export async function updatePinnedOption(
  pinnedOptionId: string,
  request: PinnedOptionMasterRequest,
): Promise<PinnedOptionMaster> {
  const response = await apiClient.put<PinnedOptionMaster>(`/api/v1/tenant/pinned-options/${pinnedOptionId}`, request);
  return response.data;
}
