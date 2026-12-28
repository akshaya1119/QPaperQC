import apiClient from './client';

export type BookletSeries = 'A' | 'B' | 'C' | 'D';

export interface CandidateFieldItem {
  id: string;
  labelEn: string;
  labelHi: string;
  fullWidth: boolean;
}

export interface InstructionItem {
  number: string;
  en: string;
  hi: string;
}

export interface CustomTextBlock {
  id: string;
  label: string;
  text: string;
  align: 'left' | 'center' | 'right';
  fontSize: number;
  bold: boolean;
}

export interface SeriesOverrides {
  bookletNumber?: string | null;
  frontInstructions?: InstructionItem[] | null;
  frontFooterNoteEn?: string | null;
  frontFooterNoteHi?: string | null;
  backInstructionsBeforeExample?: InstructionItem[] | null;
  backInstructionsAfterExample?: InstructionItem[] | null;
}

export type CoverPageKind = 'FRONT_COVER' | 'BACK_COVER' | 'INSTRUCTIONS' | 'BLANK' | 'CUSTOM' | 'EXACT_LAYOUT';

export interface HeaderLineItem {
  id: string;
  key: string;
  label: string;
  text: string;
  fontSize: number;
  bold: boolean;
  align: 'left' | 'center' | 'right';
}

export interface PositionedTextElement {
  id: string;
  x: number;
  y: number;
  w: number;
  h: number;
  pageWidth: number;
  pageHeight: number;
  text: string;
  fontSize: number;
  bold: boolean;
  italic: boolean;
  align: 'left' | 'center' | 'right';
  color: string;
  rotation: number;
}

export interface CoverPageItem {
  id: string;
  label: string;
  kind: CoverPageKind;
  showQrCode: boolean;
  showWatermark: boolean;
  showHeader: boolean;
  showCandidateBox: boolean;
  showOmrExample: boolean;
  paperCode: string;
  bookletNumberLabel: string;
  bookletNumber: string;
  examTitle: string;
  courseTitle: string;
  subjectSubtitle: string;
  seriesLabel: string;
  timeEn: string;
  timeHi: string;
  maxMarksEn: string;
  maxMarksHi: string;
  invigilatorLabelEn: string;
  invigilatorLabelHi: string;
  candidateHeadingEn: string;
  candidateHeadingHi: string;
  candidateFields: CandidateFieldItem[];
  instructionsTitleEn: string;
  instructionsTitleHi: string;
  instructionsBeforeExample: InstructionItem[];
  omrExampleTitleEn: string;
  omrExampleTitleHi: string;
  omrExampleNoteEn: string;
  omrExampleNoteHi: string;
  instructionsAfterExample: InstructionItem[];
  footerNoteEn: string;
  footerNoteHi: string;
  customBlocks: CustomTextBlock[];
  backgroundNote: string;
  backgroundImageDataUrl?: string | null;
  layoutElements?: PositionedTextElement[] | null;
  headerLines?: HeaderLineItem[] | null;
}

export interface CoverPageDesign {
  bilingual: boolean;
  showQrCode: boolean;
  paperCode: string;
  bookletNumberLabel: string;
  bookletNumber: string;
  showWatermark: boolean;
  examTitle: string;
  courseTitle: string;
  subjectSubtitle: string;
  seriesLabel: string;
  series: BookletSeries;
  availableSeries: BookletSeries[];
  timeEn: string;
  timeHi: string;
  maxMarksEn: string;
  maxMarksHi: string;
  invigilatorLabelEn: string;
  invigilatorLabelHi: string;
  candidateHeadingEn: string;
  candidateHeadingHi: string;
  candidateFields: CandidateFieldItem[];
  frontInstructionsTitleEn: string;
  frontInstructionsTitleHi: string;
  frontInstructions: InstructionItem[];
  frontFooterNoteEn: string;
  frontFooterNoteHi: string;
  frontCustomBlocks: CustomTextBlock[];
  backShowQrCode: boolean;
  backInstructionsTitleEn: string;
  backInstructionsTitleHi: string;
  backInstructionsBeforeExample: InstructionItem[];
  showOmrExample: boolean;
  omrExampleTitleEn: string;
  omrExampleTitleHi: string;
  omrExampleNoteEn: string;
  omrExampleNoteHi: string;
  backInstructionsAfterExample: InstructionItem[];
  backCustomBlocks: CustomTextBlock[];
  seriesOverrides?: Record<string, SeriesOverrides>;
  frontCoverPageCount?: number | null;
  backCoverPageCount?: number | null;
  frontPages?: CoverPageItem[] | null;
  backPages?: CoverPageItem[] | null;
}

export interface CoverTemplate {
  id: string;
  name: string;
  design: CoverPageDesign;
  createdBy: string | null;
  updatedBy: string | null;
  createdAt: string | null;
  updatedAt: string;
}

export interface ManuscriptCoverResponse {
  transactionId: string;
  saved: boolean;
  templateId: string | null;
  includeFrontCover: boolean;
  includeBackCover: boolean;
  design: CoverPageDesign;
  updatedBy: string | null;
  updatedAt: string | null;
}

export interface VariableChange {
  field: string;
  oldValue: string;
  newValue: string;
}

export interface CoverVariablesResponse {
  transactionId: string;
  code: string;
  manuscriptName: string;
  groupName: string;
  programCode: string;
  programName: string;
  subjectName: string;
  examTypeName: string;
  sessionName: string;
  durationMinutes: number | null;
  questionCount: number | null;
  tokens: Record<string, string>;
}

