import type {
  BookletSeries,
  CoverPageDesign,
  CoverPageItem,
  CustomTextBlock,
  HeaderLineItem,
  InstructionItem,
} from '../api/coverPages';

export const COVER_PAGE_W = 595;
export const COVER_PAGE_H = 842;
export const COVER_MARGIN_X = 36;
export const COVER_MARGIN_TOP = 34;
export const COVER_MARGIN_BOTTOM = 32;
export const COVER_CONTENT_W = COVER_PAGE_W - 2 * COVER_MARGIN_X; // 523px
export const COVER_USABLE_H = COVER_PAGE_H - COVER_MARGIN_TOP - COVER_MARGIN_BOTTOM; // 776px
export const COVER_COL_GAP = 16;
export const COVER_HALF_W = (COVER_CONTENT_W - COVER_COL_GAP) / 2;
export const COVER_MIN_COMPACT_SCALE = 0.72;

export function defaultHeaderLinesFromPage(item: CoverPageItem): HeaderLineItem[] {
  const lines: HeaderLineItem[] = [];
  if (item.paperCode?.trim()) {
    lines.push({
      id: 'hl-a',
      key: 'A',
      label: 'Catch / Paper Code',
      text: item.paperCode,
      fontSize: 15,
      bold: true,
      align: 'center',
    });
  }
  if (item.examTitle?.trim()) {
    lines.push({
      id: 'hl-b',
      key: 'B',
      label: 'Exam / Semester',
      text: item.examTitle,
      fontSize: 15,
      bold: true,
      align: 'center',
    });
  }
  if (item.courseTitle?.trim()) {
    lines.push({
      id: 'hl-c',
      key: 'C',
      label: 'Course / Subject',
      text: item.courseTitle,
      fontSize: 13.5,
      bold: true,
      align: 'center',
    });
  }
  if (item.subjectSubtitle?.trim()) {
    lines.push({
      id: 'hl-d',
      key: 'D',
      label: 'Paper Subtitle',
      text: item.subjectSubtitle,
      fontSize: 13,
      bold: true,
      align: 'center',
    });
  }
  return lines;
}

export function buildNp807HeaderLines(paperCode = 'B030602T', catchNo = 'NP-807'): HeaderLineItem[] {
  return [
    { id: 'np-a', key: 'A', label: 'Catch No.', text: catchNo, fontSize: 17, bold: true, align: 'center' },
    {
      id: 'np-b',
      key: 'B',
      label: 'Program & Semester',
      text: 'B.Sc./B.Com./B.A. (Major/Minor) VI Semester',
      fontSize: 14,
      bold: true,
      align: 'center',
    },
    { id: 'np-c', key: 'C', label: 'Examination & Session', text: 'Examination, May-2025', fontSize: 13.5, bold: true, align: 'center' },
    { id: 'np-d', key: 'D', label: 'Paper Code', text: `Paper Code : ${paperCode}`, fontSize: 13, bold: true, align: 'center' },
    { id: 'np-e', key: 'E', label: 'Subject', text: 'MATHEMATICS', fontSize: 13.5, bold: true, align: 'center' },
    {
      id: 'np-f',
      key: 'F',
      label: 'Paper Name / Subtitle',
      text: '(Numerical Analysis & Operations Research)',
      fontSize: 12.5,
      bold: true,
      align: 'center',
    },
  ];
}

