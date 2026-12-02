import apiClient from './client';

export interface JumblingMaster {
  /** The last content page may be in a page rule when at least this % as full as the least-filled other page. */
  lastPageFillPercent: number;
  updatedAt: string | null;
  updatedBy: string | null;
}

export async function getJumblingMaster(): Promise<JumblingMaster> {
  const response = await apiClient.get<JumblingMaster>('/api/v1/tenant/jumbling-master');
  return response.data;
}

export async function updateJumblingMaster(lastPageFillPercent: number): Promise<JumblingMaster> {
  const response = await apiClient.put<JumblingMaster>('/api/v1/tenant/jumbling-master', { lastPageFillPercent });
  return response.data;
}
