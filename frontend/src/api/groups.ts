import apiClient from './client';

export interface GroupMaster {
  groupId: string;
  groupName: string;
  groupCode: string;
  contact: string | null;
  address: string | null;
  logoUrl: string | null;
  createdAt: string;
  updatedAt: string;
}

export async function listGroups(): Promise<GroupMaster[]> {
  const response = await apiClient.get<GroupMaster[]>('/api/v1/tenant/groups');
  return response.data;
}

export async function createGroup(formData: FormData): Promise<GroupMaster> {
  const response = await apiClient.post<GroupMaster>('/api/v1/tenant/groups', formData);
  return response.data;
}

export async function updateGroup(groupId: string, formData: FormData): Promise<GroupMaster> {
  const response = await apiClient.put<GroupMaster>(`/api/v1/tenant/groups/${groupId}`, formData);
  return response.data;
}
