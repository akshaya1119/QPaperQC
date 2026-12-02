import type { ExtractedQuestion, QuestionGroup } from '../api/manuscriptProcessing';
import { findGroup, groupRanges } from '../utils/questionGroups';
import { buildTwoColumnRows, hasLayout } from '../utils/twoColumnRows';
import MathText from './MathText';
import QuestionImageThumbnail from './QuestionImageThumbnail';
import './QuestionsTable.css';

function isBilingual(questions: ExtractedQuestion[]): boolean {
  const languages = new Set(questions.map((q) => (q.language ?? '').toUpperCase()));
  return languages.has('ENGLISH') && languages.has('HINDI');
}

/** Mirrors the backend's pairKey() (QuestionExcelExportService) so this matches the Excel layout. */
function pairKey(questionNumber: string): string {
  const digits = questionNumber.replace(/\D/g, '');
  if (digits) {
    const parsed = parseInt(digits, 10);
    return Number.isNaN(parsed) ? digits : String(parsed);
  }
  return questionNumber.trim();
}

interface PairedQuestionRow {
  key: string;
  english: ExtractedQuestion | null;
  hindi: ExtractedQuestion | null;
}

function pairQuestionsByNumber(questions: ExtractedQuestion[]): PairedQuestionRow[] {
  const english = new Map<string, ExtractedQuestion>();
  const hindi = new Map<string, ExtractedQuestion>();
  const orderedKeys: string[] = [];
  const seenKeys = new Set<string>();

  for (const q of questions) {
    const key = pairKey(q.questionNumber);
    const lang = (q.language ?? '').toUpperCase();
    if (lang === 'ENGLISH' && !english.has(key)) english.set(key, q);
    if (lang === 'HINDI' && !hindi.has(key)) hindi.set(key, q);
    if (!seenKeys.has(key)) {
      seenKeys.add(key);
      orderedKeys.push(key);
    }
  }

  return orderedKeys.map((key) => ({
    key,
    english: english.get(key) ?? null,
    hindi: hindi.get(key) ?? null,
  }));
}

function questionColumnHeaders(maxOptions: number, keyPrefix: string) {
  return (
    <>
      <th>Q#</th>
      <th>Language</th>
      <th>Question</th>
      {Array.from({ length: maxOptions }, (_, i) => (
        <th key={`${keyPrefix}-opt-${i}`}>Option {i + 1}</th>
      ))}
      <th>Correct Answer</th>
      <th>Image</th>
    </>
  );
}

function questionCells(q: ExtractedQuestion | null, maxOptions: number, keyPrefix: string, transactionId: string) {
  return (
    <>
      <td className="dashboard-page__mono">
        {q?.questionNumber ?? ''}
        {q?.groupNumber != null && <span className="questions-table__group-tag">G{q.groupNumber}</span>}
      </td>
      <td>{q ? q.language ?? '—' : ''}</td>
      <td>{q && <MathText text={q.question} />}</td>
      {Array.from({ length: maxOptions }, (_, i) => (
        <td key={`${keyPrefix}-opt-${i}`}>{q?.options[i] != null && <MathText text={q.options[i]} />}</td>
      ))}
      <td>{q ? (q.correctAnswer ? <MathText text={q.correctAnswer} /> : '—') : ''}</td>
      <td>
        {q?.hasImage && <QuestionImageThumbnail transactionId={transactionId} questionId={q.id} />}
      </td>
    </>
  );
}

/** A passage or a section's instruction (heading + text, line breaks kept), or a shared-figure
 * marker, spanning one language's columns. */
function groupCell(group: QuestionGroup | null, range: { from: string; to: string } | undefined, colSpan: number) {
  if (!group) return <td colSpan={colSpan} />;
  const label = group.kind === 'SECTION' ? 'Section' : group.kind === 'PASSAGE' ? 'Passage' : 'Shared figure';
  return (
    <td colSpan={colSpan} className="questions-table__group-cell">
      <div className="questions-table__group-label">
        G{group.groupNumber} · {label}
        {range && ` · Q${range.from}–${range.to}`}
        {group.pageNumber != null && ` · page ${group.pageNumber}`}
      </div>
      {group.heading && (
        <div className="questions-table__group-heading">
          <MathText text={group.heading} />
        </div>
      )}
      {group.kind !== 'FIGURE' ? (
        <div className="questions-table__group-passage">
          {(group.passageText ?? '').split('\n').map((line, i) => (
            <div key={i}>{line.trim() ? <MathText text={line} /> : '\u00a0'}</div>
          ))}
        </div>
      ) : (
        <div className="questions-table__group-passage">See the shared figure in the manuscript.</div>
      )}
    </td>
  );
}

/** Whether to show a group row before (passage) or after (shared figure) this question. */
function groupRowPlacement(group: QuestionGroup | null, isFirstOfGroup: boolean): 'before' | 'after' | null {
  if (!group || !isFirstOfGroup) return null;
  return group.kind === 'FIGURE' ? 'after' : 'before'; // a passage or a section's instruction comes first
}

/**
 * Renders extracted questions as a table, pairing English/Hindi side by side by question number
 * when the result is bilingual — matching the layout of the Excel export exactly.
 */
