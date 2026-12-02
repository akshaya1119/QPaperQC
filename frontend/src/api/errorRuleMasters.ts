import apiClient from './client';

export interface ErrorRuleMaster {
  ruleId: string;
  ruleName: string;
  description: string | null;
  severityId: string | null;
  severityName: string | null;
  severityRank: number | null;
  displayOrder: number;
  requiresParameter: boolean;
  supportsVisualVerification: boolean;
  /** Plain-language explanation of what the rule checks — from the rule's code; null if the rule
   * has no automated check yet. Shown behind the ⓘ button on Error Processing. */
  howItWorks: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface ErrorRuleMasterRequest {
  ruleName: string;
  description: string;
  severityId: string | null;
  displayOrder: number;
}

export async function listErrorRules(): Promise<ErrorRuleMaster[]> {
  const response = await apiClient.get<ErrorRuleMaster[]>('/api/v1/tenant/error-rules');
  return response.data;
}

export async function createErrorRule(request: ErrorRuleMasterRequest): Promise<ErrorRuleMaster> {
  const response = await apiClient.post<ErrorRuleMaster>('/api/v1/tenant/error-rules', request);
  return response.data;
}

export async function updateErrorRule(ruleId: string, request: ErrorRuleMasterRequest): Promise<ErrorRuleMaster> {
  const response = await apiClient.put<ErrorRuleMaster>(`/api/v1/tenant/error-rules/${ruleId}`, request);
  return response.data;
}
