import axios from 'axios';
import { useEffect, useLayoutEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import {
  getExtractionResult,
  getManuscriptTransaction,
  type ExtractedQuestion,
  type ManuscriptProcessingTransaction,
} from '../api/manuscriptProcessing';
import {
  acceptSelectedQcSuggestions,
  downloadQcRunExcel,
  editExtractedQuestion,
  getLatestQcRun,
  getMasterCompletion,
  finishQuestionQcConfident,
  getQcRunProgress,
  recheckEditedQuestions,
  getQuestionQcGate,
  transferIfComplete,
  getQcErrorHistory,
  getQcRunHistory,
  reviewQcError,
  type QcError,
  type MasterCompletion,
  type QcHistoryEntry,
  type QcRun,
  type QuestionQcGate,
} from '../api/manuscriptQc';
import IndicTextField from '../components/IndicTextField';
import TypingChartModal from '../components/TypingChartModal';
import ManuscriptDocumentViewer, { type ManuscriptDocumentViewerHandle } from '../components/ManuscriptDocumentViewer';
import MathText from '../components/MathText';
import { keyboardFor, type Keyboard } from '../utils/indicTransliterate';
import { numberKey } from '../utils/questionNumbers';
import './QuestionQcPage.css';

type Status = 'OPEN' | 'IN_REVIEW' | 'FIXED' | 'NOT_AN_ERROR';
const STATUSES: { value: Status; label: string }[] = [
  { value: 'OPEN', label: 'Open' },
  { value: 'IN_REVIEW', label: 'In review' },
  { value: 'FIXED', label: 'Fixed' },
  { value: 'NOT_AN_ERROR', label: 'Not an error' },
];

/** Fixed, or dismissed as a false alarm — nothing left to do. */
function isClosed(status: string): boolean {
  return status === 'FIXED' || status === 'NOT_AN_ERROR';
}
const VIEWER_PREF_KEY = 'questionQc.showOriginal';
const APPLY_PREF_KEY = 'questionQc.applyToQuestion';

function readPref(key: string, fallback: boolean): boolean {
  try {
    const value = localStorage.getItem(key);
    return value == null ? fallback : value === 'true';
  } catch {
    return fallback;
  }
}

function writePref(key: string, value: boolean) {
  try {
    localStorage.setItem(key, String(value));
  } catch {
    // per-viewer convenience only
  }
}


function title(value: string | null | undefined): string {
  if (!value) return '';
  return value.charAt(0) + value.slice(1).toLowerCase();
}

function statusLabel(status: string): string {
  return STATUSES.find((s) => s.value === status)?.label ?? status;
}

/** One question as printed: a translated pair (two copies) or a single copy. */
interface Unit {
  key: string;
  label: string;
  number: string;
  copies: ExtractedQuestion[];
  page: number | null;
}

/** Groups the paper into questions as printed: a translated pair's two copies (next to each other,
 * same number, different languages) form one question, left column first. */
function buildUnits(questions: ExtractedQuestion[]): Unit[] {
  const units: Unit[] = [];
  for (let i = 0; i < questions.length; i++) {
    const q = questions[i];
    const next = questions[i + 1];
    const pair = q.layout === 'PAIRED' && next && next.layout === 'PAIRED'
      && numberKey(next.questionNumber) === numberKey(q.questionNumber) && next.language !== q.language;
    const copies = pair ? [q, next] : [q];
    if (pair) i++;
    copies.sort((a, b) => (a.printColumn === 'RIGHT' ? 1 : 0) - (b.printColumn === 'RIGHT' ? 1 : 0));
    units.push({ key: q.id, label: `Q${q.questionNumber}`, number: q.questionNumber, copies, page: q.pageNumber });
  }
  // Alternative language sections reuse numbers — tell them apart by language.
  const seen = new Map<string, number>();
  units.forEach((u) => seen.set(numberKey(u.number), (seen.get(numberKey(u.number)) ?? 0) + 1));
  units.forEach((u) => {
    if ((seen.get(numberKey(u.number)) ?? 0) > 1 && u.copies.length === 1 && u.copies[0].language) {
      u.label = `Q${u.number} ${u.copies[0].language.slice(0, 2)}`;
    }
  });
  return units;
}

/** "Question: …" / "Option B: …" — a detected text that names the part it quotes (-1 = the question). */
const LABELLED = /^(?:Question|Option ([A-Z])):\s?([\s\S]*)$/;

function labelledPart(detected: string): { part: number; text: string } | null {
  const m = LABELLED.exec(detected);
  return m ? { part: m[1] ? m[1].charCodeAt(0) - 65 : -1, text: m[2] } : null;
}

/** Splits text around the errors' detected text so each can be highlighted (exact match first,
 * then ignoring case). {@code part} is which part this text is (-1 = the question, else the option
 * index): a labelled detected text only marks its own part. Text that isn't found isn't highlighted. */
function markErrors(text: string, errors: QcError[], part: number): { text: string; error: QcError | null }[] {
  const found: { start: number; end: number; error: QcError }[] = [];
  for (const error of errors) {
    const detected = error.detectedText?.trim();
    if (!detected) continue;
    const labelled = labelledPart(detected);
    if (labelled && labelled.part !== part) continue;
    const needle = (labelled ? labelled.text : detected).trim();
    if (!needle) continue;
    let start = text.indexOf(needle);
    if (start < 0) start = text.toLowerCase().indexOf(needle.toLowerCase());
    if (start < 0) continue;
    const end = start + needle.length;
    if (found.some((f) => start < f.end && end > f.start)) continue;
    found.push({ start, end, error });
  }
  found.sort((a, b) => a.start - b.start);
  const parts: { text: string; error: QcError | null }[] = [];
  let at = 0;
  for (const f of found) {
    if (f.start > at) parts.push({ text: text.slice(at, f.start), error: null });
    parts.push({ text: text.slice(f.start, f.end), error: f.error });
    at = f.end;
  }
  if (at < text.length) parts.push({ text: text.slice(at), error: null });
  return parts;
}

function errorMessage(err: unknown, fallback: string): string {
  if (axios.isAxiosError(err) && err.response?.data?.error) return err.response.data.error;
  return fallback;
}

/**
 * Question QC — the question-level half of Manuscript QC: every error the latest error check found
 * in a question, shown in the question itself (both languages, as printed) beside the original
 * manuscript, to be reviewed one by one. Marking an error Fixed can also write its correction into
 * the question text.
 */
export default function QuestionQcPage() {
  const [searchParams] = useSearchParams();
  const transactionId = searchParams.get('transaction') ?? '';

  const [transaction, setTransaction] = useState<ManuscriptProcessingTransaction | null>(null);
  const [questions, setQuestions] = useState<ExtractedQuestion[]>([]);
  const [run, setRun] = useState<QcRun | null | undefined>(undefined);
  const [history, setHistory] = useState<Record<string, QcHistoryEntry[]>>({});
  const [loadError, setLoadError] = useState<string | null>(null);
  // Question QC comes after Paper QC and an error check that covers its changes — the server refuses
  // changes otherwise, and the screen says why instead of opening.
  const [gate, setGate] = useState<QuestionQcGate | null>(null);
  // "Accept suggestions for N selected" (Errors list) — Administrators and Operators.
  const [accepting, setAccepting] = useState(false);
  const [acceptMessage, setAcceptMessage] = useState<string | null>(null);
  // Errors the user unticked in the Errors list — every shown error is ticked unless it's in here.
  const [unticked, setUnticked] = useState<Set<string>>(new Set());
  // Sub-category filter, per rule (e.g. Grammatical Errors → Punctuation, Capitalisation); a rule
  // not in here shows all its sub-categories.
  const [onlyCategories, setOnlyCategories] = useState<Record<string, Set<string>>>({});
  const [categoryPopup, setCategoryPopup] = useState<{ rule: string; chosen: Set<string> } | null>(null);
  // "Edit question": one copy's text and options being retyped (for text no error can correct).
  const [editingCopy, setEditingCopy] = useState<{ id: string; question: string; options: string[] } | null>(null);
  const [editEnglish, setEditEnglish] = useState(false);
  const [editBusy, setEditBusy] = useState(false);
  const [editError, setEditError] = useState<string | null>(null);

  const [unitKey, setUnitKey] = useState<string | null>(null);
  const [errorId, setErrorId] = useState<string | null>(null);

  const [filtersOpen, setFiltersOpen] = useState(() => window.innerWidth >= 1400);
  const [withErrorsOnly, setWithErrorsOnly] = useState(true);
  const [hidden, setHidden] = useState<{ rule: Set<string>; language: Set<string>; status: Set<string>; severity: Set<string> }>({
    rule: new Set(), language: new Set(), status: new Set(), severity: new Set(),
  });
  const [search, setSearch] = useState('');

  const [showOriginal, setShowOriginal] = useState(() => readPref(VIEWER_PREF_KEY, true));
  const [applyToQuestion, setApplyToQuestion] = useState(() => readPref(APPLY_PREF_KEY, true));
  const [editing, setEditing] = useState(false);
  const [draft, setDraft] = useState('');
  const [typingEnglish, setTypingEnglish] = useState(false);
  const [chartKeyboard, setChartKeyboard] = useState<Keyboard | null>(null);
  const [busy, setBusy] = useState(false);
  // Re-check of questions edited in Question QC, offered once everything else is done.
  const [recheck, setRecheck] = useState<{ rule: string | null; error: string | null } | null>(null);
  const [notice, setNotice] = useState<{ text: string; warn: boolean } | null>(null);

  const [tab, setTab] = useState<'questions' | 'errors'>('questions');
  const [drawerOpen, setDrawerOpen] = useState(true);
  const [downloading, setDownloading] = useState(false);
  const [completion, setCompletion] = useState<MasterCompletion | null>(null);

  const viewerRef = useRef<ManuscriptDocumentViewerHandle>(null);
  const layoutRef = useRef<HTMLDivElement>(null);
  const [layoutHeight, setLayoutHeight] = useState<number | null>(null);

  // Fills the rest of the window, so each panel scrolls on its own and the screen doesn't.
  useLayoutEffect(() => {
    const measure = () => {
      const el = layoutRef.current;
      if (!el) return;
      setLayoutHeight(Math.max(560, Math.floor(window.innerHeight - el.getBoundingClientRect().top - 32)));
    };
    measure();
    window.addEventListener('resize', measure);
    return () => window.removeEventListener('resize', measure);
  });

  const loadHistory = (runId: string) => getQcRunHistory(runId).then(setHistory).catch(() => setHistory({}));

  const loadAll = (id: string) =>
    Promise.all([getManuscriptTransaction(id), getExtractionResult(id), getLatestQcRun(id)])
      .then(([t, extraction, latest]) => {
        setTransaction(t);
        setQuestions(extraction.questions);
        setRun(latest);
        if (latest) loadHistory(latest.runId);
      })
      .then(() => getMasterCompletion(id).then(setCompletion).catch(() => setCompletion(null)))
      .catch(() => setLoadError('Could not load this manuscript.'));

  const startRecheck = async () => {
    setRecheck({ rule: null, error: null });
    try {
      const { progressId } = await recheckEditedQuestions(transactionId);
      for (;;) {
        await new Promise((resolve) => window.setTimeout(resolve, 2000));
        const progress = await getQcRunProgress(progressId);
        if (!progress || progress.status === 'FAILED') {
          setRecheck({ rule: null, error: progress?.errorMessage ?? 'The re-check stopped — try again.' });
          return;
        }
        if (progress.status === 'COMPLETED') break;
        setRecheck({ rule: progress.currentRuleName, error: null });
      }
      await loadAll(transactionId);
      // No new errors → the manuscript completes now, as it would after its last review.
      setCompletion(await transferIfComplete(transactionId));
      setRecheck(null);
    } catch (err) {
      setRecheck({ rule: null, error: axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not re-check the edited questions.' });
    }
  };

  const finishConfident = async () => {
    setBusy(true);
    try {
      setCompletion(await finishQuestionQcConfident(transactionId));
    } finally {
      setBusy(false);
    }
  };

  useEffect(() => {
    if (!transactionId) return;
    loadAll(transactionId);
    getQuestionQcGate(transactionId).then(setGate).catch(() => setGate(null)); // the server still enforces it
  }, [transactionId]);

  const saveEditedCopy = async () => {
    if (!editingCopy) return;
    setEditBusy(true);
    setEditError(null);
    try {
      const saved = await editExtractedQuestion(editingCopy.id, editingCopy.question, editingCopy.options);
      setQuestions((all) => all.map((q) => (q.id === saved.id ? { ...q, question: saved.question, options: saved.options } : q)));
      setEditingCopy(null);
      if (run) loadHistory(run.runId);
    } catch (e) {
      setEditError(axios.isAxiosError(e) && e.response?.data?.error ? e.response.data.error : 'Could not save the question.');
    } finally {
      setEditBusy(false);
    }
  };

  /** "Accept suggestions for N selected" — the ticked, shown errors that are still Open or In review. */
  const acceptSelected = async (ids: string[]) => {
    if (!transactionId || ids.length === 0) return;
    if (
      !window.confirm(
        `Mark ${ids.length} error${ids.length === 1 ? '' : 's'} Fixed and write ${ids.length === 1 ? 'its' : 'their'} suggested corrections into the questions?\n\n`
          + 'Errors without a suggested correction, or whose correction can no longer be written, stay open.',
      )
    ) {
      return;
    }
    setAccepting(true);
    setAcceptMessage(null);
    try {
      const { result, completion: done } = await acceptSelectedQcSuggestions(transactionId, ids);
      setAcceptMessage(
        `${result.fixed} error${result.fixed === 1 ? '' : 's'} fixed — corrections written into the questions`
          + (result.noSuggestion ? ` · ${result.noSuggestion} left open (no suggested correction)` : '')
          + (result.notWritten ? ` · ${result.notWritten} left open (the correction could not be written)` : '')
          + (result.failed ? ` · ${result.failed} failed` : '')
          + (result.notes.length ? ` — ${result.notes.slice(0, 3).join('; ')}` : ''),
      );
      setCompletion(done);
      await loadAll(transactionId);
    } catch (e) {
      setAcceptMessage(axios.isAxiosError(e) && e.response?.data?.error ? e.response.data.error : 'Could not accept the suggestions.');
    } finally {
      setAccepting(false);
    }
  };

  /** Every filter back to the start: all rules, sub-categories, languages, statuses, severities; no search. */
  const resetFilters = () => {
    setHidden({ rule: new Set(), language: new Set(), status: new Set(), severity: new Set() });
    setOnlyCategories({});
    setSearch('');
    setWithErrorsOnly(true);
    setUnticked(new Set());
  };

  const units = useMemo(() => buildUnits(questions), [questions]);
  const unitOfQuestion = useMemo(() => {
    const map = new Map<string, Unit>();
    units.forEach((u) => u.copies.forEach((c) => map.set(c.id, u)));
    return map;
  }, [units]);

  // Paper-level results (e.g. Number of Questions) belong to Paper QC.
  const allErrors = useMemo(() => (run?.errors ?? []).filter((e) => e.questionId && unitOfQuestion.has(e.questionId)), [run, unitOfQuestion]);
  const facet = (pick: (e: QcError) => string) => {
    const counts = new Map<string, number>();
    allErrors.forEach((e) => counts.set(pick(e), (counts.get(pick(e)) ?? 0) + 1));
    return Array.from(counts.entries()).sort((a, b) => a[0].localeCompare(b[0]));
  };
  const langOf = (e: QcError) => e.language ?? 'Unspecified';
  const categoryOf = (e: QcError) => e.category?.trim() || 'Other';
  /** A rule's sub-categories with their counts (all of the rule's errors, whatever else is filtered). */
  const categoriesOf = (rule: string) => {
    const counts = new Map<string, number>();
    allErrors.filter((e) => e.ruleName === rule).forEach((e) => counts.set(categoryOf(e), (counts.get(categoryOf(e)) ?? 0) + 1));
    return Array.from(counts.entries()).sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0]));
  };
  const facets = [
    { key: 'rule' as const, title: 'Rule', items: facet((e) => e.ruleName) },
    { key: 'language' as const, title: 'Language', items: facet(langOf) },
    { key: 'status' as const, title: 'Status', items: facet((e) => e.status) },
    { key: 'severity' as const, title: 'Severity', items: facet((e) => e.severity) },
  ];

  const searchText = search.trim().toLowerCase();
  const unitText = (u: Unit) => u.copies.map((c) => [c.question, ...c.options].join(' ')).join(' ').toLowerCase();
  const visibleErrors = allErrors.filter((e) => {
    if (hidden.rule.has(e.ruleName) || hidden.language.has(langOf(e)) || hidden.status.has(e.status) || hidden.severity.has(e.severity)) return false;
    if (onlyCategories[e.ruleName] && !onlyCategories[e.ruleName].has(categoryOf(e))) return false;
    if (!searchText) return true;
    const u = unitOfQuestion.get(e.questionId!)!;
    return [e.ruleName, e.detectedText, e.suggestedCorrection, e.description, u.label].some((t) => t?.toLowerCase().includes(searchText))
      || unitText(u).includes(searchText);
  });
  // What "Accept suggestions for N selected" acts on: shown, ticked, still Open or In review.
  const acceptableIds = visibleErrors.filter((e) => !unticked.has(e.errorId) && !isClosed(e.status)).map((e) => e.errorId);

  const errorsOfUnit = (u: Unit, list: QcError[] = visibleErrors) => {
    const ids = new Set(u.copies.map((c) => c.id));
    return list.filter((e) => ids.has(e.questionId!));
  };
  const unitsShown = units.filter((u) => (withErrorsOnly ? errorsOfUnit(u).length > 0 : !searchText || unitText(u).includes(searchText) || errorsOfUnit(u).length > 0));

  const unit = units.find((u) => u.key === unitKey) ?? null;
  const unitErrors = unit ? errorsOfUnit(unit) : [];
  const current = allErrors.find((e) => e.errorId === errorId) ?? null;

  // Start on the first question with an error.
  useEffect(() => {
    if (unitKey || units.length === 0 || run === undefined) return;
    const first = visibleErrors[0];
    const start = first ? unitOfQuestion.get(first.questionId!)! : units[0];
    setUnitKey(start.key);
    setErrorId(first ? first.errorId : null);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [units, run]);

  const jumpTo = (page: number | null) => {
    if (page == null) return;
    window.setTimeout(() => viewerRef.current?.jumpToPage(page), showOriginal ? 0 : 400);
  };

  const selectUnit = (u: Unit, preferError?: QcError | null) => {
    setUnitKey(u.key);
    const errors = errorsOfUnit(u);
    setErrorId(preferError ? preferError.errorId : errors[0]?.errorId ?? null);
    setEditing(false);
    setNotice(null);
    jumpTo(u.page);
  };
  const selectError = (e: QcError) => {
    const u = unitOfQuestion.get(e.questionId!)!;
    if (u.key !== unitKey) {
      selectUnit(u, e);
    } else {
      setErrorId(e.errorId);
      setEditing(false);
      setNotice(null);
    }
  };

  const unitIndex = unit ? unitsShown.findIndex((u) => u.key === unit.key) : -1;
  const errorIndex = current ? unitErrors.findIndex((e) => e.errorId === current.errorId) : -1;

  const replaceError = (updated: QcError) =>
    setRun((r) => (r ? { ...r, errors: r.errors.map((e) => (e.errorId === updated.errorId ? updated : e)) } : r));

  // Paper-level errors (Paper Type, a wrong subject, numbering…) belong to no question; a person
  // decides each one, and the manuscript waits for that. "Number of Questions" is checked live in Paper QC.
  const paperErrors = (run?.errors ?? []).filter((e) => !e.questionId && e.ruleName !== 'Number of Questions');
  const [paperBusy, setPaperBusy] = useState<string | null>(null);
  const [paperError, setPaperError] = useState<string | null>(null);
  const decidePaperError = async (e: QcError, status: Status) => {
    setPaperBusy(e.errorId);
    setPaperError(null);
    try {
      const result = await reviewQcError(e.errorId, { status });
      replaceError(result.error);
      if (result.completion) setCompletion(result.completion);
    } catch (err) {
      setPaperError(axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not save.');
    } finally {
      setPaperBusy(null);
    }
  };

  // "Fixed & next" first moves to the next open error on the SAME question (2.7 per question on
  // average), so the question on screen often doesn't change and people clicked again — closing the
  // next error unread (10,901 of 18,326 saves came within 2 s, 3–7 Nov). The buttons now say where
  // they go, and stay disabled for a moment after each move so a second click can't land unseen.
  const [cooldown, setCooldown] = useState(false);
  const openOnThisQuestion = current ? unitErrors.filter((e) => e.errorId !== current.errorId && !isClosed(e.status)).length : 0;
  const nextLabel = (what: string) =>
    openOnThisQuestion > 0 ? `${what} & next (${openOnThisQuestion} more on Q${unit?.number ?? ''})` : `${what} & next question`;

  /** The first open error after the current question, in paper order (wrapping round). */
  const firstOpenAfterThisQuestion = (skip: (e: QcError) => boolean) => {
    if (!unit) return null;
    const order = unitsShown.some((u) => u.key === unit.key) ? unitsShown : units;
    const at = order.findIndex((u) => u.key === unit.key);
    const after = [...order.slice(at + 1), ...order.slice(0, Math.max(at, 0))];
    for (const u of after) {
      const open = errorsOfUnit(u).find((e) => !isClosed(e.status) && !skip(e));
      if (open) return open;
    }
    return null;
  };

  const pause = () => {
    setCooldown(true);
    window.setTimeout(() => setCooldown(false), 1000);
  };

  /** {@code forceApply}: write the correction into the question whatever the "Also change" tick says —
   * for "Use guess — I checked the scan", where writing it in is the whole point of the click. */
  const review = async (changes: { status?: Status; suggestedCorrection?: string }, thenNext = false, forceApply = false) => {
    if (!current || !run) return;
    setBusy(true);
    setNotice(null);
    try {
      // Only an error with both a detected text and a correction has anything to write in.
      const canApply = !!current.detectedText?.trim() && !!(changes.suggestedCorrection ?? current.suggestedCorrection)?.trim();
      const result = await reviewQcError(current.errorId, {
        ...changes,
        applyToQuestion: changes.status === 'FIXED' && (applyToQuestion || forceApply) && canApply,
      });
      replaceError(result.error);
      if (result.completion) setCompletion(result.completion);
      const saved = result.question;
      if (saved) {
        setQuestions((all) => all.map((q) => (q.id === saved.id ? { ...q, question: saved.question, options: saved.options } : q)));
      } else if (result.appliedTo) {
        setQuestions((await getExtractionResult(transactionId)).questions);
      }
      const reviewedId = current.errorId;
      getQcErrorHistory(reviewedId).then((entries) => setHistory((h) => ({ ...h, [reviewedId]: entries }))).catch(() => {});
      if (thenNext) {
        // Another open error on this same question first (either copy); only when it has none left,
        // the next question in paper order that still has an open error.
        const stillOpen = (e: QcError) => e.errorId !== current.errorId && !isClosed(e.status);
        const here = unitErrors.findIndex((e) => e.errorId === current.errorId);
        const nextHere = [...unitErrors.slice(here + 1), ...unitErrors.slice(0, Math.max(here, 0))].find(stillOpen);
        const next = nextHere ?? firstOpenAfterThisQuestion((e) => e.errorId === current.errorId);
        if (next) {
          selectError(next);
          pause();
        }
      }
      // After moving on, so the note about the error just fixed stays visible.
      const prefix = thenNext ? `Q${current.questionNumber}: ` : '';
      if (result.appliedTo) setNotice({ text: `${prefix}${prefix ? 'c' : 'C'}orrection written into the ${result.appliedTo}.`, warn: false });
      else if (result.applyNote) setNotice({ text: prefix + result.applyNote, warn: true });
      return true;
    } catch (err) {
      setNotice({ text: errorMessage(err, 'Could not save the review.'), warn: true });
      return false;
    } finally {
      setBusy(false);
    }
  };

  const saveCorrection = async () => {
    if (await review({ suggestedCorrection: draft })) setEditing(false);
  };

  const toggleHidden = (key: keyof typeof hidden, value: string) =>
    setHidden((h) => {
      const next = new Set(h[key]);
      if (next.has(value)) next.delete(value);
      else next.add(value);
      return { ...h, [key]: next };
    });

  const setViewer = (show: boolean) => {
    setShowOriginal(show);
    writePref(VIEWER_PREF_KEY, show);
  };

  const download = async () => {
    if (!run) return;
    setDownloading(true);
    try {
      await downloadQcRunExcel(run.runId, transactionId);
    } finally {
      setDownloading(false);
    }
  };

  if (!transactionId) {
    return (
      <p className="group-search-results__empty">
        No manuscript chosen. <Link to="/manuscript-qc">Go to Manuscript QC</Link> and click "Question QC" on a manuscript.
      </p>
    );
  }
  if (loadError) return <p className="login-form__error">{loadError}</p>;
  if (gate && !gate.allowed) {
    return (
      <div className="question-qc">
        <Link to="/manuscript-qc" className="question-qc__back">← Manuscript QC</Link>
        <p className="question-qc__blocked">{gate.reason}</p>
        <p className="group-search-results__empty">
          The order is: <Link to={`/paper-qc?transaction=${encodeURIComponent(transactionId)}`}>Paper QC</Link> →{' '}
          <Link to="/error-processing">Error Processing</Link> → Question QC.
        </p>
      </div>
    );
  }
  if (run === undefined || !transaction) return <p className="group-search-results__empty">Loading…</p>;
  if (run === null) {
    return (
      <div className="question-qc">
        <Link to="/manuscript-qc" className="question-qc__back">← Manuscript QC</Link>
        <p className="group-search-results__empty">No error check has been run on this manuscript yet — run one on Error Processing first.</p>
      </div>
    );
  }

  const count = (status: Status) => allErrors.filter((e) => e.status === status).length;
  const statusCls = (status: string) => `question-qc__status question-qc__status--${status.toLowerCase()}`;

  const renderText = (text: string, errors: QcError[], part: number): ReactNode => (
    <span>
      {markErrors(text, errors, part).map((part, i) =>
        part.error ? (
          <mark
            key={i}
            className={`question-qc__mark${part.error.status === 'FIXED' ? ' question-qc__mark--fixed' : part.error.status === 'NOT_AN_ERROR' ? ' question-qc__mark--dismissed' : ''}${current?.errorId === part.error.errorId ? ' question-qc__mark--active' : ''}`}
            onClick={() => selectError(part.error!)}
            title={part.error.ruleName}
          >
            <MathText text={part.text} />
          </mark>
        ) : (
          <MathText key={i} text={part.text} />
        ),
      )}
    </span>
  );

  const errorKeyboard = current ? keyboardFor(current.language) : 'ENGLISH';

  return (
    <div className="question-qc">
      <div className="question-qc__head">
        <Link to="/manuscript-qc" className="question-qc__back">← Manuscript QC</Link>
        {(() => {
          // One line: the file name, then the details (cut short with … if the window is narrow; all of it on hover).
          const details = `${[transaction.programName, transaction.subjectName, transaction.code].filter(Boolean).join(' · ')}`
            + ` · Error check of ${new Date(run.executedAt).toLocaleString()} by ${run.executedBy}`
            + (run.paperConfigCode ? ` · Paper Config ${run.paperConfigCode}` : '');
          return (
            <div className="question-qc__meta" title={`${transaction.originalFileName} — ${details}`}>
              <strong>{transaction.originalFileName}</strong>
              <span>{details}</span>
            </div>
          );
        })()}
        <label className="question-qc__search">
          <span aria-hidden="true">⌕</span>
          <input placeholder="Search errors, questions…" value={search} onChange={(e) => setSearch(e.target.value)} />
        </label>
        <div className="question-qc__counts">
          <div><strong className="question-qc__count--open">{count('OPEN')}</strong><span>Open</span></div>
          <div><strong className="question-qc__count--review">{count('IN_REVIEW')}</strong><span>In review</span></div>
          <div><strong className="question-qc__count--fixed">{count('FIXED')}</strong><span>Fixed</span></div>
          <div><strong className="question-qc__count--dismissed">{count('NOT_AN_ERROR')}</strong><span>Not an error</span></div>
        </div>
        <button type="button" className="question-qc__outline" onClick={download} disabled={downloading}>
          {downloading ? 'Downloading…' : 'Download Excel'}
        </button>
      </div>
      {acceptMessage && (
        <div className="question-qc__completion" role="status">
          <span>{acceptMessage}</span>
        </div>
      )}

      {categoryPopup && (() => {
        const items = categoriesOf(categoryPopup.rule);
        const choose = (chosen: Set<string>) => {
          setOnlyCategories((all) => {
            const next = { ...all };
            if (chosen.size === 0 || chosen.size === items.length) delete next[categoryPopup.rule];
            else next[categoryPopup.rule] = chosen;
            return next;
          });
          setCategoryPopup(null);
        };
        const toggle = (c: string) => setCategoryPopup((p) => {
          if (!p) return p;
          const next = new Set(p.chosen);
          if (next.has(c)) next.delete(c);
          else next.add(c);
          return { ...p, chosen: next };
        });
        return (
          <div className="modal-backdrop" onClick={() => setCategoryPopup(null)}>
            <div className="modal question-qc__category-popup" onClick={(ev) => ev.stopPropagation()} role="dialog" aria-label="Sub-categories">
              <div className="modal__header">
                <h2>{categoryPopup.rule}</h2>
                <button type="button" className="modal__close" onClick={() => setCategoryPopup(null)} aria-label="Close">×</button>
              </div>
              <p className="modal__hint">Tick the sub-categories to show — or click a name to show only that one.</p>
              <div className="question-qc__category-list">
                {items.map(([c, n]) => (
                  <div key={c} className="question-qc__category-row">
                    <input type="checkbox" checked={categoryPopup.chosen.has(c)} onChange={() => toggle(c)} aria-label={c} />
                    <button type="button" className="question-qc__category-name" onClick={() => choose(new Set([c]))}>{c}</button>
                    <span className="question-qc__check-count">{n}</span>
                  </div>
                ))}
              </div>
              <div className="question-qc__row-end">
                <button type="button" className="question-qc__small" onClick={() => setCategoryPopup({ ...categoryPopup, chosen: new Set(items.map(([c]) => c)) })}>All</button>
                <button type="button" className="question-qc__small" onClick={() => setCategoryPopup({ ...categoryPopup, chosen: new Set() })}>None</button>
                <button
                  type="button"
                  className="question-qc__primary question-qc__primary--small"
                  onClick={() => choose(categoryPopup.chosen)}
                  disabled={categoryPopup.chosen.size === 0}
                >
                  Show selected
                </button>
              </div>
            </div>
          </div>
        );
      })()}

      {paperErrors.length > 0 && (
        <section className="question-qc__paper-errors" aria-label="Paper-level errors">
          <h2>
            Paper-level errors ({paperErrors.filter((e) => !isClosed(e.status)).length} of {paperErrors.length} to decide)
          </h2>
          <p>
            These are about the whole paper, not one question. You are the final judge: mark each one Fixed (after
            correcting it — e.g. the subject in Paper QC) or Not an error. The manuscript goes to Master Content only
            once each is decided.
          </p>
          <ul>
            {paperErrors.map((e) => (
              <li key={e.errorId} className={isClosed(e.status) ? 'is-closed' : ''}>
                <div>
                  <strong>{e.ruleName}{e.language ? ` · ${e.language}` : ''}</strong> — {e.description}
                  {e.ruleName === 'Relevant Questions' && !isClosed(e.status) && (
                    <> <Link to={`/paper-qc?transaction=${encodeURIComponent(transactionId)}`}>Change subject in Paper QC</Link></>
                  )}
                </div>
                <div className="question-qc__paper-error-actions">
                  <span className="question-qc__mono">{e.status === 'NOT_AN_ERROR' ? 'Not an error' : e.status === 'FIXED' ? 'Fixed' : 'Open'}</span>
                  {!completion?.transferred && (
                    <>
                      <button type="button" className="question-qc__outline" disabled={paperBusy !== null || e.status === 'FIXED'}
                        onClick={() => decidePaperError(e, 'FIXED')}>Fixed</button>
                      <button type="button" className="question-qc__outline" disabled={paperBusy !== null || e.status === 'NOT_AN_ERROR'}
                        onClick={() => decidePaperError(e, 'NOT_AN_ERROR')}>Not an error</button>
                    </>
                  )}
                </div>
              </li>
            ))}
          </ul>
          {paperError && <p className="login-form__error">{paperError}</p>}
        </section>
      )}

      {completion && (
        <div className={`question-qc__completion${completion.transferred ? ' is-done' : ''}`} role="status">
          {completion.transferred ? (
            <span>
              <strong>{completion.transferredNow ? 'Review complete — sent to Master Content.' : 'In Master Content.'}</strong>{' '}
              Transferred{completion.transferredAt ? ` on ${new Date(completion.transferredAt).toLocaleString()}` : ''}
              {completion.transferredBy ? ` by ${completion.transferredBy}` : ''} — all questions, with and without errors.
              Questions can no longer be changed here.
            </span>
          ) : completion.editedQuestions > 0 && completion.openErrors === 0 && completion.countPassed ? (
            <span className="question-qc__completion-row">
              <span>
                <strong>Every error is reviewed.</strong>{' '}
                {completion.editedQuestions} question{completion.editedQuestions === 1 ? ' was' : 's were'} edited here in
                Question QC. Re-check {completion.editedQuestions === 1 ? 'it' : 'them'} before finishing, or finish if you
                are confident of your changes.
                {recheck && !recheck.error && <> Re-checking{recheck.rule ? ` — ${recheck.rule}` : ''}…</>}
              </span>
              <button type="button" className="question-qc__primary question-qc__primary--small"
                disabled={busy || (recheck !== null && !recheck.error)} onClick={startRecheck}>
                Re-check {completion.editedQuestions} edited question{completion.editedQuestions === 1 ? '' : 's'}
              </button>
              <button type="button" className="question-qc__outline"
                disabled={busy || (recheck !== null && !recheck.error)} onClick={finishConfident}>
                I am confident — finish
              </button>
              {recheck?.error && <span className="login-form__error">{recheck.error}</span>}
            </span>
          ) : completion.remaining.length === 0 ? (
            <span className="question-qc__completion-row">
              <span><strong>Review complete</strong> — every error is Fixed and the question count matches.</span>
              <button
                type="button"
                className="question-qc__primary question-qc__primary--small"
                disabled={busy}
                onClick={async () => {
                  setBusy(true);
                  try {
                    setCompletion(await transferIfComplete(transactionId));
                  } finally {
                    setBusy(false);
                  }
                }}
              >
                Send to Master Content now
              </button>
            </span>
          ) : (
            <span>
              <strong>Goes to Master Content automatically when finished.</strong> Still to do: {completion.remaining.join(' · ')}.
            </span>
          )}
        </div>
      )}

      <div className="question-qc__layout" ref={layoutRef} style={layoutHeight ? { height: layoutHeight } : undefined}>
        {filtersOpen ? (
          <aside className="question-qc__filters" aria-label="Filters">
            <div className="question-qc__panel-head">
              <span className="question-qc__label">Filters</span>
              <button type="button" className="question-qc__icon" onClick={() => setFiltersOpen(false)} aria-label="Collapse filters">‹</button>
            </div>
            <div className="question-qc__filter-block">
              <span className="question-qc__label">Question</span>
              <div className="question-qc__toggle">
                <button type="button" className={withErrorsOnly ? 'is-on' : ''} onClick={() => setWithErrorsOnly(true)}>With errors</button>
                <button type="button" className={!withErrorsOnly ? 'is-on' : ''} onClick={() => setWithErrorsOnly(false)}>All</button>
              </div>
              <div className="question-qc__chips">
                {unitsShown.map((u) => {
                  const errors = errorsOfUnit(u);
                  const open = errors.filter((e) => !isClosed(e.status)).length;
                  const cls = u.key === unitKey ? 'is-current' : open ? 'has-open' : errors.length ? 'all-fixed' : '';
                  return (
                    <button key={u.key} type="button" className={`question-qc__chip ${cls}`} onClick={() => selectUnit(u)}>
                      {u.label}{errors.length ? ` (${open})` : ''}
                    </button>
                  );
                })}
              </div>
              <span className="question-qc__hint">(n) = errors still to fix · teal = all fixed</span>
            </div>
            {facets.map((f) => (
              <div key={f.key} className="question-qc__filter-block">
                {f.key === 'rule' ? (
                  <div className="question-qc__filter-head">
                    <span className="question-qc__label">{f.title}</span>
                    <button type="button" className="question-qc__reset" onClick={resetFilters} title="Clear every filter and the search">
                      Reset
                    </button>
                  </div>
                ) : (
                  <span className="question-qc__label">{f.title}</span>
                )}
                {f.items.map(([value, n]) => (
                  <div key={value}>
                    <label className="question-qc__check">
                      <input type="checkbox" checked={!hidden[f.key].has(value)} onChange={() => toggleHidden(f.key, value)} />
                      <span>{f.key === 'status' ? statusLabel(value) : f.key === 'language' ? title(value) : value}</span>
                      {f.key === 'rule' ? (
                        <button
                          type="button"
                          className="question-qc__check-count question-qc__count-button"
                          title="Show this rule's sub-categories"
                          onClick={(ev) => {
                            ev.preventDefault();
                            const all = categoriesOf(value).map(([c]) => c);
                            setCategoryPopup({ rule: value, chosen: new Set(onlyCategories[value] ?? all) });
                          }}
                        >
                          {n}
                        </button>
                      ) : (
                        <span className="question-qc__check-count">{n}</span>
                      )}
                    </label>
                    {f.key === 'rule' && onlyCategories[value] && (
                      <div className="question-qc__subfilter">
                        Only: {Array.from(onlyCategories[value]).join(', ')}
                        <button
                          type="button"
                          aria-label="Show all sub-categories"
                          onClick={() => setOnlyCategories((all) => {
                            const next = { ...all };
                            delete next[value];
                            return next;
                          })}
                        >
                          ×
                        </button>
                      </div>
                    )}
                  </div>
                ))}
              </div>
            ))}
          </aside>
        ) : (
          <button type="button" className="question-qc__rail" onClick={() => setFiltersOpen(true)} aria-label="Show filters">
            <span aria-hidden="true">›</span>
            <span className="question-qc__rail-text">Filters</span>
          </button>
        )}

        <div className="question-qc__centre">
          <div className="question-qc__work">
            {showOriginal ? (
              <section className="question-qc__viewer" aria-label="Original manuscript">
                <div className="question-qc__panel-head">
                  <span className="question-qc__label">Original{unit?.page ? ` · page ${unit.page}` : ''}</span>
                  <button type="button" className="question-qc__small" onClick={() => setViewer(false)}>Hide</button>
                </div>
                <div className="question-qc__viewer-body">
                  <ManuscriptDocumentViewer ref={viewerRef} transactionId={transactionId} />
                </div>
              </section>
            ) : (
              <button type="button" className="question-qc__rail question-qc__rail--accent" onClick={() => setViewer(true)} aria-label="Show original manuscript">
                <span aria-hidden="true">›</span>
                <span className="question-qc__rail-text">Show original manuscript</span>
              </button>
            )}

            <section className="question-qc__preview" aria-label="Question">
              <div className="question-qc__panel-head question-qc__panel-head--bar">
                <span className="question-qc__label">Question</span>
                <button type="button" className="question-qc__small" disabled={unitIndex <= 0} onClick={() => selectUnit(unitsShown[unitIndex - 1])}>← Prev</button>
                <strong className="question-qc__mono">{unit?.label ?? '—'}</strong>
                <span className="question-qc__hint">{unitIndex + 1} of {unitsShown.length}</span>
                <button type="button" className="question-qc__small" disabled={unitIndex < 0 || unitIndex >= unitsShown.length - 1} onClick={() => selectUnit(unitsShown[unitIndex + 1])}>Next →</button>
                <span className="question-qc__spacer" />
                <span className="question-qc__hint">Error</span>
                <button type="button" className="question-qc__icon" disabled={errorIndex <= 0} onClick={() => selectError(unitErrors[errorIndex - 1])} aria-label="Previous error">‹</button>
                <span className="question-qc__hint">{unitErrors.length ? `${errorIndex + 1}/${unitErrors.length}` : '0/0'}</span>
                <button type="button" className="question-qc__icon" disabled={errorIndex < 0 || errorIndex >= unitErrors.length - 1} onClick={() => selectError(unitErrors[errorIndex + 1])} aria-label="Next error">›</button>
              </div>
              <div className="question-qc__preview-body">
                {unit ? (
                  <div className="question-qc__question">
                    <div className="question-qc__question-head">
                      <strong>Question {unit.number}</strong>
                      <span className="question-qc__pill">
                        {unit.copies.length > 1 ? 'Translated pair' : unit.copies[0].layout === 'SINGLE' ? 'Printed once' : 'Question'}
                        {unit.page ? ` · page ${unit.page}` : ''}
                        {unit.copies[0].groupNumber != null ? ` · group G${unit.copies[0].groupNumber}` : ''}
                      </span>
                      <span className="question-qc__spacer" />
                      <span className="question-qc__hint">Click a highlight to open its error</span>
                    </div>
                    <div className="question-qc__copies">
                      {unit.copies.map((c) => {
                        const errors = unitErrors.filter((e) => e.questionId === c.id);
                        return (
                          <div key={c.id} className="question-qc__copy" lang={c.language === 'HINDI' ? 'hi' : undefined}>
                            <div className="question-qc__label question-qc__copy-head">
                              <span>{title(c.language) || 'Question'}{c.printColumn ? ` · ${c.printColumn.toLowerCase()} column` : ''}</span>
                              {!completion?.transferred && editingCopy?.id !== c.id && (
                                <button
                                  type="button"
                                  className="question-qc__small"
                                  onClick={() => {
                                    setEditError(null);
                                    setEditEnglish(false);
                                    setEditingCopy({ id: c.id, question: c.question, options: [...c.options] });
                                  }}
                                >
                                  ✎ Edit question
                                </button>
                              )}
                            </div>
                            {editingCopy?.id === c.id ? (
                              <div className="question-qc__edit">
                                <IndicTextField
                                  multiline
                                  rows={3}
                                  value={editingCopy.question}
                                  onChange={(v) => setEditingCopy({ ...editingCopy, question: v })}
                                  keyboard={editEnglish ? 'ENGLISH' : keyboardFor(c.language)}
                                  nativeDigits={false}
                                  onToggleEnglish={() => setEditEnglish((v) => !v)}
                                  ariaLabel="Question text"
                                />
                                {editingCopy.options.map((o, i) => (
                                  <label key={i} className="question-qc__edit-option">
                                    <span className="question-qc__option-label">({String.fromCharCode(65 + i)})</span>
                                    <IndicTextField
                                      value={o}
                                      onChange={(v) =>
                                        setEditingCopy({ ...editingCopy, options: editingCopy.options.map((x, k) => (k === i ? v : x)) })
                                      }
                                      keyboard={editEnglish ? 'ENGLISH' : keyboardFor(c.language)}
                                      nativeDigits={false}
                                      onToggleEnglish={() => setEditEnglish((v) => !v)}
                                      ariaLabel={`Option ${String.fromCharCode(65 + i)}`}
                                    />
                                  </label>
                                ))}
                                <p className="question-qc__hint">
                                  Typing {editEnglish || keyboardFor(c.language) === 'ENGLISH' ? 'English' : title(c.language)} — Ctrl+Space switches
                                  {keyboardFor(c.language) === 'ENGLISH' ? '' : ' to English and back'}. Type exactly as printed in the original.
                                  {keyboardFor(c.language) !== 'ENGLISH' && (
                                    <>
                                      {' '}
                                      <button type="button" className="question-qc__chart-link" onClick={() => setChartKeyboard(keyboardFor(c.language))}>
                                        Typing chart
                                      </button>
                                    </>
                                  )}
                                </p>
                                {editError && <p className="login-form__error">{editError}</p>}
                                <div className="question-qc__edit-actions">
                                  <button type="button" className="question-qc__small" onClick={() => setEditingCopy(null)} disabled={editBusy}>
                                    Cancel
                                  </button>
                                  <button type="button" className="question-qc__primary question-qc__primary--small" onClick={saveEditedCopy} disabled={editBusy}>
                                    {editBusy ? 'Saving…' : 'Save question'}
                                  </button>
                                </div>
                              </div>
                            ) : (
                              <>
                                <div className="question-qc__copy-text">{renderText(c.question, errors, -1)}</div>
                                <ol className="question-qc__options">
                                  {c.options.map((o, i) => (
                                    <li key={i}>
                                      <span className="question-qc__option-label">({String.fromCharCode(65 + i)})</span>
                                      {renderText(o, errors, i)}
                                    </li>
                                  ))}
                                </ol>
                              </>
                            )}
                            {c.correctAnswer && <div className="question-qc__hint">Answer key: {c.correctAnswer}</div>}
                          </div>
                        );
                      })}
                    </div>
                  </div>
                ) : (
                  <p className="group-search-results__empty">No questions match the filters.</p>
                )}
                {unit && unitErrors.length === 0 && <p className="question-qc__hint">No errors in this question{allErrors.length !== visibleErrors.length ? ' (with the current filters)' : ''}.</p>}
              </div>
            </section>
          </div>

          <div className="question-qc__drawer">
            <div className="question-qc__tabs">
              <button type="button" className={tab === 'questions' ? 'is-on' : ''} onClick={() => { setTab('questions'); setDrawerOpen(true); }}>
                Questions <span>({unitsShown.length})</span>
              </button>
              <button type="button" className={tab === 'errors' ? 'is-on' : ''} onClick={() => { setTab('errors'); setDrawerOpen(true); }}>
                Errors <span>({visibleErrors.length})</span>
              </button>
              <span className="question-qc__spacer" />
              {tab === 'errors' && (
                <button
                  type="button"
                  className="question-qc__primary question-qc__primary--small"
                  onClick={() => acceptSelected(acceptableIds)}
                  disabled={accepting || acceptableIds.length === 0 || !!completion?.transferred || (gate !== null && !gate.allowed)}
                  title={completion?.transferred ? 'The manuscript is in Master Content — questions can no longer be changed'
                    : 'Mark the ticked Open / In review errors Fixed and write their suggested corrections into the questions'}
                >
                  {accepting ? 'Accepting…' : `Accept suggestions for ${acceptableIds.length} selected`}
                </button>
              )}
              <button type="button" className="question-qc__icon" onClick={() => setDrawerOpen(!drawerOpen)} aria-label={drawerOpen ? 'Collapse list' : 'Expand list'}>
                {drawerOpen ? '▾' : '▴'}
              </button>
            </div>
            {drawerOpen && (
              <div className="question-qc__drawer-body">
                {tab === 'questions' ? (
                  <table className="question-qc__table">
                    <thead><tr><th>Q#</th><th>Question</th><th>Errors</th><th>Status</th><th /></tr></thead>
                    <tbody>
                      {unitsShown.map((u) => {
                        const errors = errorsOfUnit(u);
                        const open = errors.filter((e) => !isClosed(e.status)).length;
                        const status = !errors.length ? null
                          : errors.every((e) => isClosed(e.status)) ? (errors.some((e) => e.status === 'FIXED') ? 'FIXED' : 'NOT_AN_ERROR')
                          : errors.some((e) => e.status === 'IN_REVIEW') ? 'IN_REVIEW' : 'OPEN';
                        const english = u.copies.find((c) => c.language === 'ENGLISH') ?? u.copies[0];
                        return (
                          <tr key={u.key} className={u.key === unitKey ? 'is-current' : ''}>
                            <td className="question-qc__mono">{u.label}</td>
                            <td className="question-qc__excerpt">{english.question.slice(0, 90)}{english.question.length > 90 ? '…' : ''}</td>
                            <td>{errors.length ? <span className={open ? 'question-qc__badge question-qc__badge--open' : 'question-qc__badge'}>{open} open</span> : '—'}</td>
                            <td>{status ? <span className={statusCls(status)}>{statusLabel(status)}</span> : <span className="question-qc__hint">No errors</span>}</td>
                            <td><button type="button" className="question-qc__small" onClick={() => selectUnit(u)}>Open</button></td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                ) : (
                  <table className="question-qc__table">
                    <thead>
                      <tr>
                        <th className="question-qc__tick">
                          <input
                            type="checkbox"
                            aria-label="Select all shown errors"
                            checked={visibleErrors.length > 0 && visibleErrors.every((e) => !unticked.has(e.errorId))}
                            onChange={(ev) => setUnticked(ev.target.checked ? new Set() : new Set(visibleErrors.map((e) => e.errorId)))}
                          />
                        </th>
                        <th>Q#</th><th>Rule</th><th>Language</th><th>Detected → Suggested</th><th>Status</th><th />
                      </tr>
                    </thead>
                    <tbody>
                      {visibleErrors.map((e) => (
                        <tr key={e.errorId} className={e.errorId === errorId ? 'is-current' : ''}>
                          <td className="question-qc__tick">
                            <input
                              type="checkbox"
                              aria-label="Select this error"
                              checked={!unticked.has(e.errorId)}
                              onChange={() => setUnticked((u) => {
                                const next = new Set(u);
                                if (next.has(e.errorId)) next.delete(e.errorId);
                                else next.add(e.errorId);
                                return next;
                              })}
                            />
                          </td>
                          <td className="question-qc__mono">{unitOfQuestion.get(e.questionId!)?.label}</td>
                          <td>{e.ruleName}</td>
                          <td>{title(e.language)}</td>
                          <td className="question-qc__excerpt">{e.detectedText ?? '—'}{e.suggestedCorrection ? ` → ${e.suggestedCorrection}` : ''}</td>
                          <td><span className={statusCls(e.status)}>{statusLabel(e.status)}</span></td>
                          <td><button type="button" className="question-qc__small" onClick={() => selectError(e)}>Open</button></td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </div>
            )}
          </div>
        </div>

        <aside className="question-qc__details" aria-label="Error details">
          <div className="question-qc__panel-head"><span className="question-qc__label">Error details</span></div>
          {current ? (
            <>
              <div className="question-qc__texts">
                <span className="question-qc__label question-qc__label--warn">Detected text</span>
                <div className="question-qc__detected">{current.detectedText ? <MathText text={current.detectedText} /> : '—'}</div>
                <span className="question-qc__label question-qc__label--accent">Suggested correction</span>
                {editing ? (
                  <>
                    <IndicTextField
                      multiline
                      rows={2}
                      value={draft}
                      onChange={setDraft}
                      keyboard={typingEnglish ? 'ENGLISH' : errorKeyboard}
                      nativeDigits={false}
                      onToggleEnglish={() => setTypingEnglish((v) => !v)}
                      ariaLabel="Suggested correction"
                    />
                    {errorKeyboard !== 'ENGLISH' && (
                      <span className="question-qc__hint">
                        Typing {typingEnglish ? 'English' : title(errorKeyboard)} · Ctrl+Space switches ·{' '}
                        <button type="button" className="question-qc__chart-link" onClick={() => setChartKeyboard(errorKeyboard)}>
                          Typing chart
                        </button>
                      </span>
                    )}
                    <div className="question-qc__row-end">
                      <button type="button" className="question-qc__small" onClick={() => setEditing(false)}>Cancel</button>
                      <button type="button" className="question-qc__primary question-qc__primary--small" onClick={saveCorrection} disabled={busy}>
                        Save correction
                      </button>
                    </div>
                  </>
                ) : (
                  current.category === 'UNREADABLE' ? (
                    // Misread handwriting: no suggested correction. The AI's reading, if any, is only a
                    // guess — written in only by "Use guess — I checked the scan" or by typing it.
                    <div className="question-qc__suggested question-qc__suggested--guess">
                      {current.expectedValue ? (
                        <>
                          <span className="question-qc__label">AI's guess — not checked</span>
                          <MathText text={current.expectedValue} />
                          <button
                            type="button"
                            className="question-qc__outline"
                            disabled={busy || cooldown}
                            onClick={() => review({ status: 'FIXED', suggestedCorrection: current.expectedValue! }, true, true)}
                          >
                            Use guess — I checked the scan
                          </button>
                        </>
                      ) : (
                        <span className="question-qc__hint">— no guess: read the scan and type the correction —</span>
                      )}
                    </div>
                  ) : (
                    <div className="question-qc__suggested">
                      {current.suggestedCorrection ? <MathText text={current.suggestedCorrection} /> : <span className="question-qc__hint">— no correction suggested —</span>}
                    </div>
                  )
                )}
              </div>
              <div className="question-qc__actions">
                <div className="question-qc__tags">
                  <span className="question-qc__tag question-qc__tag--rule">{current.ruleName}</span>
                  {current.language && <span className="question-qc__tag">{title(current.language)}</span>}
                  <span className="question-qc__tag">{current.severity}</span>
                  <span className={statusCls(current.status)}>{statusLabel(current.status)}</span>
                </div>
                {current.description && <p className="question-qc__description">{current.description}</p>}
                {!editing && (
                  <button
                    type="button"
                    className="question-qc__outline"
                    onClick={() => {
                      setDraft(current.suggestedCorrection ?? (current.category === 'UNREADABLE' ? current.expectedValue : null) ?? current.detectedText ?? '');
                      setTypingEnglish(false);
                      setEditing(true);
                    }}
                  >
                    ✎ {current.category === 'UNREADABLE' && !current.suggestedCorrection ? 'Type correction' : 'Edit correction'}
                  </button>
                )}
                <span className="question-qc__label">Status</span>
                <div className="question-qc__toggle question-qc__toggle--status">
                  {STATUSES.map((s) => (
                    <button
                      key={s.value}
                      type="button"
                      className={current.status === s.value ? `is-on is-${s.value.toLowerCase()}` : ''}
                      onClick={() => current.status !== s.value && review({ status: s.value })}
                      disabled={busy}
                    >
                      {s.label}
                    </button>
                  ))}
                </div>
                <label className="question-qc__check question-qc__check--wrap">
                  <input type="checkbox" checked={applyToQuestion} onChange={(e) => { setApplyToQuestion(e.target.checked); writePref(APPLY_PREF_KEY, e.target.checked); }} />
                  <span>Also change the question text when marked Fixed</span>
                </label>
                {unit && (
                  // Keyed by the error, so it flashes each time the error changes — even on the same question.
                  <p key={current.errorId} className="question-qc__where">
                    Error {errorIndex + 1} of {unitErrors.length} on Q{unit.number}
                    {openOnThisQuestion > 0 ? ` · ${openOnThisQuestion} more still open on this question` : ' · last open error on this question'}
                  </p>
                )}
                <div className="question-qc__next-actions">
                  <button type="button" className="question-qc__primary" onClick={() => review({ status: 'FIXED' }, true)} disabled={busy || editing || cooldown}>
                    ✓ {nextLabel('Fixed')}
                  </button>
                  <button
                    type="button"
                    className="question-qc__outline"
                    onClick={() => review({ status: 'NOT_AN_ERROR' }, true)}
                    disabled={busy || editing || cooldown}
                    title="A false alarm — close it without changing the question"
                  >
                    {nextLabel('Not an error')}
                  </button>
                </div>
                {notice && <p className={notice.warn ? 'question-qc__notice question-qc__notice--warn' : 'question-qc__notice'}>{notice.text}</p>}
              </div>
              <div className="question-qc__history">
                <span className="question-qc__label">History</span>
                {(history[current.errorId] ?? []).map((h, i) => (
                  <div key={i} className="question-qc__history-row">
                    <span className="question-qc__mono question-qc__hint">{new Date(h.at).toLocaleString()}</span>
                    <span>{h.text} <span className="question-qc__hint">— {h.by}</span></span>
                  </div>
                ))}
                <div className="question-qc__history-row">
                  <span className="question-qc__mono question-qc__hint">{new Date(run.executedAt).toLocaleString()}</span>
                  <span>Found by the error check <span className="question-qc__hint">— {run.executedBy}</span></span>
                </div>
              </div>
            </>
          ) : (
            <p className="question-qc__empty">
              {unit ? 'This question has no errors. Use Next to move on, or open an error from the list below.' : 'Choose a question.'}
            </p>
          )}
        </aside>
      </div>
      {chartKeyboard && <TypingChartModal keyboard={chartKeyboard} onClose={() => setChartKeyboard(null)} />}
    </div>
  );
}
