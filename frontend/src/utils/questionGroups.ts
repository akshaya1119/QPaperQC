import type { ExtractedQuestion, QuestionGroup } from '../api/manuscriptProcessing';

/** First and last question number of each group, in paper order — e.g. G1 → 41–44. */
export function groupRanges(questions: ExtractedQuestion[]): Map<number, { from: string; to: string }> {
  const ranges = new Map<number, { from: string; to: string }>();
  for (const q of questions) {
    if (q.groupNumber == null) continue;
    const range = ranges.get(q.groupNumber);
    if (range) {
      range.to = q.questionNumber;
    } else {
      ranges.set(q.groupNumber, { from: q.questionNumber, to: q.questionNumber });
    }
  }
  return ranges;
}

/** This language's copy of group n, else any copy (a monolingual paper's group may have no language). */
export function findGroup(groups: QuestionGroup[], groupNumber: number, language: string | null): QuestionGroup | null {
  const lang = (language ?? '').toUpperCase();
  return (
    groups.find((g) => g.groupNumber === groupNumber && (g.language ?? '').toUpperCase() === lang) ??
    groups.find((g) => g.groupNumber === groupNumber) ??
    null
  );
}