export function makeNp807FrontPage(id: string, label: string, existing?: CoverPageItem): CoverPageItem {
  const code = existing?.paperCode?.trim() || 'B030602T';
  const catchNo = 'NP-807';
  return {
    ...(existing ?? makeBlankCoverPage(id, label, '')),
    id,
    label,
    kind: 'FRONT_COVER',
    showQrCode: false,
    showWatermark: false,
    showHeader: true,
    showCandidateBox: true,
    showOmrExample: false,
    backgroundImageDataUrl: null,
    layoutElements: [],
    seriesLabel: 'Question Booklet Series',
    bookletNumberLabel: 'Question Booklet Number',
    bookletNumber: '',
    paperCode: catchNo,
    examTitle: 'B.Sc./B.Com./B.A. (Major/Minor) VI Semester',
    courseTitle: 'MATHEMATICS',
    subjectSubtitle: '(Numerical Analysis & Operations Research)',
    headerLines: buildNp807HeaderLines(code, catchNo),
    timeEn: '[ Time : 2 Hours',
    timeHi: '[ समय : 2 घण्टे',
    maxMarksEn: '[ Maximum Marks : 75',
    maxMarksHi: '[ अधिकतम अंक : 75',
    invigilatorLabelEn: 'Signature of Invigilator',
    invigilatorLabelHi: 'कक्ष निरीक्षक के हस्ताक्षर',
    candidateHeadingEn: 'To be filled in by the candidate',
    candidateHeadingHi: 'निम्न पूर्तियाँ परीक्षार्थी स्वयं भरें)',
    candidateFields: [
      { id: 'roll-fig', labelEn: 'Roll No. (in figures)', labelHi: 'अनुक्रमांक (अंकों में)', fullWidth: false },
      { id: 'roll-words', labelEn: 'Roll No. (in words)', labelHi: 'अनुक्रमांक (शब्दों में)', fullWidth: false },
      { id: 'college', labelEn: 'Name of College', labelHi: 'कॉलेज का नाम', fullWidth: true },
    ],
    instructionsTitleEn: 'Instructions to the Examinee :',
    instructionsTitleHi: 'परीक्षार्थियों के लिए निर्देश :',
    instructionsBeforeExample: [
      {
        number: '1',
        en: 'Do not open the booklet unless you are asked to do so.',
        hi: 'प्रश्न-पुस्तिका को तब तक न खोलें जब तक आपसे कहा न जाए।',
      },
      {
        number: '2',
        en: 'The booklet contains 100 questions. Examinee is required to answer any 60 questions in the OMR Answer-Sheet provided and not in the question booklet. In case Examinee attempts more than 60 Questions, first 60 attempted questions will be evaluated. All questions carry equal marks.',
        hi: 'प्रश्न-पुस्तिका में 100 प्रश्न हैं। परीक्षार्थी को किन्हीं 60 प्रश्नों को दी गई ओएमआर आन्सर-शीट पर ही हल करना है। परीक्षार्थी द्वारा 60 से अधिक प्रश्नों को हल करने की स्थिति में, प्रथम 60 उत्तरों को ही मूल्यांकित किया जायेगा। सभी प्रश्नों के अंक समान हैं।',
      },
      {
        number: '3',
        en: 'Examine the Booklet and the OMR Answer-Sheet very carefully before you proceed. Faulty question booklet due to missing or duplicate pages/questions or having any other discrepancy should be immediately replaced.',
        hi: 'प्रश्नों के उत्तर अंकित करने से पूर्व प्रश्न-पुस्तिका तथा OMR आन्सर-शीट को सावधानीपूर्वक देख लें। दोषपूर्ण प्रश्न-पुस्तिका जिसमें कुछ भाग छपने से छूट गए हों या प्रश्न एक से अधिक बार छप गए हों या उसमें किसी अन्य प्रकार की कमी हो, उसे तुरन्त बदल लें।',
      },
    ],
    footerNoteEn: '(Remaining Instructions on last page)',
    footerNoteHi: '(शेष निर्देश अन्तिम पृष्ठ पर)',
    customBlocks: [
      {
        id: 'np-note',
        label: 'OMR Caution Note Box',
        text: 'Instructions : Examinees must carefully fill in their Roll Number, Booklet No., Booklet Series, Name of Examination, Year/Semester, Type of Exam., College Code and Catch No. at the appropriate place provided for them in the OMR Answer sheet.\nनिर्देश : परीक्षार्थियों को ओ.एम.आर. उत्तरपत्रक में निर्दिष्ट स्थान पर अपना रोल नंबर, बुकलेट नंबर, बुकलेट सीरीज, परीक्षा का नाम, वर्ष/सेमेस्टर, परीक्षा का प्रकार, कॉलेज कोड और कैच नंबर सावधानीपूर्वक भरना होगा।',
        align: 'left',
        fontSize: 9,
        bold: false,
      },
    ],
  };
}

