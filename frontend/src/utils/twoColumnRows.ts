import type { ExtractedQuestion } from '../api/manuscriptProcessing';
import { numberKey } from './questionNumbers';

/**
 * Mirrors the backend's TwoColumnRows (used by the Excel export) so the screen matches the file:
 * a translated pair is one row (English left, Hindi right); a single-language section is laid out
 * as printed — on each page, the left column's questions beside the right column's, each keeping
 * its own number. Built from position, never by looking question numbers up (they can repeat
 * across alternative language sections).
 */
export interface TwoColumnRow {
  left: ExtractedQuestion | null;
  right: ExtractedQuestion | null;
}

export function hasLayout(questions: ExtractedQuestion[]): boolean {
  return questions.some((q) => q.layout != null);
}


function pairRows(run: ExtractedQuestion[]): TwoColumnRow[] {
  const byNumber = new Map<string, [ExtractedQuestion | null, ExtractedQuestion | null]>();
  const extra: TwoColumnRow[] = [];
  for (const q of run) {
    const key = numberKey(q.questionNumber);
    const slots = byNumber.get(key) ?? [null, null];
    byNumber.set(key, slots);
    const side = (q.language ?? '').toUpperCase() === 'HINDI' ? 1 : 0;
    if (!slots[side]) slots[side] = q;
    else if (!slots[1 - side]) slots[1 - side] = q;
    else extra.push({ left: q, right: null });
  }
  return [...Array.from(byNumber.values()).map(([left, right]) => ({ left, right })), ...extra];
}

function singleRows(run: ExtractedQuestion[]): TwoColumnRow[] {
  const rows: TwoColumnRow[] = [];
  let i = 0;
  while (i < run.length) {
    const page = run[i].pageNumber;
    let end = i;
    while (end < run.length && run[end].pageNumber === page) end++;
    const onPage = run.slice(i, end);
    const columnsKnown = onPage.every((q) => q.printColumn != null);
    const left = onPage.filter((q) => !columnsKnown || q.printColumn !== 'RIGHT');
    const right = columnsKnown ? onPage.filter((q) => q.printColumn === 'RIGHT') : [];
    for (let k = 0; k < Math.max(left.length, right.length); k++) {
      rows.push({ left: left[k] ?? null, right: right[k] ?? null });
    }
    i = end;
  }
  return rows;
}

export function buildTwoColumnRows(questions: ExtractedQuestion[]): TwoColumnRow[] {
  const rows: TwoColumnRow[] = [];
  let i = 0;
  while (i < questions.length) {
    const paired = questions[i].layout !== 'SINGLE';
    let end = i;
    while (end < questions.length && (questions[end].layout !== 'SINGLE') === paired) end++;
    const run = questions.slice(i, end);
    rows.push(...(paired ? pairRows(run) : singleRows(run)));
    i = end;
  }
  return rows;
}
