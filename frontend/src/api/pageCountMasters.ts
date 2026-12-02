import apiClient from './client';

export interface PageCountMaster {
  id: string;
  numberOfQuestions: number;
  paperType: string;
  expectedPages: number;
  questionsPerPage?: number;
  templateFilePathOneRow?: string;
  templateFilePathTwoRow?: string;
  /** Questions on each content page, page 1 first ("4,4,3"); absent: pages are filled by height. */
  pagePattern?: string;
  createdAt: string;
  updatedAt: string;
}

export interface PageCountMasterRequest {
  numberOfQuestions: number;
  paperType: string;
  expectedPages: number;
  questionsPerPage?: number;
  templateFilePathOneRow?: string;
  templateFilePathTwoRow?: string;
  /** e.g. "4,4,4,3" or "15x4, 5x3" — blank for none. */
  pagePattern?: string;
}

/** "4,4,4,3,3" -> "3×4, 2×3" — short enough for a table cell. */
export function compactPagePattern(pattern?: string | null): string {
  if (!pattern) return '';
  const pages = pattern.split(',').map((x) => x.trim()).filter(Boolean);
  const runs: string[] = [];
  let i = 0;
  while (i < pages.length) {
    let j = i;
    while (j < pages.length && pages[j] === pages[i]) j++;
    runs.push(j - i === 1 ? pages[i] : `${j - i}×${pages[i]}`);
    i = j;
  }
  return runs.join(', ');
}

/** Reads "4,4,3" or "15x4, 5x3" the way the server does — null when it can't be read. */
export function expandPagePattern(text: string): number[] | null {
  const pages: number[] = [];
  for (const part of text.split(',')) {
    const token = part.trim().toLowerCase().replace(/×/g, 'x').replace(/\s/g, '');
    if (!token) continue;
    const repeat = /^(\d+)x(\d+)$/.exec(token);
    if (repeat) {
      for (let k = 0; k < Number(repeat[1]); k++) pages.push(Number(repeat[2]));
    } else if (/^\d+$/.test(token)) {
      pages.push(Number(token));
    } else {
      return null;
    }
  }
  return pages;
}

export async function listPageCounts(): Promise<PageCountMaster[]> {
  const response = await apiClient.get<PageCountMaster[]>('/api/v1/tenant/page-counts');
  return response.data;
}

export async function createPageCount(request: PageCountMasterRequest): Promise<PageCountMaster> {
  const response = await apiClient.post<PageCountMaster>('/api/v1/tenant/page-counts', request);
  return response.data;
}

export async function updatePageCount(id: string, request: PageCountMasterRequest): Promise<PageCountMaster> {
  const response = await apiClient.put<PageCountMaster>(`/api/v1/tenant/page-counts/${id}`, request);
  return response.data;
}