export function isExactLayoutPage(item: CoverPageItem): boolean {
  return (
    item.kind === 'EXACT_LAYOUT' ||
    Boolean(item.backgroundImageDataUrl) ||
    Boolean(item.layoutElements && item.layoutElements.length > 0)
  );
}

export function makePageFromFrontLegacy(d: CoverPageDesign, id: string, label: string): CoverPageItem {
  return {
    id,
    label,
    kind: 'FRONT_COVER',
    showQrCode: d.showQrCode,
    showWatermark: d.showWatermark,
    showHeader: true,
    showCandidateBox: true,
    showOmrExample: false,
    paperCode: d.paperCode ?? '',
    bookletNumberLabel: d.bookletNumberLabel ?? '',
    bookletNumber: d.bookletNumber ?? '',
    examTitle: d.examTitle ?? '',
    courseTitle: d.courseTitle ?? '',
    subjectSubtitle: d.subjectSubtitle ?? '',
    seriesLabel: d.seriesLabel ?? '',
    timeEn: d.timeEn ?? '',
    timeHi: d.timeHi ?? '',
    maxMarksEn: d.maxMarksEn ?? '',
    maxMarksHi: d.maxMarksHi ?? '',
    invigilatorLabelEn: d.invigilatorLabelEn ?? '',
    invigilatorLabelHi: d.invigilatorLabelHi ?? '',
    candidateHeadingEn: d.candidateHeadingEn ?? '',
    candidateHeadingHi: d.candidateHeadingHi ?? '',
    candidateFields: [...(d.candidateFields ?? [])],
    instructionsTitleEn: d.frontInstructionsTitleEn ?? '',
    instructionsTitleHi: d.frontInstructionsTitleHi ?? '',
    instructionsBeforeExample: [...(d.frontInstructions ?? [])],
    omrExampleTitleEn: '',
    omrExampleTitleHi: '',
    omrExampleNoteEn: '',
    omrExampleNoteHi: '',
    instructionsAfterExample: [],
    footerNoteEn: d.frontFooterNoteEn ?? '',
    footerNoteHi: d.frontFooterNoteHi ?? '',
    customBlocks: [...(d.frontCustomBlocks ?? [])],
    backgroundNote: '',
  };
}

export function makePageFromBackLegacy(d: CoverPageDesign, id: string, label: string): CoverPageItem {
  return {
    id,
    label,
    kind: 'BACK_COVER',
    showQrCode: d.backShowQrCode,
    showWatermark: d.showWatermark,
    showHeader: false,
    showCandidateBox: false,
    showOmrExample: d.showOmrExample,
    paperCode: d.paperCode ?? '',
    bookletNumberLabel: d.bookletNumberLabel ?? '',
    bookletNumber: d.bookletNumber ?? '',
    examTitle: d.examTitle ?? '',
    courseTitle: d.courseTitle ?? '',
    subjectSubtitle: d.subjectSubtitle ?? '',
    seriesLabel: d.seriesLabel ?? '',
    timeEn: '',
    timeHi: '',
    maxMarksEn: '',
    maxMarksHi: '',
    invigilatorLabelEn: '',
    invigilatorLabelHi: '',
    candidateHeadingEn: '',
    candidateHeadingHi: '',
    candidateFields: [],
    instructionsTitleEn: d.backInstructionsTitleEn ?? '',
    instructionsTitleHi: d.backInstructionsTitleHi ?? '',
    instructionsBeforeExample: [...(d.backInstructionsBeforeExample ?? [])],
    omrExampleTitleEn: d.omrExampleTitleEn ?? '',
    omrExampleTitleHi: d.omrExampleTitleHi ?? '',
    omrExampleNoteEn: d.omrExampleNoteEn ?? '',
    omrExampleNoteHi: d.omrExampleNoteHi ?? '',
    instructionsAfterExample: [...(d.backInstructionsAfterExample ?? [])],
    footerNoteEn: '',
    footerNoteHi: '',
    customBlocks: [...(d.backCustomBlocks ?? [])],
    backgroundNote: '',
  };
}

