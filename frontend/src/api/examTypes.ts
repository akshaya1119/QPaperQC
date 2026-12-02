import apiClient from './client';

export interface ExamType {
  examTypeId: string;
  examTypeName: string;
  durationMinutes: number;
  markingScheme: string;
  negativeMarking: 'Y' | 'N';
  createdAt: string;
  updatedAt: string;
}

export interface ExamTypeRequest {
  examTypeName: string;
  durationMinutes: number;
  markingScheme: string;
  negativeMarking: 'Y' | 'N';
}

export async function listExamTypes(): Promise<ExamType[]> {
  const response = await apiClient.get<ExamType[]>('/api/v1/tenant/exam-types');
  return response.data;
}

export async function createExamType(request: ExamTypeRequest): Promise<ExamType> {
  const response = await apiClient.post<ExamType>('/api/v1/tenant/exam-types', request);
  return response.data;
}

export async function updateExamType(examTypeId: string, request: ExamTypeRequest): Promise<ExamType> {
  const response = await apiClient.put<ExamType>(`/api/v1/tenant/exam-types/${examTypeId}`, request);
  return response.data;
}
