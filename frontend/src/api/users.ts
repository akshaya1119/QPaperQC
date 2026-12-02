import apiClient from './client';

export type UserRole = 'ADMINISTRATOR' | 'OPERATOR' | 'REVIEWER' | 'MANAGEMENT';

export interface TenantUser {
  userId: string;
  username: string;
  email: string;
  role: UserRole;
  active: boolean;
  createdAt: string;
}

export interface CreateUserRequest {
  username: string;
  email: string;
  password: string;
  role: UserRole;
}

export interface UpdateUserRequest {
  username: string;
  email: string;
  role: UserRole;
  active: boolean;
}

export async function listUsers(): Promise<TenantUser[]> {
  const response = await apiClient.get<TenantUser[]>('/api/v1/tenant/users');
  return response.data;
}

export async function createUser(request: CreateUserRequest): Promise<TenantUser> {
  const response = await apiClient.post<TenantUser>('/api/v1/tenant/users', request);
  return response.data;
}

export async function updateUser(userId: string, request: UpdateUserRequest): Promise<TenantUser> {
  const response = await apiClient.put<TenantUser>(`/api/v1/tenant/users/${userId}`, request);
  return response.data;
}

export async function resetUserPassword(userId: string): Promise<string> {
  const response = await apiClient.post<{ defaultPassword: string }>(`/api/v1/tenant/users/${userId}/reset-password`);
  return response.data.defaultPassword;
}