export interface SavedCatchCoverSummary {
  transactionId: string;
  code: string;
  manuscriptName: string;
  groupName: string;
  subjectName: string;
  paperCode: string;
  series: BookletSeries;
  bilingual: boolean;
  includeFrontCover: boolean;
  includeBackCover: boolean;
  updatedBy: string | null;
  updatedAt: string;
}

export type CoverImportTarget =
  | 'AUTO'
  | 'FRONT'
  | 'BACK'
  | 'BOTH'
  | 'FRONT_ONLY'
  | 'BACK_ONLY'
  | 'FRONT_THEN_BACK'
  | 'BACK_THEN_FRONT';

export interface CoverImportFileResponse {
  design: CoverPageDesign;
  includeFrontCover: boolean;
  includeBackCover: boolean;
  sourceType: 'PDF' | 'IDML' | string;
  pageCount: number;
  detectedBilingual: boolean;
  frontFieldsExtracted: number;
  backFieldsExtracted: number;
  warnings: string[];
  variableChanges: VariableChange[];
}

export interface CoverAdaptResponse {
  design: CoverPageDesign;
  sourceLabel: string;
  sourceTransactionId: string | null;
  templateId: string | null;
  includeFrontCover: boolean;
  includeBackCover: boolean;
  variableChanges: VariableChange[];
}

export async function listCoverTemplates(): Promise<CoverTemplate[]> {
  const res = await apiClient.get<CoverTemplate[]>('/api/v1/tenant/cover-pages/templates');
  return res.data;
}

export async function createCoverTemplate(name: string, design: CoverPageDesign): Promise<CoverTemplate> {
  const res = await apiClient.post<CoverTemplate>('/api/v1/tenant/cover-pages/templates', { name, design });
  return res.data;
}

export async function updateCoverTemplate(id: string, name: string, design: CoverPageDesign): Promise<CoverTemplate> {
  const res = await apiClient.put<CoverTemplate>(`/api/v1/tenant/cover-pages/templates/${id}`, { name, design });
  return res.data;
}

export async function deleteCoverTemplate(id: string): Promise<void> {
  await apiClient.delete(`/api/v1/tenant/cover-pages/templates/${id}`);
}

export async function listSavedCatchCovers(excludeTransactionId?: string): Promise<SavedCatchCoverSummary[]> {
  const res = await apiClient.get<SavedCatchCoverSummary[]>('/api/v1/tenant/cover-pages/saved-designs', {
    params: excludeTransactionId ? { excludeTransactionId } : undefined,
  });
  return res.data;
}

export async function getManuscriptCover(transactionId: string): Promise<ManuscriptCoverResponse> {
  const res = await apiClient.get<ManuscriptCoverResponse>(`/api/v1/tenant/master-content/${transactionId}/cover-design`);
  return res.data;
}

export async function getCatchCoverVariables(transactionId: string): Promise<CoverVariablesResponse> {
  const res = await apiClient.get<CoverVariablesResponse>(
    `/api/v1/tenant/master-content/${transactionId}/cover-design/variables`,
  );
  return res.data;
}

export async function importCoverFromFile(
  transactionId: string,
  file: File,
  target: CoverImportTarget = 'AUTO',
  applyVariables = false,
  expectedFrontCount = -1,
  expectedBackCount = -1,
  exactLayout = true,
): Promise<CoverImportFileResponse> {
  const formData = new FormData();
  formData.append('file', file);
  formData.append('target', target);
  formData.append('applyVariables', String(applyVariables));
  formData.append('expectedFrontCount', String(expectedFrontCount));
  formData.append('expectedBackCount', String(expectedBackCount));
  formData.append('exactLayout', String(exactLayout));
  const res = await apiClient.post<CoverImportFileResponse>(
    `/api/v1/tenant/master-content/${transactionId}/cover-design/import-file`,
    formData,
  );
  return res.data;
}

export async function saveCoverPageCounts(
  transactionId: string,
  frontCoverPageCount: number,
  backCoverPageCount: number,
): Promise<ManuscriptCoverResponse> {
  const res = await apiClient.put<ManuscriptCoverResponse>(
    `/api/v1/tenant/master-content/${transactionId}/cover-design/page-counts`,
    { frontCoverPageCount, backCoverPageCount },
  );
  return res.data;
}

export async function applyCoverTemplateForCatch(
  transactionId: string,
  templateId: string,
): Promise<CoverAdaptResponse> {
  const res = await apiClient.post<CoverAdaptResponse>(
    `/api/v1/tenant/master-content/${transactionId}/cover-design/apply-template/${templateId}`,
  );
  return res.data;
}

export async function importCoverFromCatch(
  transactionId: string,
  sourceTransactionId: string,
): Promise<CoverAdaptResponse> {
  const res = await apiClient.post<CoverAdaptResponse>(
    `/api/v1/tenant/master-content/${transactionId}/cover-design/import-from/${sourceTransactionId}`,
  );
  return res.data;
}

export async function saveManuscriptCover(
  transactionId: string,
  payload: {
    templateId: string | null;
    includeFrontCover: boolean;
    includeBackCover: boolean;
    design: CoverPageDesign;
  },
): Promise<ManuscriptCoverResponse> {
  const res = await apiClient.put<ManuscriptCoverResponse>(
    `/api/v1/tenant/master-content/${transactionId}/cover-design`,
    payload,
  );
  return res.data;
}

export async function deleteManuscriptCover(transactionId: string): Promise<void> {
  await apiClient.delete(`/api/v1/tenant/master-content/${transactionId}/cover-design`);
}
