import apiClient from './client';

export interface ApiKey {
  apiKeyId: string;
  label: string;
  active: boolean;
  createdAt: string;
}

export interface GeneratedApiKey {
  apiKey: string;
  label: string;
}

export async function listApiKeys(): Promise<ApiKey[]> {
  const response = await apiClient.get<ApiKey[]>('/api/v1/tenant/settings/api-keys');
  return response.data;
}

export async function generateApiKey(label: string): Promise<GeneratedApiKey> {
  const response = await apiClient.post<GeneratedApiKey>('/api/v1/tenant/settings/api-keys', null, {
    params: label ? { label } : undefined,
  });
  return response.data;
}
