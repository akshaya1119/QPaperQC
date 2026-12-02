import apiClient from './client';

export interface SubjectMaster {
  subjectId: string;
  subjectName: string;
  createdAt: string;
  updatedAt: string;
}

export interface SubjectMasterRequest {
  subjectName: string;
}

export async function listSubjects(): Promise<SubjectMaster[]> {
  const response = await apiClient.get<SubjectMaster[]>('/api/v1/tenant/subjects');
  return response.data;
}

export async function createSubject(request: SubjectMasterRequest): Promise<SubjectMaster> {
  const response = await apiClient.post<SubjectMaster>('/api/v1/tenant/subjects', request);
  return response.data;
}

export async function updateSubject(subjectId: string, request: SubjectMasterRequest): Promise<SubjectMaster> {
  const response = await apiClient.put<SubjectMaster>(`/api/v1/tenant/subjects/${subjectId}`, request);
  return response.data;
}
