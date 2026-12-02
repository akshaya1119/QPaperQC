import platformClient from './platformClient';

export type TenantStatus = 'ACTIVE' | 'INACTIVE' | 'SUSPENDED';

export interface Tenant {
  tenantId: string;
  tenantName: string;
  dbHost: string;
  dbPort: number;
  dbName: string;
  dbUsername: string;
  startDate: string | null;
  endDate: string | null;
  status: TenantStatus;
  createdAt: string;
}

export interface UpdateTenantRequest {
  tenantName: string;
  startDate: string | null;
  endDate: string | null;
  status: TenantStatus;
}

export interface CreateTenantAdministratorRequest {
  username: string;
  email: string;
  password: string;
}

export interface TenantAdministrator {
  userId: string;
  username: string;
  email: string;
  role: string;
  active: boolean;
  createdAt: string;
}

export async function listTenants(): Promise<Tenant[]> {
  const response = await platformClient.get<Tenant[]>('/api/v1/platform/tenants');
  return response.data;
}

export async function updateTenant(tenantId: string, request: UpdateTenantRequest): Promise<Tenant> {
  const response = await platformClient.put<Tenant>(`/api/v1/platform/tenants/${tenantId}`, request);
  return response.data;
}

export async function createTenantAdministrator(
  tenantId: string,
  request: CreateTenantAdministratorRequest,
): Promise<TenantAdministrator> {
  const response = await platformClient.post<TenantAdministrator>(
    `/api/v1/platform/tenants/${tenantId}/administrators`,
    request,
  );
  return response.data;
}
