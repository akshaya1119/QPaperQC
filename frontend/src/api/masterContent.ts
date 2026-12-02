import apiClient from './client';

export interface MasterContentBatch {
  batchId: string;
  transactionId: string;
  programId: string;
  programName: string | null;
  paperConfigId: string;
  paperConfigCode: string | null;
  paperType: string | null;
  questionCount: number;
  transferredAt: string;
  transferredBy: string;
}

export async function transferMasterContent(transactionId: string): Promise<MasterContentBatch> {
  const response = await apiClient.post<MasterContentBatch>(`/api/v1/tenant/master-content/${transactionId}/transfer`);
  return response.data;
}

export async function getLatestMasterContentBatch(transactionId: string): Promise<MasterContentBatch | null> {
  try {
    const response = await apiClient.get<MasterContentBatch>(`/api/v1/tenant/master-content/${transactionId}/latest`);
    return response.data;
  } catch (err) {
    if (typeof err === 'object' && err !== null && 'response' in err) {
      const status = (err as { response?: { status?: number } }).response?.status;
      if (status === 404) {
        return null;
      }
    }
    throw err;
  }
}