export function makeBlankCoverPage(id: string, label: string, backgroundNote = ''): CoverPageItem {
  return {
    id,
    label,
    kind: 'BLANK',
    showQrCode: false,
    showWatermark: false,
    showHeader: false,
    showCandidateBox: false,
    showOmrExample: false,
    paperCode: '',
    bookletNumberLabel: '',
    bookletNumber: '',
    examTitle: '',
    courseTitle: '',
    subjectSubtitle: '',
    seriesLabel: '',
    timeEn: '',
    timeHi: '',
    maxMarksEn: '',
    maxMarksHi: '',
    invigilatorLabelEn: '',
    invigilatorLabelHi: '',
    candidateHeadingEn: '',
    candidateHeadingHi: '',
    candidateFields: [],
    instructionsTitleEn: '',
    instructionsTitleHi: '',
    instructionsBeforeExample: [],
    omrExampleTitleEn: '',
    omrExampleTitleHi: '',
    omrExampleNoteEn: '',
    omrExampleNoteHi: '',
    instructionsAfterExample: [],
    footerNoteEn: '',
    footerNoteHi: '',
    customBlocks: [],
    backgroundNote,
  };
}

function normalizePageList(
  raw: CoverPageItem[] | null | undefined,
  exactCount: number,
  front: boolean,
  fallback: CoverPageDesign,
): CoverPageItem[] {
  const count = Math.max(0, Math.floor(exactCount));
  if (count === 0) return [];
  const out: CoverPageItem[] = [];
  for (let i = 0; i < count; i++) {
    const id = `${front ? 'front' : 'back'}-${i + 1}`;
    const label = `${front ? 'Front Cover' : 'Back Cover'} ${i + 1}`;
    const existing = raw?.[i];
    if (existing) {
      out.push({
        ...existing,
        id: existing.id || id,
        label: existing.label || label,
        candidateFields: existing.candidateFields ?? [],
        instructionsBeforeExample: existing.instructionsBeforeExample ?? [],
        instructionsAfterExample: existing.instructionsAfterExample ?? [],
        customBlocks: existing.customBlocks ?? [],
      });
    } else if (i === 0) {
      out.push(front ? makePageFromFrontLegacy(fallback, id, label) : makePageFromBackLegacy(fallback, id, label));
    } else {
      out.push(makeBlankCoverPage(id, label, front ? '' : 'FOR ROUGH WORK ONLY'));
    }
  }
  return out;
}

/** Strictly ensures frontPages.length === frontCount and backPages.length === backCount. */
export function ensureCoverPageArrays(
  design: CoverPageDesign,
  frontCount: number,
  backCount: number,
): CoverPageDesign {
  const fCount = Math.max(0, Math.floor(frontCount));
  const bCount = Math.max(0, Math.floor(backCount));
  return {
    ...design,
    frontCoverPageCount: fCount,
    backCoverPageCount: bCount,
    frontPages: normalizePageList(design.frontPages, fCount, true, design),
    backPages: normalizePageList(design.backPages, bCount, false, design),
  };
}

