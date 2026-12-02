import axios from 'axios';
import { useMemo, useState } from 'react';
import {
  updateQuestionGroups,
  type ExtractionResult,
  type QuestionGroupKind,
} from '../api/manuscriptProcessing';
import { findGroup, groupRanges } from '../utils/questionGroups';
import './QuestionGroupsEditor.css';

interface DraftText {
  language: string | null;
  heading: string;
  passageText: string;
}

interface DraftGroup {
  key: number;
  sourceGroupNumber: number | null;
  kind: QuestionGroupKind;
  from: string;
  to: string;
  texts: DraftText[];
}

function languagesOf(result: ExtractionResult): (string | null)[] {
  const seen: (string | null)[] = [];
  for (const q of result.questions) {
    if (!seen.includes(q.language)) seen.push(q.language);
  }
  return seen.length > 0 ? seen : [null];
}

function draftsFrom(result: ExtractionResult): DraftGroup[] {
  const ranges = groupRanges(result.questions);
  const numbers = Array.from(new Set(result.groups.map((g) => g.groupNumber))).sort((a, b) => a - b);
  return numbers.map((n) => {
    const any = result.groups.find((g) => g.groupNumber === n)!;
    return {
      key: n,
      sourceGroupNumber: n,
      kind: any.kind,
      from: ranges.get(n)?.from ?? '',
      to: ranges.get(n)?.to ?? '',
      // Only the languages this group is printed in — a passage in a Hindi-only section is Hindi
      // only, so its question range never reaches an English section reusing the same numbers.
      texts: result.groups
        .filter((g) => g.groupNumber === n)
        .map((g) => ({ language: g.language, heading: g.heading ?? '', passageText: g.passageText ?? '' })),
    };
  });
}

/**
 * Review of passage / shared-figure question groups — the AI suggests them during extraction; a
 * person confirms or corrects them here before they drive typesetting and jumbling (a group must
 * always move as one unit, so a missed or wrong group matters). Saving replaces the whole set.
 */
