import apiClient from './client';

/** Tokens (as the AI service counted them) and list-price cost in US dollars, for a group of AI calls. */
export interface AiUsage {
  calls: number;
  promptTokens: number;
  cachedTokens: number;
  outputTokens: number;
  thinkingTokens: number;
  totalTokens: number;
  costUsd: number;
}

export interface AiUsageReport {
  from: string;
  to: string;
  total: AiUsage;
  /** Each model used, with the list price applied (null when the price isn't known — cost then shows 0). */
  models: { model: string; usage: AiUsage; price: { input: number; cachedInput: number; output: number } | null }[];
  days: { day: string; usage: AiUsage }[];
  purposes: { purpose: string; usage: AiUsage }[];
  manuscripts: { transactionId: string | null; manuscriptName: string | null; usage: AiUsage }[];
}

/** Date and time in India time, as YYYY-MM-DDTHH:mm; `to` is not included (10:00 to 11:00 = one hour). */
export async function getAiUsageReport(from: string, to: string): Promise<AiUsageReport> {
  const response = await apiClient.get<AiUsageReport>('/api/v1/tenant/reports/ai-usage', { params: { from, to } });
  return response.data;
}