/** Mirrors frontPages[0] and backPages[0] into legacy flat fields before persisting. */
export function syncLegacyFieldsFromPages(design: CoverPageDesign): CoverPageDesign {
  const f0 = design.frontPages?.[0];
  const b0 = design.backPages?.[0];
  return {
    ...design,
    showQrCode: f0 ? f0.showQrCode : design.showQrCode,
    showWatermark: f0 ? f0.showWatermark : b0 ? b0.showWatermark : design.showWatermark,
    paperCode: f0 ? f0.paperCode : design.paperCode,
    bookletNumberLabel: f0 ? f0.bookletNumberLabel : design.bookletNumberLabel,
    bookletNumber: f0 ? f0.bookletNumber : design.bookletNumber,
    examTitle: f0 ? f0.examTitle : design.examTitle,
    courseTitle: f0 ? f0.courseTitle : design.courseTitle,
    subjectSubtitle: f0 ? f0.subjectSubtitle : design.subjectSubtitle,
    seriesLabel: f0 ? f0.seriesLabel : design.seriesLabel,
    timeEn: f0 ? f0.timeEn : design.timeEn,
    timeHi: f0 ? f0.timeHi : design.timeHi,
    maxMarksEn: f0 ? f0.maxMarksEn : design.maxMarksEn,
    maxMarksHi: f0 ? f0.maxMarksHi : design.maxMarksHi,
    invigilatorLabelEn: f0 ? f0.invigilatorLabelEn : design.invigilatorLabelEn,
    invigilatorLabelHi: f0 ? f0.invigilatorLabelHi : design.invigilatorLabelHi,
    candidateHeadingEn: f0 ? f0.candidateHeadingEn : design.candidateHeadingEn,
    candidateHeadingHi: f0 ? f0.candidateHeadingHi : design.candidateHeadingHi,
    candidateFields: f0 ? f0.candidateFields : design.candidateFields,
    frontInstructionsTitleEn: f0 ? f0.instructionsTitleEn : design.frontInstructionsTitleEn,
    frontInstructionsTitleHi: f0 ? f0.instructionsTitleHi : design.frontInstructionsTitleHi,
    frontInstructions: f0 ? f0.instructionsBeforeExample : design.frontInstructions,
    frontFooterNoteEn: f0 ? f0.footerNoteEn : design.frontFooterNoteEn,
    frontFooterNoteHi: f0 ? f0.footerNoteHi : design.frontFooterNoteHi,
    frontCustomBlocks: f0 ? f0.customBlocks : design.frontCustomBlocks,
    backShowQrCode: b0 ? b0.showQrCode : design.backShowQrCode,
    backInstructionsTitleEn: b0 ? b0.instructionsTitleEn : design.backInstructionsTitleEn,
    backInstructionsTitleHi: b0 ? b0.instructionsTitleHi : design.backInstructionsTitleHi,
    backInstructionsBeforeExample: b0 ? b0.instructionsBeforeExample : design.backInstructionsBeforeExample,
    showOmrExample: b0 ? b0.showOmrExample : design.showOmrExample,
    omrExampleTitleEn: b0 ? b0.omrExampleTitleEn : design.omrExampleTitleEn,
    omrExampleTitleHi: b0 ? b0.omrExampleTitleHi : design.omrExampleTitleHi,
    omrExampleNoteEn: b0 ? b0.omrExampleNoteEn : design.omrExampleNoteEn,
    omrExampleNoteHi: b0 ? b0.omrExampleNoteHi : design.omrExampleNoteHi,
    backInstructionsAfterExample: b0 ? b0.instructionsAfterExample : design.backInstructionsAfterExample,
    backCustomBlocks: b0 ? b0.customBlocks : design.backCustomBlocks,
  };
}

export function adaptCoverTextForSeries(
  text: string,
  baseSeries: string,
  targetSeries: string,
  paperCode: string,
  bookletNo: string,
  header = '',
  footer = '',
): string {
  if (!text) return '';
  let out = text
    .replaceAll('{{SERIES}}', targetSeries)
    .replaceAll('{SERIES}', targetSeries)
    .replaceAll('{{HEADER}}', header)
    .replaceAll('{HEADER}', header)
    .replaceAll('{{FOOTER}}', footer)
    .replaceAll('{FOOTER}', footer)
    .replaceAll('{{PAPER_CODE}}', paperCode)
    .replaceAll('{PAPER_CODE}', paperCode)
    .replaceAll('{{BOOKLET_NO}}', bookletNo)
    .replaceAll('{BOOKLET_NO}', bookletNo);
  if (baseSeries && targetSeries.toUpperCase() !== baseSeries.toUpperCase()) {
    const escaped = baseSeries.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    out = out.replace(
      new RegExp(`\\b(question\\s+booklet\\s+series|booklet\\s+series|series|set)(\\s*[-:]?\\s*)${escaped}\\b`, 'gi'),
      `$1$2${targetSeries}`,
    );
    out = out.replace(
      new RegExp(`(सीरीज|सेट|श्रृंखला)(\\s*[-:]?\\s*)${escaped}(?![A-Za-z0-9])`, 'g'),
      `$1$2${targetSeries}`,
    );
  }
  return out;
}