export default function QuestionGroupsEditor({
  transactionId,
  result,
  onSaved,
}: {
  transactionId: string;
  result: ExtractionResult;
  onSaved: (result: ExtractionResult) => void;
}) {
  const [editing, setEditing] = useState(false);
  const [drafts, setDrafts] = useState<DraftGroup[]>([]);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const questionNumbers = useMemo(() => {
    const numbers: string[] = [];
    for (const q of result.questions) {
      if (!numbers.includes(q.questionNumber)) numbers.push(q.questionNumber);
    }
    return numbers;
  }, [result.questions]);

  const ranges = groupRanges(result.questions);
  const groupNumbers = Array.from(new Set(result.groups.map((g) => g.groupNumber))).sort((a, b) => a - b);

  const startEditing = () => {
    setDrafts(draftsFrom(result));
    setError(null);
    setEditing(true);
  };

  const updateDraft = (key: number, change: Partial<DraftGroup>) =>
    setDrafts((prev) => prev.map((d) => (d.key === key ? { ...d, ...change } : d)));

  const toggleLanguage = (key: number, language: string | null) =>
    setDrafts((prev) =>
      prev.map((d) => {
        if (d.key !== key) return d;
        const has = d.texts.some((t) => t.language === language);
        return {
          ...d,
          texts: has
            ? d.texts.filter((t) => t.language !== language)
            : [...d.texts, { language, heading: '', passageText: '' }],
        };
      }),
    );

  const updateText = (key: number, index: number, change: Partial<DraftText>) =>
    setDrafts((prev) =>
      prev.map((d) =>
        d.key === key ? { ...d, texts: d.texts.map((t, i) => (i === index ? { ...t, ...change } : t)) } : d,
      ),
    );

  const addGroup = () =>
    setDrafts((prev) => [
      ...prev,
      {
        key: Math.max(0, ...prev.map((d) => d.key)) + 1000,
        sourceGroupNumber: null,
        kind: 'PASSAGE',
        from: '',
        to: '',
        texts: languagesOf(result).map((language) => ({ language, heading: '', passageText: '' })),
      },
    ]);

  const save = async () => {
    setError(null);
    setSaving(true);
    try {
      const saved = await updateQuestionGroups(
        transactionId,
        drafts.map((d) => ({
          sourceGroupNumber: d.sourceGroupNumber,
          kind: d.kind,
          fromQuestion: d.from,
          toQuestion: d.to,
          texts: d.texts,
        })),
      );
      onSaved(saved);
      setEditing(false);
    } catch (err) {
      setError(
        axios.isAxiosError(err) && err.response?.data?.error
          ? err.response.data.error
          : 'Could not save the question groups',
      );
    } finally {
      setSaving(false);
    }
  };

  if (!editing) {
    return (
      <div className="question-groups">
        <div className="question-groups__header">
          <h4>Question groups ({groupNumbers.length})</h4>
          <button type="button" className="login-form__toggle-password" onClick={startEditing}>
            Edit groups
          </button>
        </div>
        {groupNumbers.length === 0 ? (
          <p className="question-groups__hint">
            No passages or shared figures were found. If some questions are based on a passage, add a group so they
            stay together when jumbled.
          </p>
        ) : (
          <ul className="question-groups__list">
            {groupNumbers.map((n) => {
              const group = findGroup(result.groups, n, null)!;
              const range = ranges.get(n);
              return (
                <li key={n}>
                  <strong>G{n}</strong> · {group.kind === 'SECTION' ? 'Section' : group.kind === 'PASSAGE' ? 'Passage' : 'Shared figure'} ·{' '}
                  {result.groups
                    .filter((g) => g.groupNumber === n)
                    .map((g) => g.language ?? '—')
                    .join(' + ')}{' '}
                  ·{' '}
                  {range ? (
                    `Q${range.from}–${range.to}`
                  ) : (
                    <span className="question-groups__warning">no questions linked — please check</span>
                  )}
                  {group.pageNumber != null && ` · page ${group.pageNumber}`}
                </li>
              );
            })}
          </ul>
        )}
      </div>
    );
  }

  return (
    <div className="question-groups question-groups--editing">
      <div className="question-groups__header">
        <h4>Edit question groups</h4>
      </div>
      <p className="question-groups__hint">
        A group's questions always stay together when the paper is jumbled. A passage is shown before its questions; a
        shared figure after the first of them.
      </p>

      {drafts.map((d, index) => (
        <div key={d.key} className="question-groups__card">
          <div className="question-groups__row">
            <span className="question-groups__card-title">Group {index + 1}</span>
            <label>
              <span>Type</span>
              <select value={d.kind} onChange={(e) => updateDraft(d.key, { kind: e.target.value as QuestionGroupKind })}>
                <option value="PASSAGE">Passage</option>
                <option value="FIGURE">Shared figure</option>
                <option value="SECTION">Section (label + instruction)</option>
              </select>
            </label>
            <label>
              <span>From question</span>
              <select value={d.from} onChange={(e) => updateDraft(d.key, { from: e.target.value })}>
                <option value="">—</option>
                {questionNumbers.map((n) => (
                  <option key={n} value={n}>
                    {n}
                  </option>
                ))}
              </select>
            </label>
            <label>
              <span>To question</span>
              <select value={d.to} onChange={(e) => updateDraft(d.key, { to: e.target.value })}>
                <option value="">—</option>
                {questionNumbers.map((n) => (
                  <option key={n} value={n}>
                    {n}
                  </option>
                ))}
              </select>
            </label>
            <div className="question-groups__languages">
              <span>Languages</span>
              {languagesOf(result).map((language) => (
                <label key={language ?? 'none'} className="question-groups__language-option">
                  <input
                    type="checkbox"
                    checked={d.texts.some((t) => t.language === language)}
                    onChange={() => toggleLanguage(d.key, language)}
                  />
                  {language ?? 'Unspecified'}
                </label>
              ))}
            </div>
            <button
              type="button"
              className="question-groups__remove"
              onClick={() => setDrafts((prev) => prev.filter((x) => x.key !== d.key))}
            >
              Remove
            </button>
          </div>

          {d.texts.map((t, i) => (
            <div key={t.language ?? i} className="question-groups__text">
              {d.texts.length > 1 && <div className="question-groups__language">{t.language ?? 'Text'}</div>}
              <label>
                <span>{d.kind === 'SECTION' ? 'Section label (as printed, e.g. प्र.१ अ)' : 'Heading (as printed)'}</span>
                <input value={t.heading} onChange={(e) => updateText(d.key, i, { heading: e.target.value })} />
              </label>
              {d.kind !== 'FIGURE' && (
                <label>
                  <span>{d.kind === 'SECTION' ? 'Instruction (as printed, with marks / any N)' : 'Passage'}</span>
                  <textarea
                    rows={6}
                    value={t.passageText}
                    onChange={(e) => updateText(d.key, i, { passageText: e.target.value })}
                  />
                </label>
              )}
            </div>
          ))}
        </div>
      ))}

      {error && <p className="login-form__error">{error}</p>}

      <div className="question-groups__actions">
        <button type="button" className="login-form__toggle-password" onClick={addGroup}>
          + Add group
        </button>
        <span className="question-groups__spacer" />
        <button type="button" className="login-form__toggle-password" onClick={() => setEditing(false)} disabled={saving}>
          Cancel
        </button>
        <button type="button" className="login-form__submit" onClick={save} disabled={saving}>
          {saving ? 'Saving…' : 'Save groups'}
        </button>
      </div>
    </div>
  );
}
