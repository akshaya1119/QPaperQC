import apiClient from './client';

export interface ExamTypeName {
  examTypeNameId: string;
  name: string;
  createdAt: string;
  updatedAt: string;
}

export interface ExamTypeNameRequest {
  name: string;
}

export async function listExamTypeNames(): Promise<ExamTypeName[]> {
  const response = await apiClient.get<ExamTypeName[]>('/api/v1/tenant/exam-type-names');
  return response.data;
}

export async function createExamTypeName(request: ExamTypeNameRequest): Promise<ExamTypeName> {
  const response = await apiClient.post<ExamTypeName>('/api/v1/tenant/exam-type-names', request);
  return response.data;
}

export async function updateExamTypeName(examTypeNameId: string, request: ExamTypeNameRequest): Promise<ExamTypeName> {
  const response = await apiClient.put<ExamTypeName>(`/api/v1/tenant/exam-type-names/${examTypeNameId}`, request);
  return response.data;
}