export function adaptPageItemForSeries(
  item: CoverPageItem,
  design: CoverPageDesign,
  targetSeries: BookletSeries,
  index: number,
  front: boolean,
  header = '',
  footer = '',
): CoverPageItem {
  const ov = design.seriesOverrides?.[targetSeries];
  const baseSeries = design.series || 'A';
  const paperCode = item.paperCode || design.paperCode || '';
  const bookletNo =
    index === 0 && ov?.bookletNumber?.trim()
      ? ov.bookletNumber.trim()
      : item.bookletNumber || design.bookletNumber || '';
  const sub = (t: string) => adaptCoverTextForSeries(t, baseSeries, targetSeries, paperCode, bookletNo, header, footer);
  const subInst = (list: InstructionItem[]) => list.map((i) => ({ ...i, en: sub(i.en), hi: sub(i.hi) }));
  const subBlocks = (list: CustomTextBlock[]) => list.map((b) => ({ ...b, text: sub(b.text) }));

  const before =
    front && index === 0 && ov?.frontInstructions?.length
      ? ov.frontInstructions
      : !front && index === 0 && ov?.backInstructionsBeforeExample?.length
        ? ov.backInstructionsBeforeExample
        : item.instructionsBeforeExample;
  const after =
    !front && index === 0 && ov?.backInstructionsAfterExample?.length
      ? ov.backInstructionsAfterExample
      : item.instructionsAfterExample;
  const footerEn = front && index === 0 && ov?.frontFooterNoteEn?.trim() ? ov.frontFooterNoteEn : item.footerNoteEn;
  const footerHi = front && index === 0 && ov?.frontFooterNoteHi?.trim() ? ov.frontFooterNoteHi : item.footerNoteHi;

  return {
    ...item,
    paperCode: sub(item.paperCode),
    bookletNumberLabel: sub(item.bookletNumberLabel),
    bookletNumber: sub(bookletNo),
    examTitle: sub(item.examTitle),
    courseTitle: sub(item.courseTitle),
    subjectSubtitle: sub(item.subjectSubtitle),
    seriesLabel: sub(item.seriesLabel),
    timeEn: sub(item.timeEn),
    timeHi: sub(item.timeHi),
    maxMarksEn: sub(item.maxMarksEn),
    maxMarksHi: sub(item.maxMarksHi),
    invigilatorLabelEn: sub(item.invigilatorLabelEn),
    invigilatorLabelHi: sub(item.invigilatorLabelHi),
    candidateHeadingEn: sub(item.candidateHeadingEn),
    candidateHeadingHi: sub(item.candidateHeadingHi),
    instructionsTitleEn: sub(item.instructionsTitleEn),
    instructionsTitleHi: sub(item.instructionsTitleHi),
    instructionsBeforeExample: subInst(before),
    omrExampleTitleEn: sub(item.omrExampleTitleEn),
    omrExampleTitleHi: sub(item.omrExampleTitleHi),
    omrExampleNoteEn: sub(item.omrExampleNoteEn),
    omrExampleNoteHi: sub(item.omrExampleNoteHi),
    instructionsAfterExample: subInst(after),
    footerNoteEn: sub(footerEn),
    footerNoteHi: sub(footerHi),
    customBlocks: subBlocks(item.customBlocks),
    backgroundNote: sub(item.backgroundNote),
    layoutElements: (item.layoutElements ?? []).map((el) => {
      let nextText = sub(el.text);
      if (baseSeries && targetSeries.toUpperCase() !== baseSeries.toUpperCase()) {
        const trimmed = nextText.trim();
        if (trimmed.toUpperCase() === baseSeries.toUpperCase() && el.fontSize >= 18) {
          nextText = targetSeries;
        } else if (trimmed.includes(`\\${baseSeries}\\`)) {
          nextText = nextText.replaceAll(`\\${baseSeries}\\`, `\\${targetSeries}\\`);
        }
      }
      return { ...el, text: nextText };
    }),
    headerLines: (item.headerLines ?? []).map((hl) => ({ ...hl, text: sub(hl.text) })),
  };
}