export default function QuestionsTable({
  questions,
  transactionId,
  groups = [],
}: {
  questions: ExtractedQuestion[];
  transactionId: string;
  /** Passage / shared-figure groups — a passage row is shown before its first question, a figure after it. */
  groups?: QuestionGroup[];
}) {
  const maxOptions = Math.max(4, ...questions.map((q) => q.options.length));
  const ranges = groupRanges(questions);
  const blockColumns = 5 + maxOptions;

  if (isBilingual(questions) && hasLayout(questions)) {
    // Mixed-layout paper: translated pairs side by side; single-language sections laid out as
    // printed (left-column question beside right-column question, each with its own number).
    // A group's passage goes before its FIRST question in paper order — not whichever of its
    // questions the side-by-side rows reach first (mirrors the Excel export).
    const firstOfGroup = new Map<string, ExtractedQuestion>();
    for (const q of questions) {
      const key = `${q.groupNumber}|${q.language}`;
      if (q.groupNumber != null && !firstOfGroup.has(key)) firstOfGroup.set(key, q);
    }
    const groupFor = (q: ExtractedQuestion | null): QuestionGroup | null => {
      if (!q || q.groupNumber == null || firstOfGroup.get(`${q.groupNumber}|${q.language}`) !== q) return null;
      return findGroup(groups, q.groupNumber, q.language);
    };
    const rangeOf = (g: QuestionGroup | null) => (g ? ranges.get(g.groupNumber) : undefined);
    return (
      <table className="group-table">
        <thead>
          <tr>
            <th colSpan={5 + maxOptions}>Left</th>
            <th colSpan={5 + maxOptions}>Right</th>
          </tr>
          <tr>
            {questionColumnHeaders(maxOptions, 'l')}
            {questionColumnHeaders(maxOptions, 'r')}
          </tr>
        </thead>
        <tbody>
          {buildTwoColumnRows(questions).flatMap((row, index) => {
            const leftGroup = groupFor(row.left);
            const rightGroup = groupFor(row.right);
            const before = [leftGroup && leftGroup.kind !== 'FIGURE' ? leftGroup : null, rightGroup && rightGroup.kind !== 'FIGURE' ? rightGroup : null];
            const after = [leftGroup?.kind === 'FIGURE' ? leftGroup : null, rightGroup?.kind === 'FIGURE' ? rightGroup : null];
            const groupRow = (sides: (QuestionGroup | null)[], key: string) =>
              sides[0] || sides[1] ? (
                <tr key={key} className="questions-table__group-row">
                  {groupCell(sides[0], rangeOf(sides[0]), blockColumns)}
                  {groupCell(sides[1], rangeOf(sides[1]), blockColumns)}
                </tr>
              ) : null;
            return [
              groupRow(before, `${index}-before`),
              <tr key={index}>
                {questionCells(row.left, maxOptions, `${index}-l`, transactionId)}
                {questionCells(row.right, maxOptions, `${index}-r`, transactionId)}
              </tr>,
              groupRow(after, `${index}-after`),
            ].filter(Boolean);
          })}
        </tbody>
      </table>
    );
  }

  if (isBilingual(questions)) {
    return (
      <table className="group-table">
        <thead>
          <tr>
            <th colSpan={5 + maxOptions}>English</th>
            <th colSpan={5 + maxOptions}>Hindi</th>
          </tr>
          <tr>
            {questionColumnHeaders(maxOptions, 'en')}
            {questionColumnHeaders(maxOptions, 'hi')}
          </tr>
        </thead>
        <tbody>
          {pairQuestionsByNumber(questions).flatMap((row, index, rows) => {
            const groupNumber = row.english?.groupNumber ?? row.hindi?.groupNumber ?? null;
            const previous = index > 0 ? rows[index - 1] : null;
            const previousGroup = previous ? previous.english?.groupNumber ?? previous.hindi?.groupNumber ?? null : null;
            const enGroup = groupNumber != null ? findGroup(groups, groupNumber, 'ENGLISH') : null;
            const hiGroup = groupNumber != null ? findGroup(groups, groupNumber, 'HINDI') : null;
            const placement = groupRowPlacement(enGroup ?? hiGroup, groupNumber !== previousGroup);
            const range = groupNumber != null ? ranges.get(groupNumber) : undefined;
            const groupRow = (
              <tr key={`${row.key}-group`} className="questions-table__group-row">
                {groupCell(enGroup, range, blockColumns)}
                {groupCell(hiGroup, range, blockColumns)}
              </tr>
            );
            const questionRow = (
              <tr key={row.key}>
                {questionCells(row.english, maxOptions, `${row.key}-en`, transactionId)}
                {questionCells(row.hindi, maxOptions, `${row.key}-hi`, transactionId)}
              </tr>
            );
            if (placement === 'before') return [groupRow, questionRow];
            if (placement === 'after') return [questionRow, groupRow];
            return [questionRow];
          })}
        </tbody>
      </table>
    );
  }

  return (
    <table className="group-table">
      <thead>
        <tr>{questionColumnHeaders(maxOptions, 'q')}</tr>
      </thead>
      <tbody>
        {questions.flatMap((q, index) => {
          const isFirstOfGroup = q.groupNumber != null && (index === 0 || questions[index - 1].groupNumber !== q.groupNumber);
          const group = q.groupNumber != null ? findGroup(groups, q.groupNumber, q.language) : null;
          const placement = groupRowPlacement(group, isFirstOfGroup);
          const groupRow = (
            <tr key={`${index}-group`} className="questions-table__group-row">
              {groupCell(group, q.groupNumber != null ? ranges.get(q.groupNumber) : undefined, blockColumns)}
            </tr>
          );
          const questionRow = <tr key={index}>{questionCells(q, maxOptions, `q-${index}`, transactionId)}</tr>;
          if (placement === 'before') return [groupRow, questionRow];
          if (placement === 'after') return [questionRow, groupRow];
          return [questionRow];
        })}
      </tbody>
    </table>
  );
}