function estimateBoxHeight(text: string, widthPx: number, fontSize: number, leading: number): number {
  if (!text || !text.trim()) return leading;
  const avgCharWidth = Math.max(2.5, fontSize * 0.48);
  const charsPerLine = Math.max(12, Math.floor(widthPx / avgCharWidth));
  let lines = 0;
  for (const line of text.split(/\r?\n/)) {
    lines += Math.max(1, Math.ceil(line.length / charsPerLine));
  }
  return Math.max(leading, lines * leading + 2);
}

function estimateInstructionsHeight(
  items: InstructionItem[],
  bilingual: boolean,
  fontSize: number,
  leading: number,
  scale: number,
): number {
  let h = 0;
  for (const item of items) {
    const prefix = item.number?.trim() ? `${item.number.trim()}. ` : '';
    const en = prefix + (item.en ?? '').trim();
    if (bilingual) {
      const hi = prefix + (item.hi ?? '').trim();
      h +=
        Math.max(
          estimateBoxHeight(en, COVER_HALF_W, fontSize, leading),
          estimateBoxHeight(hi, COVER_HALF_W, fontSize + 0.3, leading),
        ) +
        6 * scale;
    } else {
      h += estimateBoxHeight(en, COVER_CONTENT_W, fontSize, leading) + 6 * scale;
    }
  }
  return h;
}

export function estimateCoverPageHeight(d: CoverPageItem, bilingual: boolean, scale = 1): number {
  let h = 0;
  if (d.showQrCode || (d.bookletNumber?.trim() && d.showHeader)) {
    h += (d.showQrCode ? 60 : 28) * scale;
  }
  if (d.showHeader) {
    h += 96 * scale;
  }
  if (d.showCandidateBox) {
    h += 32 * scale;
    let candRows = 0;
    for (const f of d.candidateFields ?? []) {
      candRows += (bilingual && f.labelHi?.trim() ? 38 : 28) * scale;
    }
    h += Math.max(candRows, 118 * scale) + 12 * scale;
  }
  if (d.instructionsTitleEn?.trim() || (bilingual && d.instructionsTitleHi?.trim())) {
    h += 22 * scale;
  }
  h += estimateInstructionsHeight(d.instructionsBeforeExample ?? [], bilingual, 9.1 * scale, 12.8 * scale, scale);
  if (d.showOmrExample) {
    h += 102 * scale;
    if (d.omrExampleNoteEn?.trim() || (bilingual && d.omrExampleNoteHi?.trim())) {
      const w = bilingual ? COVER_HALF_W : COVER_CONTENT_W;
      const nEn = estimateBoxHeight(d.omrExampleNoteEn ?? '', w, 8.8 * scale, 12.0 * scale);
      const nHi = bilingual ? estimateBoxHeight(d.omrExampleNoteHi ?? '', w, 8.8 * scale, 12.0 * scale) : 0;
      h += Math.max(nEn, nHi) + 8 * scale;
    }
  }
  h += estimateInstructionsHeight(d.instructionsAfterExample ?? [], bilingual, 8.8 * scale, 12.2 * scale, scale);
  for (const b of d.customBlocks ?? []) {
    if (!b.text?.trim()) continue;
    const fs = (b.fontSize > 0 ? Math.min(28, Math.max(7, b.fontSize)) : 10) * scale;
    const ld = Math.max(fs + 3 * scale, fs * 1.3);
    h += estimateBoxHeight(b.text, COVER_CONTENT_W, fs, ld) + 6 * scale;
  }
  if (d.footerNoteEn?.trim() || (bilingual && d.footerNoteHi?.trim())) {
    h += 28 * scale;
  }
  return h;
}

export interface FlowedCoverPage {
  /** Strictly preserves original page index within the section (0..count-1). */
  sourceIndex: number;
  item: CoverPageItem;
  scale: number;
  estimatedHeight: number;
  flowedOutCount: number;
  flowedInCount: number;
  compacted: boolean;
  stillOverflows: boolean;
}

/**
 * Mirrors IdmlCoverPageBuilder.distributeOverflow: seamlessly moves overflowing instructions and
 * custom text blocks forward onto the next defined page (NEVER creates extra pages). Any page that
 * still exceeds COVER_USABLE_H is auto-compacted down to COVER_MIN_COMPACT_SCALE so nothing clips.
 */
export function layoutCoverPagesWithOverflow(pages: CoverPageItem[], bilingual: boolean): FlowedCoverPage[] {
  const working: CoverPageItem[] = pages.map((p) => ({
    ...p,
    candidateFields: [...(p.candidateFields ?? [])],
    instructionsBeforeExample: [...(p.instructionsBeforeExample ?? [])],
    instructionsAfterExample: [...(p.instructionsAfterExample ?? [])],
    customBlocks: [...(p.customBlocks ?? [])],
  }));
  const flowedOut = working.map(() => 0);
  const flowedIn = working.map(() => 0);

  for (let i = 0; i < working.length - 1; i++) {
    let cur = working[i];
    if (isExactLayoutPage(cur) || estimateCoverPageHeight(cur, bilingual, 1) <= COVER_USABLE_H) continue;
    if (isExactLayoutPage(working[i + 1])) continue;

    const curBlocks = [...cur.customBlocks];
    const curAfter = [...cur.instructionsAfterExample];
    const curBefore = [...cur.instructionsBeforeExample];

    const overflowBlocks: CustomTextBlock[] = [];
    const overflowAfter: InstructionItem[] = [];
    const overflowBefore: InstructionItem[] = [];

    while (estimateCoverPageHeight(cur, bilingual, 1) > COVER_USABLE_H) {
      if (curBlocks.length > 0) {
        overflowBlocks.unshift(curBlocks.pop()!);
      } else if (curAfter.length > 0) {
        overflowAfter.unshift(curAfter.pop()!);
      } else if (curBefore.length > 0) {
        overflowBefore.unshift(curBefore.pop()!);
      } else {
        break;
      }
      cur = {
        ...cur,
        instructionsBeforeExample: curBefore,
        instructionsAfterExample: curAfter,
        customBlocks: curBlocks,
      };
    }

    const moved = overflowBlocks.length + overflowAfter.length + overflowBefore.length;
    if (moved > 0) {
      working[i] = cur;
      flowedOut[i] += moved;
      const next = working[i + 1];
      working[i + 1] = {
        ...next,
        instructionsBeforeExample: [...overflowBefore, ...next.instructionsBeforeExample],
        instructionsAfterExample: [...overflowAfter, ...next.instructionsAfterExample],
        customBlocks: [...overflowBlocks, ...next.customBlocks],
      };
      flowedIn[i + 1] += moved;
    }
  }

  return working.map((item, idx) => {
    if (isExactLayoutPage(item)) {
      return {
        sourceIndex: idx,
        item,
        scale: 1,
        estimatedHeight: COVER_USABLE_H,
        flowedOutCount: 0,
        flowedInCount: 0,
        compacted: false,
        stillOverflows: false,
      };
    }
    const rawH = estimateCoverPageHeight(item, bilingual, 1);
    const scale = rawH > COVER_USABLE_H ? Math.max(COVER_MIN_COMPACT_SCALE, COVER_USABLE_H / rawH) : 1;
    const scaledH = estimateCoverPageHeight(item, bilingual, scale);
    return {
      sourceIndex: idx,
      item,
      scale,
      estimatedHeight: Math.round(rawH),
      flowedOutCount: flowedOut[idx],
      flowedInCount: flowedIn[idx],
      compacted: scale < 0.999,
      stillOverflows: scaledH > COVER_USABLE_H + 8,
    };
  });
}
