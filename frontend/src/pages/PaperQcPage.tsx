import axios from 'axios';
import { useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { listPaperConfigs, type PaperConfigMaster } from '../api/paperConfigs';
import {
  changePaperSubject,
  decidePaperLanguage,
  deletePaperQuestions,
  editPaperQuestion,
  getPaperQc,
  renumberPaperQuestion,
  savePaperQcQuestions,
  unlockPaperQc,
  type PaperQcCountResult,
  type PaperQcData,
  type PaperQcGap,
  type PaperQcMisread,
  type PaperQcQuestion,
} from '../api/paperQc';
import ManuscriptDocumentViewer, { type ManuscriptDocumentViewerHandle } from '../components/ManuscriptDocumentViewer';
import IndicTextField from '../components/IndicTextField';
import TypingChartModal from '../components/TypingChartModal';
import MathText from '../components/MathText';
import { KEYBOARDS, keyboardFor, type Keyboard } from '../utils/indicTransliterate';
import { asciiDigits, numberKey } from '../utils/questionNumbers';
import { useAuth } from '../auth/AuthContext';
import { listSubjects, type SubjectMaster } from '../api/subjects';
import './PaperQcPage.css';

type Position = 'BEFORE' | 'AFTER';
type Column = 'LEFT' | 'RIGHT';

interface CopyDraft {
  language: string;
  question: string;
  options: string[];
  correctAnswer: string;
}

/** A question typed in but not saved yet. */
interface Draft {
  key: string;
  anchorQuestionId: string;
  position: Position;
  questionNumber: string;
  paired: boolean;
  /** One language's copy of a translated pair (the other copy is already there) — saved as PAIRED. */
  halfPair?: boolean;
  printColumn: Column | null;
  pageNumber: number | null;
  copies: CopyDraft[];
}

/** The open editor — a new draft, or an existing one being edited. */
interface EditorState extends Draft {
  editingKey: string | null;
}

const VIEWER_PREF_KEY = 'paperQc.showOriginal';
const DIGITS_PREF_KEY = 'paperQc.nativeDigits';

/** The keyboard chosen for one copy of the question being typed, and whether Ctrl+Space put it in English. */
interface KeyboardChoice {
  keyboard: Keyboard;
  english: boolean;
}
const LANGUAGE_CHOICES = ['ENGLISH', 'HINDI', 'SANSKRIT', 'URDU', 'MARATHI', 'GUJARATI'];

function readViewerPref(): boolean {
  try {
    return localStorage.getItem(VIEWER_PREF_KEY) !== 'false';
  } catch {
    return true;
  }
}

function writeViewerPref(show: boolean) {
  try {
    localStorage.setItem(VIEWER_PREF_KEY, String(show));
  } catch {
    // per-viewer convenience only
  }
}

function readDigitsPref(): boolean {
  try {
    return localStorage.getItem(DIGITS_PREF_KEY) === 'true';
  } catch {
    return false;
  }
}


function title(language: string | null): string {
  if (!language) return '';
  return language.charAt(0) + language.slice(1).toLowerCase();
}

function letter(index: number): string {
  return String.fromCharCode(65 + index);
}

function optionLabel(q: PaperQcQuestion, index: number): string {
  return q.optionLabels[index] || letter(index);
}

function gapLabel(gap: PaperQcGap): string {
  return gap.fromNumber === gap.toNumber ? `Q${gap.fromNumber}` : `Q${gap.fromNumber}–Q${gap.toNumber}`;
}

function draftNumber(d: Draft): number {
  const n = parseInt(asciiDigits(d.questionNumber).replace(/\D/g, ''), 10);
  return Number.isNaN(n) ? Number.MAX_SAFE_INTEGER : n;
}

/** Stable, so drafts with the same number (a translated pair typed as two) keep their order. */
function sortByNumber(list: Draft[]): Draft[] {
  return [...list].sort((a, b) => draftNumber(a) - draftNumber(b));
}

/** "Q37", "Q36, Q38" or "Q36–Q40" for the numbers still missing. */
function numbersLabel(numbers: number[]): string {
  if (numbers.length === 1) return `Q${numbers[0]}`;
  const contiguous = numbers.every((n, i) => i === 0 || n === numbers[i - 1] + 1);
  return contiguous ? `Q${numbers[0]}–Q${numbers[numbers.length - 1]}` : numbers.map((n) => `Q${n}`).join(', ');
}

function errorMessage(err: unknown, fallback: string): string {
  if (axios.isAxiosError(err) && err.response?.data?.error) return err.response.data.error;
  return fallback;
}

/**
 * Paper QC — the paper-level half of Manuscript QC: is every question there? Shows the original
 * manuscript beside every extracted question (in its printed column, page by page), marks where
 * question numbers are missing, and lets the user type in missed questions before or after any
 * question. Saving re-checks the "Number of Questions" rule and shows the result.
 */
export default function PaperQcPage() {
  const [searchParams] = useSearchParams();
  const transactionId = searchParams.get('transaction') ?? '';
  const navigate = useNavigate();

  const [data, setData] = useState<PaperQcData | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [paperConfigs, setPaperConfigs] = useState<PaperConfigMaster[]>([]);
  const [paperConfigId, setPaperConfigId] = useState('');

  // Typed-in questions not yet saved are kept in the browser too, so a sign-out (timeout, idle, or
  // another tab signing out) or a reload doesn't lose them — they're back after signing in again.
  const [drafts, setDrafts] = useState<Draft[]>(() => readKept<Draft[]>(keptKey(transactionId, 'drafts')) ?? []);
  const [editor, setEditor] = useState<EditorState | null>(() => readKept<EditorState>(keptKey(transactionId, 'editor')));
  const [restoredCount] = useState(() => (readKept<Draft[]>(keptKey(transactionId, 'drafts'))?.length ?? 0)
    + (readKept<EditorState>(keptKey(transactionId, 'editor')) ? 1 : 0));
  const [editorError, setEditorError] = useState<string | null>(null);
  const [duplicateWarning, setDuplicateWarning] = useState<string | null>(null);
  const [keyboardChoices, setKeyboardChoices] = useState<Record<number, KeyboardChoice>>({});
  const [nativeDigits, setNativeDigits] = useState(readDigitsPref);
  const [chartKeyboard, setChartKeyboard] = useState<Keyboard | null>(null);
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState<string | null>(null);
  const [result, setResult] = useState<{ check: PaperQcCountResult; saved: Draft[] } | null>(null);

  const [showOriginal, setShowOriginal] = useState(readViewerPref);
  const [onlyGapPages, setOnlyGapPages] = useState(true);
  const [findNumber, setFindNumber] = useState('');
  const [findError, setFindError] = useState<string | null>(null);
  const [highlightId, setHighlightId] = useState<string | null>(null);
  // Editing one question's number (misread or wrong); the question then moves to its place.
  const [numberEdit, setNumberEdit] = useState<{ id: string; value: string } | null>(null);
  const [numberBusy, setNumberBusy] = useState(false);
  const [numberError, setNumberError] = useState<string | null>(null);
  // Editing one question copy completely (text and options), and asking before deleting one.
  const [questionEdit, setQuestionEdit] = useState<{ id: string; question: string; options: string[]; english: boolean } | null>(null);
  const [questionEditBusy, setQuestionEditBusy] = useState(false);
  const [questionEditError, setQuestionEditError] = useState<string | null>(null);
  const [deleteAsk, setDeleteAsk] = useState<{ question: PaperQcQuestion; partner: PaperQcQuestion | null } | null>(null);
  const [deleteBusy, setDeleteBusy] = useState(false);
  const [deleteError, setDeleteError] = useState<string | null>(null);

  const viewerRef = useRef<ManuscriptDocumentViewerHandle>(null);
  const draftCounter = useRef(Math.max(0, ...drafts.map((d) => Number(d.key.replace('draft-', '')) || 0)));

  useEffect(() => {
    keep(keptKey(transactionId, 'drafts'), drafts.length > 0 ? drafts : null);
  }, [drafts, transactionId]);
  useEffect(() => {
    keep(keptKey(transactionId, 'editor'), editor);
  }, [editor, transactionId]);
  const splitRef = useRef<HTMLDivElement>(null);
  const listRef = useRef<HTMLDivElement>(null);
  const [splitHeight, setSplitHeight] = useState<number | null>(null);
  const { user } = useAuth();
  // Language check: questions whose script disagrees with their label — changed or kept by a person, never automatically.
  const [languageBusy, setLanguageBusy] = useState(false);
  const [languageError, setLanguageError] = useState<string | null>(null);
  // Administrator unlock after Question QC has started — Question QC's reviewed work is lost.
  const [unlockAsk, setUnlockAsk] = useState<{ reason: string; busy: boolean; error: string | null } | null>(null);
  // Correcting the subject chosen at Receiving Manuscript.
  const [subjectAsk, setSubjectAsk] = useState<{ subjectId: string; busy: boolean; error: string | null } | null>(null);
  const [subjects, setSubjects] = useState<SubjectMaster[]>([]);
  const [subjectNotice, setSubjectNotice] = useState<string | null>(null);

  // The original and the questions each scroll on their own, so the split fills the rest of the
  // window and the screen itself doesn't scroll — the page being typed stays beside its question.
  useLayoutEffect(() => {
    const measure = () => {
      const split = splitRef.current;
      if (!split) return;
      const top = split.getBoundingClientRect().top;
      setSplitHeight(Math.max(480, Math.floor(window.innerHeight - top - 32)));
    };
    measure();
    window.addEventListener('resize', measure);
    return () => window.removeEventListener('resize', measure);
  });

  const load = async () => {
    setLoadError(null);
    try {
      const loaded = await getPaperQc(transactionId);
      setData(loaded);
      setOnlyGapPages(loaded.gaps.length > 0 || loaded.misreads.length > 0);
      if (loaded.lastPaperConfigId) setPaperConfigId((current) => current || loaded.lastPaperConfigId!);
    } catch (err) {
      setLoadError(
        axios.isAxiosError(err) && err.response?.status === 404
          ? 'No extracted questions were found for this manuscript.'
          : 'Could not load this manuscript.',
      );
    }
  };

  useEffect(() => {
    if (!transactionId) return;
    load();
    listPaperConfigs().then(setPaperConfigs).catch(() => setPaperConfigs([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [transactionId]);

  // Unsaved questions would be lost on leaving.
  useEffect(() => {
    if (drafts.length === 0) return;
    const warn = (e: BeforeUnloadEvent) => {
      e.preventDefault();
    };
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, [drafts.length]);

  const setViewer = (show: boolean) => {
    setShowOriginal(show);
    writeViewerPref(show);
  };

  const jumpTo = (page: number | null) => {
    if (page == null) return;
    // The viewer may only just have been shown — give it a moment to mount.
    window.setTimeout(() => viewerRef.current?.jumpToPage(page), showOriginal ? 0 : 400);
  };

  const decideLanguage = async (questionIds: string[], change: boolean) => {
    setLanguageBusy(true);
    setLanguageError(null);
    try {
      setData(await decidePaperLanguage(transactionId, questionIds, change));
    } catch (err) {
      setLanguageError(errorMessage(err, 'Could not save the language.'));
    } finally {
      setLanguageBusy(false);
    }
  };

  const openSubjectChange = () => {
    setSubjectAsk({ subjectId: data?.subjectId ?? '', busy: false, error: null });
    listSubjects().then(setSubjects).catch(() => setSubjects([]));
  };

  const confirmSubjectChange = async () => {
    if (!subjectAsk) return;
    setSubjectAsk({ ...subjectAsk, busy: true, error: null });
    try {
      setData(await changePaperSubject(transactionId, subjectAsk.subjectId));
      setSubjectAsk(null);
      setSubjectNotice('Subject changed. Run Error Processing again with the "Relevant Questions" rule ticked — the other '
        + 'rules\' reviewed errors stay as they are. Then mark the subject error in Question QC as Fixed.');
    } catch (err) {
      setSubjectAsk({ ...subjectAsk, busy: false, error: errorMessage(err, 'Could not change the subject.') });
    }
  };

  const confirmUnlock = async () => {
    if (!unlockAsk) return;
    setUnlockAsk({ ...unlockAsk, busy: true, error: null });
    try {
      setData(await unlockPaperQc(transactionId, unlockAsk.reason));
      setUnlockAsk(null);
    } catch (err) {
      setUnlockAsk({ ...unlockAsk, busy: false, error: errorMessage(err, 'Could not unlock Paper QC.') });
    }
  };

  const questions = data?.questions ?? [];
  const questionById = useMemo(() => new Map(questions.map((q) => [q.id, q])), [questions]);

  /** The other language's copy of a translated pair (same number), nearest in the paper — null if none. */
  const partnerOf = (q: PaperQcQuestion): PaperQcQuestion | null => {
    const index = questions.findIndex((x) => x.id === q.id);
    let best: PaperQcQuestion | null = null;
    let bestDistance = Infinity;
    questions.forEach((x, i) => {
      if (x.id !== q.id && x.language && q.language && x.language !== q.language
          && numberKey(x.questionNumber) === numberKey(q.questionNumber) && Math.abs(i - index) < bestDistance) {
        best = x;
        bestDistance = Math.abs(i - index);
      }
    });
    return best;
  };

  const startQuestionEdit = (q: PaperQcQuestion) => {
    setQuestionEditError(null);
    setQuestionEdit({ id: q.id, question: q.question, options: [...q.options], english: false });
  };

  const saveQuestionEdit = async () => {
    if (!data || !questionEdit) return;
    setQuestionEditBusy(true);
    setQuestionEditError(null);
    try {
      await editPaperQuestion(data.transactionId, questionEdit.id, questionEdit.question, questionEdit.options);
      setQuestionEdit(null);
      await load();
    } catch (err) {
      setQuestionEditError(errorMessage(err, 'Could not save the question.'));
    } finally {
      setQuestionEditBusy(false);
    }
  };

  const askDelete = (q: PaperQcQuestion) => {
    setDeleteError(null);
    if (drafts.some((d) => d.anchorQuestionId === q.id)) {
      setDeleteError(`Save or remove the unsaved question placed next to Q${q.questionNumber} first.`);
      return;
    }
    setDeleteAsk({ question: q, partner: bilingual ? partnerOf(q) : null });
  };

  const confirmDelete = async (ids: string[]) => {
    if (!data) return;
    setDeleteBusy(true);
    setDeleteError(null);
    try {
      await deletePaperQuestions(data.transactionId, ids);
      setDeleteAsk(null);
      await load();
    } catch (err) {
      setDeleteError(errorMessage(err, 'Could not delete the question.'));
    } finally {
      setDeleteBusy(false);
    }
  };
  const bilingual = data?.paperLanguage === 'BILINGUAL';
  const hasColumns = questions.some((q) => q.printColumn);
  const languages = useMemo(() => {
    const seen = new Set<string>();
    questions.forEach((q) => q.language && seen.add(q.language));
    LANGUAGE_CHOICES.forEach((l) => seen.add(l));
    return Array.from(seen);
  }, [questions]);

  const selectedConfig = paperConfigs.find((c) => c.paperConfigId === paperConfigId) ?? null;

  /** Pages in paper order, each with its questions, gaps and drafts placed in their column. */
  const pages = useMemo(() => {
    const byPage = new Map<string, { page: number | null; questions: PaperQcQuestion[] }>();
    for (const q of questions) {
      const key = q.pageNumber == null ? 'unknown' : String(q.pageNumber);
      if (!byPage.has(key)) byPage.set(key, { page: q.pageNumber, questions: [] });
      byPage.get(key)!.questions.push(q);
    }
    return Array.from(byPage.values());
  }, [questions]);

  // Questions typed in next to the same question go in number order, whatever order they were typed in.
  const draftsAt = (questionId: string, position: Position) =>
    sortByNumber(drafts.filter((d) => d.anchorQuestionId === questionId && d.position === position));
  /** Gaps still open — one whose every number has been typed in (not yet saved) is hidden. */
  /** The gap's numbers not yet typed in (unsaved questions next to the same question count). */
  const untypedNumbers = (g: PaperQcGap) => {
    const typed = new Set(draftsAt(g.anchorQuestionId, g.position).map((d) => parseInt(asciiDigits(d.questionNumber).replace(/\D/g, ''), 10)));
    const left: number[] = [];
    for (let n = g.fromNumber; n <= g.toNumber; n++) if (!typed.has(n)) left.push(n);
    return left;
  };
  const gapsAt = (questionId: string, position: Position) =>
    (data?.gaps ?? []).filter(
      (g) => g.anchorQuestionId === questionId && g.position === position && untypedNumbers(g).length > 0,
    );
  const misreadById = useMemo(
    () => new Map<string, PaperQcMisread>((data?.misreads ?? []).map((m) => [m.questionId, m])),
    [data],
  );
  const pageHasWork = (pageQuestions: PaperQcQuestion[]) =>
    pageQuestions.some(
      (q) =>
        misreadById.has(q.id) ||
        numberEdit?.id === q.id ||
        gapsAt(q.id, 'BEFORE').length > 0 ||
        gapsAt(q.id, 'AFTER').length > 0 ||
        draftsAt(q.id, 'BEFORE').length > 0 ||
        draftsAt(q.id, 'AFTER').length > 0 ||
        editor?.anchorQuestionId === q.id,
    );
  const visiblePages = onlyGapPages ? pages.filter((p) => pageHasWork(p.questions)) : pages;

  const openEditor = (anchor: PaperQcQuestion, position: Position, gap?: PaperQcGap) => {
    if (data?.locked) return;
    const optionCount = Math.max(anchor.options.length, 2);
    // A gap in one language beside a translated pair: only that language's copy is missing.
    const halfPair = bilingual && anchor.layout === 'PAIRED' && !!gap?.language;
    const paired = bilingual && anchor.layout === 'PAIRED' && !halfPair;
    const otherLanguage = anchor.language === 'HINDI' ? 'ENGLISH' : 'HINDI';
    const blankCopy = (language: string): CopyDraft => ({
      language,
      question: '',
      options: Array.from({ length: optionCount }, () => ''),
      correctAnswer: '',
    });
    const firstLanguage = gap?.language ?? anchor.language ?? (bilingual ? 'ENGLISH' : '');
    let number = '';
    if (gap) number = String(untypedNumbers(gap)[0] ?? gap.fromNumber);
    else if (/^\d+$/.test(anchor.questionNumber.trim())) {
      const n = parseInt(anchor.questionNumber, 10);
      number = String(position === 'AFTER' ? n + 1 : Math.max(n - 1, 1));
    }
    setEditor({
      key: '',
      editingKey: null,
      anchorQuestionId: anchor.id,
      position,
      questionNumber: number,
      paired,
      halfPair,
      printColumn: (anchor.printColumn as Column | null) ?? null,
      pageNumber: anchor.pageNumber,
      copies: paired ? [blankCopy(anchor.language ?? 'HINDI'), blankCopy(otherLanguage)] : [blankCopy(firstLanguage)],
    });
    setEditorError(null);
    setKeyboardChoices({});
    if (!showOriginal) setViewer(true);
    jumpTo(anchor.pageNumber);
  };

  const editDraft = (draft: Draft) => {
    setEditor({ ...draft, editingKey: draft.key, copies: draft.copies.map((c) => ({ ...c, options: [...c.options] })) });
    setEditorError(null);
    setKeyboardChoices({});
    jumpTo(draft.pageNumber);
  };

  const keyboardOf = (index: number, copy: CopyDraft): KeyboardChoice =>
    keyboardChoices[index] ?? { keyboard: keyboardFor(copy.language), english: false };
  const setKeyboard = (index: number, choice: KeyboardChoice) =>
    setKeyboardChoices((all) => ({ ...all, [index]: choice }));
  const toggleDigits = (on: boolean) => {
    setNativeDigits(on);
    try {
      localStorage.setItem(DIGITS_PREF_KEY, String(on));
    } catch {
      // per-viewer convenience only
    }
  };

  const updateCopy = (index: number, change: Partial<CopyDraft>) =>
    setEditor((e) => (e ? { ...e, copies: e.copies.map((c, i) => (i === index ? { ...c, ...change } : c)) } : e));

  const setPaired = (paired: boolean) =>
    setEditor((e) => {
      if (!e || e.paired === paired) return e;
      if (!paired) return { ...e, paired, halfPair: false, copies: [e.copies[0]] };
      const first = e.copies[0];
      const other = first.language === 'HINDI' ? 'ENGLISH' : 'HINDI';
      return {
        ...e,
        paired,
        halfPair: false,
        copies: [first, { language: other, question: '', options: first.options.map(() => ''), correctAnswer: first.correctAnswer }],
      };
    });

  // A changed number or language needs checking again.
  useEffect(() => {
    setDuplicateWarning(null);
  }, [editor?.questionNumber, editor?.copies.map((c) => c.language).join()]);

  /**
   * Numbers the paper already has in this language — a likely typo, since Paper QC adds questions
   * the extraction missed. Alternative language sections may reuse numbers, so only the same
   * language counts.
   */
  const existingDuplicates = (current: EditorState): string[] => {
    const wanted = numberKey(current.questionNumber);
    const anchorLanguage = questionById.get(current.anchorQuestionId)?.language ?? null;
    const found: string[] = [];
    for (const copy of current.copies) {
      const language = (copy.language || anchorLanguage || '').toUpperCase();
      const sameLanguage = (l: string | null) => (l ?? '').toUpperCase() === language;
      const onPaper = questions.some((q) => numberKey(q.questionNumber) === wanted && sameLanguage(q.language));
      const typed = drafts.some((d) => d.key !== current.editingKey && numberKey(d.questionNumber) === wanted
        && d.copies.some((c) => sameLanguage(c.language || anchorLanguage)));
      if (onPaper || typed) found.push(language ? title(language) : '');
    }
    return found;
  };

  const commitEditor = (addAnyway = false) => {
    if (!editor) return;
    if (!editor.questionNumber.trim()) return setEditorError('Enter the question number.');
    for (const copy of editor.copies) {
      const name = editor.paired ? ` (${title(copy.language)})` : '';
      if (!copy.question.trim()) return setEditorError(`Type the question text${name}.`);
      if (copy.options.filter((o) => o.trim()).length < 2) return setEditorError(`Type at least two options${name}.`);
      if (editor.paired && !copy.language) return setEditorError('Choose a language for each copy.');
    }
    const duplicates = addAnyway ? [] : existingDuplicates(editor);
    if (duplicates.length > 0) {
      const where = duplicates.filter(Boolean).join(' and ');
      setEditorError(null);
      setDuplicateWarning(
        `Q${editor.questionNumber.trim()} already exists${where ? ` in ${where}` : ''} on this paper. Check the number against the original — `
          + 'or add it anyway if the paper really prints this number twice.',
      );
      return;
    }
    setDuplicateWarning(null);
    const { editingKey, ...rest } = editor;
    if (editingKey) {
      setDrafts((all) => all.map((d) => (d.key === editingKey ? { ...rest, key: editingKey } : d)));
    } else {
      draftCounter.current += 1;
      setDrafts((all) => [...all, { ...rest, key: `draft-${draftCounter.current}` }]);
    }
    setEditor(null);
  };

  const removeDraft = (key: string) => setDrafts((all) => all.filter((d) => d.key !== key));

  const handleSave = async () => {
    if (!data || drafts.length === 0) return;
    if (!paperConfigId) {
      setSaveError('Select a Paper Config first — the question count is re-checked against it.');
      return;
    }
    setSaving(true);
    setSaveError(null);
    try {
      const check = await savePaperQcQuestions(
        data.transactionId,
        sortByNumber(drafts).map((d) => ({
          anchorQuestionId: d.anchorQuestionId,
          position: d.position,
          copies: d.copies.map((c) => ({
            questionNumber: d.questionNumber.trim(),
            language: c.language || null,
            layout: bilingual ? (d.paired || d.halfPair ? 'PAIRED' : 'SINGLE') : null,
            printColumn: d.printColumn,
            pageNumber: d.pageNumber,
            question: c.question.trim(),
            options: c.options.map((o) => o.trim()).filter(Boolean),
            correctAnswer: c.correctAnswer || null,
          })),
        })),
        paperConfigId,
      );
      setResult({ check, saved: drafts });
      setDrafts([]);
      await load();
    } catch (err) {
      setSaveError(errorMessage(err, 'Could not save the questions.'));
    } finally {
      setSaving(false);
    }
  };

  /** Scrolls the questions list only — never the screen or the original beside it. */
  const scrollListTo = (elementId: string, centre: boolean) => {
    const list = listRef.current;
    const node = document.getElementById(elementId);
    if (!list || !node) return;
    const offset = node.getBoundingClientRect().top - list.getBoundingClientRect().top;
    const top = list.scrollTop + offset - (centre ? (list.clientHeight - node.clientHeight) / 2 : 4);
    list.scrollTo({ top: Math.max(0, top), behavior: 'smooth' });
  };

  /** Saves a question's new number; the server moves it to its place. Same number = move into place. */
  const saveNumber = async (q: PaperQcQuestion, value: string) => {
    if (!data) return;
    const wanted = value.trim();
    if (!wanted) {
      setNumberError('Enter the question number.');
      return;
    }
    const clash = questions.find(
      (other) => other.id !== q.id && other.language === q.language && numberKey(other.questionNumber) === numberKey(wanted),
    );
    if (
      clash &&
      !window.confirm(
        `Q${wanted}${q.language ? ` (${title(q.language)})` : ''} already exists on page ${clash.pageNumber ?? '?'}. Save this number anyway?`,
      )
    ) {
      return;
    }
    setNumberBusy(true);
    setNumberError(null);
    try {
      const updated = await renumberPaperQuestion(data.transactionId, q.id, wanted);
      setData(updated);
      setNumberEdit(null);
      setHighlightId(q.id);
      window.setTimeout(() => scrollListTo(`paper-qc-q-${q.id}`, true), 50);
    } catch (err) {
      setNumberError(
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not change the number.',
      );
    } finally {
      setNumberBusy(false);
    }
  };

  const handleFind = () => {
    setFindError(null);
    const wanted = findNumber.trim().replace(/^q/i, '');
    if (!wanted) return;
    const match = questions.find((q) => numberKey(q.questionNumber) === numberKey(wanted))
      ?? questions.find((q) => numberKey(q.questionNumber).endsWith(`#${numberKey(wanted)}`));
    if (!match) {
      setFindError(`Q${wanted} was not found.`);
      return;
    }
    const page = pages.find((p) => p.questions.includes(match));
    if (onlyGapPages && page && !pageHasWork(page.questions)) setOnlyGapPages(false);
    setHighlightId(match.id);
    window.setTimeout(() => {
      scrollListTo(`paper-qc-q-${match.id}`, true);
    }, 50);
    jumpTo(match.pageNumber);
  };

  const goToPage = (value: string) => {
    if (!value) return;
    const pageNumber = value === 'unknown' ? null : parseInt(value, 10);
    const page = pages.find((p) => p.page === pageNumber);
    if (onlyGapPages && page && !pageHasWork(page.questions)) setOnlyGapPages(false);
    window.setTimeout(() => {
      scrollListTo(`paper-qc-page-${value}`, false);
    }, 50);
    jumpTo(pageNumber);
  };

  if (!transactionId) {
    return (
      <p className="group-search-results__empty">
        No manuscript chosen. <Link to="/manuscript-qc">Go to Manuscript QC</Link> and click "Paper QC" on a manuscript.
      </p>
    );
  }
  if (loadError) {
    return (
      <div className="paper-qc">
        <Link to="/manuscript-qc" className="paper-qc__back">← Manuscript QC</Link>
        <p className="login-form__error">{loadError}</p>
      </div>
    );
  }
  if (!data) return <p className="group-search-results__empty">Loading…</p>;

  const foundText = Object.entries(data.found)
    .map(([label, count]) => (Object.keys(data.found).length === 1 ? String(count) : `${count} ${title(label)}`))
    .join(' · ');
  const missingText =
    data.gaps.length === 0
      ? 'None — no question numbers are missing'
      : data.gaps
          .map((g) => `${gapLabel(g)}${g.language ? ` · ${title(g.language)}` : ''}${g.pageNumber ? ` · page ${g.pageNumber}` : ''}`)
          .join('; ');

  const misreadText = data.misreads
    .map((m) => `${m.currentNumber}${m.language ? ` (${title(m.language)})` : ''}${m.suggestedNumber && numberKey(m.suggestedNumber) !== numberKey(m.currentNumber) ? ` → ${m.suggestedNumber}` : ''}`)
    .join('; ');

  /** A misread / out-of-order number: what it should be, with a one-click fix. */
  const renderMisread = (q: PaperQcQuestion, m: PaperQcMisread) => {
    const moveOnly = m.suggestedNumber != null && numberKey(m.suggestedNumber) === numberKey(m.currentNumber);
    return (
      <div className="paper-qc__misread" onClick={(e) => e.stopPropagation()}>
        <span>⚠ Q{m.currentNumber}: {m.note}</span>
        {!data.locked && m.suggestedNumber && (
          <button type="button" className="paper-qc__primary" disabled={numberBusy} onClick={() => saveNumber(q, m.suggestedNumber!)}>
            {moveOnly ? 'Move into place' : `Change to ${m.suggestedNumber}`}
          </button>
        )}
        {!data.locked && !m.suggestedNumber && (
          <button type="button" className="paper-qc__outline" onClick={() => setNumberEdit({ id: q.id, value: q.questionNumber })}>
            Edit number
          </button>
        )}
      </div>
    );
  };

  /** The edit form inside a card: the question text and every option, options can be added or removed. */
  const renderQuestionEdit = (q: PaperQcQuestion) => {
    if (!questionEdit) return null;
    const keyboard = questionEdit.english ? 'ENGLISH' : keyboardFor(q.language);
    const toggleEnglish = () => setQuestionEdit((e) => (e ? { ...e, english: !e.english } : e));
    return (
      <div className="paper-qc__question-edit" onClick={(e) => e.stopPropagation()}>
        <label className="paper-qc__field">
          Question text
          <IndicTextField
            multiline
            rows={3}
            value={questionEdit.question}
            onChange={(v) => setQuestionEdit((e) => (e ? { ...e, question: v } : e))}
            keyboard={keyboard}
            nativeDigits={nativeDigits}
            onToggleEnglish={toggleEnglish}
            ariaLabel="Question text"
          />
        </label>
        {questionEdit.options.map((opt, oi) => (
          <label key={oi} className="paper-qc__option-input">
            <span>({letter(oi)})</span>
            <IndicTextField
              value={opt}
              ariaLabel={`Option ${letter(oi)}`}
              onChange={(v) => setQuestionEdit((e) => (e ? { ...e, options: e.options.map((o, k) => (k === oi ? v : o)) } : e))}
              keyboard={keyboard}
              nativeDigits={nativeDigits}
              onToggleEnglish={toggleEnglish}
            />
            {questionEdit.options.length > 2 && (
              <button
                type="button"
                aria-label={`Remove option ${letter(oi)}`}
                onClick={() => setQuestionEdit((e) => (e ? { ...e, options: e.options.filter((_, k) => k !== oi) } : e))}
              >
                ×
              </button>
            )}
          </label>
        ))}
        <div className="paper-qc__card-actions">
          <button type="button" onClick={() => setQuestionEdit((e) => (e ? { ...e, options: [...e.options, ''] } : e))}>
            + Add option
          </button>
        </div>
        {questionEditError && <p className="login-form__error">{questionEditError}</p>}
        <div className="paper-qc__card-actions">
          <button type="button" className="paper-qc__outline" onClick={() => setQuestionEdit(null)}>Cancel</button>
          <button type="button" className="paper-qc__primary" onClick={saveQuestionEdit} disabled={questionEditBusy}>
            {questionEditBusy ? 'Saving…' : 'Save question'}
          </button>
        </div>
      </div>
    );
  };

  const renderQuestionCard = (q: PaperQcQuestion) => (
    <div
      key={q.id}
      id={`paper-qc-q-${q.id}`}
      className={`paper-qc__card${highlightId === q.id ? ' paper-qc__card--found' : ''}${misreadById.has(q.id) ? ' paper-qc__card--misread' : ''}`}
      onClick={() => jumpTo(q.pageNumber)}
    >
      <div className="paper-qc__card-text">
        {numberEdit?.id === q.id ? (
          <span className="paper-qc__number-edit" onClick={(e) => e.stopPropagation()}>
            <input
              autoFocus
              value={numberEdit.value}
              onChange={(e) => setNumberEdit({ id: q.id, value: e.target.value })}
              onKeyDown={(e) => {
                if (e.key === 'Enter') saveNumber(q, numberEdit.value);
                if (e.key === 'Escape') setNumberEdit(null);
              }}
              aria-label="Question number"
            />
            <button type="button" className="paper-qc__primary" disabled={numberBusy} onClick={() => saveNumber(q, numberEdit.value)}>
              {numberBusy ? 'Saving…' : 'Save'}
            </button>
            <button type="button" className="paper-qc__outline" onClick={() => { setNumberEdit(null); setNumberError(null); }}>
              Cancel
            </button>
          </span>
        ) : (
          <>
            <strong className="paper-qc__qno">{q.questionNumber}.</strong>
            {!data.locked && (
              <button
                type="button"
                className="paper-qc__number-pencil"
                onClick={(e) => { e.stopPropagation(); setNumberError(null); setNumberEdit({ id: q.id, value: q.questionNumber }); }}
                aria-label={`Change the number of Q${q.questionNumber}`}
                title="Change the question number"
              >
                ✎
              </button>
            )}
          </>
        )}
        {bilingual && q.language && <span className="paper-qc__lang">{title(q.language)}</span>}
        {q.groupNumber != null && <span className="paper-qc__lang">G{q.groupNumber}</span>}
        {questionEdit?.id !== q.id && <MathText text={q.question} />}
      </div>
      {numberEdit?.id === q.id && numberError && <p className="login-form__error">{numberError}</p>}
      {misreadById.has(q.id) && numberEdit?.id !== q.id && renderMisread(q, misreadById.get(q.id)!)}
      {questionEdit?.id === q.id ? (
        renderQuestionEdit(q)
      ) : (
        <ol className="paper-qc__options">
          {q.options.map((opt, i) => (
            <li key={i}>
              ({optionLabel(q, i)}) <MathText text={opt} />
            </li>
          ))}
        </ol>
      )}
      {!data.locked && questionEdit?.id !== q.id && (
        <div className="paper-qc__card-actions">
          <button type="button" onClick={(e) => { e.stopPropagation(); startQuestionEdit(q); }} aria-label={`Edit Q${q.questionNumber}`}>
            ✎ Edit
          </button>
          <button type="button" className="paper-qc__danger" onClick={(e) => { e.stopPropagation(); askDelete(q); }} aria-label={`Delete Q${q.questionNumber}`}>
            Delete
          </button>
          <button type="button" onClick={(e) => { e.stopPropagation(); openEditor(q, 'BEFORE'); }} aria-label={`Insert a question above Q${q.questionNumber}`}>
            + Above
          </button>
          <button type="button" onClick={(e) => { e.stopPropagation(); openEditor(q, 'AFTER'); }} aria-label={`Insert a question below Q${q.questionNumber}`}>
            + Below
          </button>
        </div>
      )}
    </div>
  );

  const renderGap = (gap: PaperQcGap) => {
    const anchor = questionById.get(gap.anchorQuestionId);
    return (
      <div key={`gap-${gap.anchorQuestionId}-${gap.position}-${gap.fromNumber}`} className="paper-qc__gap">
        <strong>{numbersLabel(untypedNumbers(gap))} not found</strong>
        <span>
          {gap.position === 'AFTER' ? 'After' : 'Before'} Q{anchor?.questionNumber}
          {gap.language && gap.layout === 'PAIRED'
            ? ` — only the ${title(gap.language)} copy is missing`
            : `${gap.language ? ` in the ${title(gap.language)} section` : ''}${gap.layout === 'PAIRED' ? ' (translated pairs)' : ''}`}
          .
        </span>
        {!data.locked && anchor && (
          <button type="button" className="paper-qc__primary" onClick={() => openEditor(anchor, gap.position, gap)}>
            + Add Q{untypedNumbers(gap)[0]} here
          </button>
        )}
      </div>
    );
  };

  const renderDraft = (draft: Draft) => (
    <div key={draft.key} className="paper-qc__card paper-qc__card--draft">
      <div className="paper-qc__draft-head">
        <span className="paper-qc__badge">Added — not saved yet</span>
      </div>
      {draft.copies.map((c, ci) => (
        <div key={ci} className="paper-qc__draft-copy">
          <div className="paper-qc__card-text">
            <strong className="paper-qc__qno">{draft.questionNumber}.</strong>
            {(bilingual || draft.paired) && c.language && <span className="paper-qc__lang">{title(c.language)}</span>}
            <MathText text={c.question} />
          </div>
          <ol className="paper-qc__options">
            {c.options.filter((o) => o.trim()).map((opt, i) => (
              <li key={i}>({letter(i)}) <MathText text={opt} /></li>
            ))}
          </ol>
        </div>
      ))}
      <div className="paper-qc__card-actions">
        <button type="button" onClick={() => editDraft(draft)}>Edit</button>
        <button type="button" className="paper-qc__danger" onClick={() => removeDraft(draft.key)}>Remove</button>
      </div>
    </div>
  );

  const renderEditor = () => {
    if (!editor) return null;
    const anchor = questionById.get(editor.anchorQuestionId);
    return (
      <div key="editor" className="paper-qc__editor">
        <div>
          <strong>
            {editor.editingKey ? 'Edit question' : 'New question'} · {editor.position === 'AFTER' ? 'after' : 'before'} Q
            {anchor?.questionNumber}
          </strong>
          <p className="paper-qc__hint">Type it exactly as printed on the original{editor.pageNumber ? ` (page ${editor.pageNumber})` : ''}.</p>
        </div>
        <div className="paper-qc__editor-row">
          <label className="paper-qc__field paper-qc__field--narrow">
            Q no.
            <input value={editor.questionNumber} onChange={(e) => setEditor({ ...editor, questionNumber: e.target.value })} />
          </label>
          {bilingual && (
            <label className="paper-qc__field">
              Printed as
              <select value={editor.paired ? 'PAIRED' : 'SINGLE'} onChange={(e) => setPaired(e.target.value === 'PAIRED')}>
                <option value="SINGLE">Once (one language)</option>
                <option value="PAIRED">Translated pair</option>
              </select>
            </label>
          )}
          {hasColumns && (
            <label className="paper-qc__field">
              Column
              <select
                value={editor.printColumn ?? ''}
                onChange={(e) => setEditor({ ...editor, printColumn: (e.target.value || null) as Column | null })}
              >
                <option value="LEFT">Left</option>
                <option value="RIGHT">Right</option>
              </select>
            </label>
          )}
          <label className="paper-qc__field paper-qc__field--narrow">
            Page
            <input
              type="number"
              min={1}
              value={editor.pageNumber ?? ''}
              onChange={(e) => setEditor({ ...editor, pageNumber: e.target.value ? parseInt(e.target.value, 10) : null })}
            />
          </label>
        </div>
        {editor.copies.map((copy, ci) => (
          <fieldset key={ci} className="paper-qc__copy">
            {(bilingual || editor.copies.length > 1) && (
              <label className="paper-qc__field paper-qc__field--inline">
                Language
                <select
                  value={copy.language}
                  onChange={(e) => {
                    updateCopy(ci, { language: e.target.value });
                    setKeyboard(ci, { keyboard: keyboardFor(e.target.value), english: false });
                  }}
                >
                  {languages.map((l) => (
                    <option key={l} value={l}>{title(l)}</option>
                  ))}
                </select>
              </label>
            )}
            {(() => {
              const choice = keyboardOf(ci, copy);
              return (
                <div className="paper-qc__keyboard">
                  <label className="paper-qc__field paper-qc__field--inline">
                    Keyboard
                    <select
                      value={choice.keyboard}
                      onChange={(e) => setKeyboard(ci, { keyboard: e.target.value as Keyboard, english: false })}
                    >
                      {KEYBOARDS.map((k) => (
                        <option key={k.value} value={k.value}>{k.label}</option>
                      ))}
                    </select>
                  </label>
                  {choice.keyboard !== 'ENGLISH' && (
                    <>
                      <button
                        type="button"
                        className={`paper-qc__mode${choice.english ? '' : ' paper-qc__mode--on'}`}
                        onClick={() => setKeyboard(ci, { ...choice, english: !choice.english })}
                        title="Ctrl+Space also switches"
                      >
                        {choice.english ? 'Typing English' : `Typing ${title(choice.keyboard)}`} · Ctrl+Space
                      </button>
                      <label className="paper-qc__check">
                        <input type="checkbox" checked={nativeDigits} onChange={(e) => toggleDigits(e.target.checked)} />
                        Digits as {choice.keyboard === 'GUJARATI' ? '૧૨૩' : '१२३'}
                      </label>
                      <button type="button" className="paper-qc__link" onClick={() => setChartKeyboard(choice.keyboard)}>
                        Typing chart
                      </button>
                    </>
                  )}
                </div>
              );
            })()}
            <label className="paper-qc__field">
              Question
              <IndicTextField
                multiline
                rows={3}
                value={copy.question}
                onChange={(v) => updateCopy(ci, { question: v })}
                keyboard={keyboardOf(ci, copy).english ? 'ENGLISH' : keyboardOf(ci, copy).keyboard}
                nativeDigits={nativeDigits}
                onToggleEnglish={() => {
                  const choice = keyboardOf(ci, copy);
                  if (choice.keyboard !== 'ENGLISH') setKeyboard(ci, { ...choice, english: !choice.english });
                }}
              />
            </label>
            {copy.options.map((opt, oi) => (
              <label key={oi} className="paper-qc__option-input">
                ({letter(oi)})
                <IndicTextField
                  value={opt}
                  ariaLabel={`Option ${letter(oi)}`}
                  onChange={(v) => updateCopy(ci, { options: copy.options.map((o, k) => (k === oi ? v : o)) })}
                  keyboard={keyboardOf(ci, copy).english ? 'ENGLISH' : keyboardOf(ci, copy).keyboard}
                  nativeDigits={nativeDigits}
                  onToggleEnglish={() => {
                    const choice = keyboardOf(ci, copy);
                    if (choice.keyboard !== 'ENGLISH') setKeyboard(ci, { ...choice, english: !choice.english });
                  }}
                />
                {copy.options.length > 2 && (
                  <button
                    type="button"
                    aria-label={`Remove option ${letter(oi)}`}
                    onClick={() => updateCopy(ci, { options: copy.options.filter((_, k) => k !== oi) })}
                  >
                    ×
                  </button>
                )}
              </label>
            ))}
            <div className="paper-qc__editor-row">
              <button type="button" className="paper-qc__dashed" onClick={() => updateCopy(ci, { options: [...copy.options, ''] })}>
                + Add option
              </button>
              <label className="paper-qc__field paper-qc__field--inline">
                Correct answer
                <select value={copy.correctAnswer} onChange={(e) => updateCopy(ci, { correctAnswer: e.target.value })}>
                  <option value="">— not marked —</option>
                  {copy.options.map((_, oi) => (
                    <option key={oi} value={letter(oi)}>{letter(oi)}</option>
                  ))}
                </select>
              </label>
            </div>
          </fieldset>
        ))}
        {editorError && <p className="login-form__error">{editorError}</p>}
        {duplicateWarning && (
          <div className="paper-qc__warning" role="alert">
            <span>{duplicateWarning}</span>
            <button type="button" onClick={() => commitEditor(true)}>
              {editor.editingKey ? 'Update anyway' : 'Add anyway'}
            </button>
          </div>
        )}
        <div className="paper-qc__editor-actions">
          <button type="button" onClick={() => setEditor(null)}>Cancel</button>
          <button type="button" className="paper-qc__primary" onClick={() => commitEditor()}>
            {editor.editingKey ? 'Update' : 'Add to paper'}
          </button>
        </div>
      </div>
    );
  };

  /** A column's questions with gaps, drafts and the editor placed around their anchors. */
  const renderColumn = (columnQuestions: PaperQcQuestion[]) =>
    columnQuestions.flatMap((q) => {
      // A draft being edited is replaced by the editor, in its place.
      const draftOrEditor = (d: Draft) => (editor?.editingKey === d.key ? renderEditor() : renderDraft(d));
      const newEditorAt = (position: Position) =>
        editor && !editor.editingKey && editor.anchorQuestionId === q.id && editor.position === position ? renderEditor() : null;
      return [
        ...gapsAt(q.id, 'BEFORE').filter(() => !newEditorAt('BEFORE')).map(renderGap),
        ...draftsAt(q.id, 'BEFORE').map(draftOrEditor),
        newEditorAt('BEFORE'),
        renderQuestionCard(q),
        ...draftsAt(q.id, 'AFTER').map(draftOrEditor),
        newEditorAt('AFTER'),
        ...gapsAt(q.id, 'AFTER').filter(() => !newEditorAt('AFTER')).map(renderGap),
      ].filter(Boolean);
    });

  return (
    <div className="paper-qc">
      <div className="paper-qc__head">
        <Link to="/manuscript-qc" className="paper-qc__back">← Manuscript QC</Link>
        <div className="paper-qc__meta">
          <strong>{data.manuscriptName}</strong>
          <span>
            {[data.programName, data.subjectName, data.code].filter(Boolean).join(' · ')}
            {/* Locked but not unlockable = in Master Content: the subject is final then. */}
            {!(data.locked && !data.unlockable) && (
              <>
                {' '}
                <button type="button" className="paper-qc__link" onClick={openSubjectChange}>Change subject</button>
              </>
            )}
          </span>
        </div>
        {!showOriginal && (
          <button type="button" className="paper-qc__outline" onClick={() => setViewer(true)}>Show original</button>
        )}
      </div>

      {data.locked && (
        <p className="paper-qc__notice paper-qc__notice--lock">
          <span>{data.lockReason ?? 'This manuscript has been transferred to Master Content — questions can no longer be added here.'}</span>
          {data.unlockable && user?.role === 'ADMINISTRATOR' && (
            <button type="button" className="paper-qc__outline" onClick={() => setUnlockAsk({ reason: '', busy: false, error: null })}>
              Unlock Paper QC
            </button>
          )}
        </p>
      )}

      {data.languageChecks.length > 0 && (
        <section className="paper-qc__language-check" aria-label="Language check">
          <h2>
            Language check: {data.languageChecks.length} question{data.languageChecks.length === 1 ? '' : 's'}{' '}
            {data.languageChecks.length === 1 ? "doesn't" : "don't"} match {data.languageChecks.length === 1 ? 'its' : 'their'} script
          </h2>
          <p>
            The text is written in a different script from its language label. Look at the scan and choose — nothing is
            changed until you do. The error check can't start until every question here is answered.
          </p>
          <div className="paper-qc__language-table">
            <table>
              <thead>
                <tr><th>Q</th><th>Page</th><th>Labelled</th><th>Written in</th><th></th></tr>
              </thead>
              <tbody>
                {data.languageChecks.map((c) => (
                  <tr key={c.questionId}>
                    <td>{c.questionNumber}</td>
                    <td>{c.pageNumber ?? '—'}</td>
                    <td>{title(c.language ?? '—')}</td>
                    <td>{title(c.scriptLanguage)}</td>
                    <td className="paper-qc__language-actions">
                      {!data.locked && (
                        <>
                          <button type="button" className="paper-qc__outline" disabled={languageBusy}
                            onClick={() => decideLanguage([c.questionId], true)}>
                            Change to {title(c.scriptLanguage)}
                          </button>
                          <button type="button" className="paper-qc__outline" disabled={languageBusy}
                            onClick={() => decideLanguage([c.questionId], false)}>
                            Keep {title(c.language ?? '—')}
                          </button>
                        </>
                      )}
                      <button type="button" className="paper-qc__outline" disabled={c.pageNumber == null}
                        onClick={() => { setViewer(true); jumpTo(c.pageNumber); }}>
                        View scan
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {!data.locked && data.languageChecks.length > 1 && (
            <button type="button" className="paper-qc__outline" disabled={languageBusy}
              onClick={() => decideLanguage(data.languageChecks.map((c) => c.questionId), true)}>
              Change all to the detected language
            </button>
          )}
          {languageError && <p className="login-form__error">{languageError}</p>}
        </section>
      )}

      {subjectNotice && <p className="paper-qc__notice" role="status">{subjectNotice}</p>}

      {subjectAsk && (
        <div className="modal-backdrop" onClick={() => !subjectAsk.busy && setSubjectAsk(null)}>
          <div className="modal" onClick={(e) => e.stopPropagation()} role="dialog" aria-label="Change subject">
            <div className="modal__header">
              <h2>Change subject</h2>
              <button type="button" className="modal__close" onClick={() => setSubjectAsk(null)} aria-label="Close" disabled={subjectAsk.busy}>×</button>
            </div>
            <p className="modal__hint">
              Use this when the subject chosen at Receiving Manuscript is wrong. No question changes. Afterwards the
              "Relevant Questions" rule must run again before Question QC continues; recorded in the Transaction Log.
            </p>
            <label className="paper-qc__field">
              Subject
              <select value={subjectAsk.subjectId} disabled={subjectAsk.busy}
                onChange={(e) => setSubjectAsk({ ...subjectAsk, subjectId: e.target.value })}>
                <option value="">— select —</option>
                {subjects.map((s) => (
                  <option key={s.subjectId} value={s.subjectId}>{s.subjectName}</option>
                ))}
              </select>
            </label>
            {subjectAsk.error && <p className="login-form__error">{subjectAsk.error}</p>}
            <div className="paper-qc__card-actions">
              <button type="button" className="paper-qc__outline" onClick={() => setSubjectAsk(null)} disabled={subjectAsk.busy}>Cancel</button>
              <button type="button" className="paper-qc__primary" onClick={confirmSubjectChange}
                disabled={subjectAsk.busy || !subjectAsk.subjectId || subjectAsk.subjectId === data.subjectId}>
                Change subject
              </button>
            </div>
          </div>
        </div>
      )}

      {unlockAsk && (
        <div className="modal-backdrop" onClick={() => !unlockAsk.busy && setUnlockAsk(null)}>
          <div className="modal modal--wide" onClick={(e) => e.stopPropagation()} role="dialog" aria-label="Unlock Paper QC">
            <div className="modal__header">
              <h2>Unlock Paper QC?</h2>
              <button type="button" className="modal__close" onClick={() => setUnlockAsk(null)} aria-label="Close" disabled={unlockAsk.busy}>×</button>
            </div>
            <p className="paper-qc__warning" role="alert">
              All reviewed work in Question QC on this manuscript will be lost. Once Paper QC is finished, the full error
              check must run again, and every error found is reviewed again from the start.
            </p>
            <label className="paper-qc__field">
              Reason for unlocking (recorded in the Transaction Log)
              <textarea rows={3} value={unlockAsk.reason} disabled={unlockAsk.busy}
                onChange={(e) => setUnlockAsk({ ...unlockAsk, reason: e.target.value })} />
            </label>
            {unlockAsk.error && <p className="login-form__error">{unlockAsk.error}</p>}
            <div className="paper-qc__card-actions">
              <button type="button" className="paper-qc__outline" onClick={() => setUnlockAsk(null)} disabled={unlockAsk.busy}>Cancel</button>
              <button type="button" className="paper-qc__danger" onClick={confirmUnlock}
                disabled={unlockAsk.busy || !unlockAsk.reason.trim()}>
                Unlock and lose reviewed work
              </button>
            </div>
          </div>
        </div>
      )}

      <div className="paper-qc__split" ref={splitRef} style={splitHeight ? { height: splitHeight } : undefined}>
        {showOriginal ? (
          <aside className="paper-qc__viewer" aria-label="Original manuscript">
            <div className="paper-qc__viewer-head">
              <span className="paper-qc__label">Original manuscript</span>
              <button type="button" onClick={() => setViewer(false)}>Hide</button>
            </div>
            <div className="paper-qc__viewer-body">
              <ManuscriptDocumentViewer ref={viewerRef} transactionId={data.transactionId} />
            </div>
          </aside>
        ) : (
          <button type="button" className="paper-qc__rail" onClick={() => setViewer(true)} aria-label="Show original manuscript">
            <span aria-hidden="true">›</span>
            <span className="paper-qc__rail-text">Show original manuscript</span>
          </button>
        )}

        <div className="paper-qc__main">
          <div className="paper-qc__cards">
            <label className="paper-qc__stat paper-qc__stat--wide">
              <span className="paper-qc__label">Paper Config</span>
              <select value={paperConfigId} onChange={(e) => setPaperConfigId(e.target.value)}>
                <option value="">— select —</option>
                {paperConfigs.map((c) => (
                  <option key={c.paperConfigId} value={c.paperConfigId}>
                    {c.code} · {c.numberOfQuestions} questions · {c.paperType}
                  </option>
                ))}
              </select>
            </label>
            <div className="paper-qc__stat">
              <span className="paper-qc__label">Expected</span>
              <span className="paper-qc__stat-value">{selectedConfig?.numberOfQuestions ?? '—'}</span>
            </div>
            <div className="paper-qc__stat">
              <span className="paper-qc__label">Found</span>
              <span className="paper-qc__stat-value">{foundText || '0'}</span>
            </div>
            <div className={`paper-qc__stat paper-qc__stat--wide${data.gaps.length ? ' paper-qc__stat--warn' : ''}`}>
              <span className="paper-qc__label">Missing</span>
              <span className="paper-qc__stat-text">{missingText}</span>
            </div>
            {data.misreads.length > 0 && (
              <div className="paper-qc__stat paper-qc__stat--wide paper-qc__stat--warn">
                <span className="paper-qc__label">Numbers to check ({data.misreads.length})</span>
                <span className="paper-qc__stat-text">{misreadText}</span>
              </div>
            )}
          </div>

          <div className="paper-qc__toolbar">
            <div className="paper-qc__toolbar-group">
              <label className="paper-qc__field paper-qc__field--inline">
                Page
                <select value="" onChange={(e) => goToPage(e.target.value)}>
                  <option value="">Go to page…</option>
                  {pages.map((p) => (
                    <option key={p.page ?? 'unknown'} value={p.page ?? 'unknown'}>
                      {p.page ?? 'Unknown page'}
                      {pageHasWork(p.questions) ? ' · to check' : ''}
                    </option>
                  ))}
                </select>
              </label>
              <label className="paper-qc__field paper-qc__field--inline">
                Find
                <input
                  className="paper-qc__find"
                  placeholder="Q no."
                  value={findNumber}
                  onChange={(e) => setFindNumber(e.target.value)}
                  onKeyDown={(e) => e.key === 'Enter' && handleFind()}
                />
              </label>
              <label className="paper-qc__check">
                <input type="checkbox" checked={onlyGapPages} onChange={(e) => setOnlyGapPages(e.target.checked)} />
                Only pages to check
              </label>
            </div>
            <div className="paper-qc__toolbar-group">
              <span className="paper-qc__hint">
                {drafts.length === 0 ? 'No changes' : `${drafts.length} unsaved question${drafts.length === 1 ? '' : 's'}`}
              </span>
              <button
                type="button"
                className="paper-qc__primary"
                onClick={handleSave}
                disabled={drafts.length === 0 || saving || editor !== null}
                title={editor ? 'Finish or cancel the question being typed first' : undefined}
              >
                {saving ? 'Saving…' : 'Save & re-check count'}
              </button>
            </div>
          </div>
          {findError && <p className="login-form__error">{findError}</p>}
          {saveError && <p className="login-form__error">{saveError}</p>}
          {deleteError && !deleteAsk && <p className="login-form__error">{deleteError}</p>}
          {deleteAsk && (
            <div className="modal-backdrop" onClick={() => !deleteBusy && setDeleteAsk(null)}>
              <div className="modal modal--wide" onClick={(e) => e.stopPropagation()} role="dialog" aria-label="Delete question">
                <div className="modal__header">
                  <h2>Delete Q{deleteAsk.question.questionNumber}{deleteAsk.question.language ? ` (${title(deleteAsk.question.language)})` : ''}?</h2>
                  <button type="button" className="modal__close" onClick={() => setDeleteAsk(null)} aria-label="Close" disabled={deleteBusy}>×</button>
                </div>
                <p className="modal__hint">
                  The question is removed from the paper completely, with its error-check results. This can't be undone here —
                  it is recorded in the Transaction Log.
                </p>
                <p className="paper-qc__delete-preview">{deleteAsk.question.question.slice(0, 160)}{deleteAsk.question.question.length > 160 ? '…' : ''}</p>
                {deleteError && <p className="login-form__error">{deleteError}</p>}
                <div className="paper-qc__card-actions">
                  <button type="button" className="paper-qc__outline" onClick={() => setDeleteAsk(null)} disabled={deleteBusy}>Cancel</button>
                  <button type="button" className="paper-qc__danger" onClick={() => confirmDelete([deleteAsk.question.id])} disabled={deleteBusy}>
                    {deleteAsk.partner ? `Delete only the ${title(deleteAsk.question.language ?? '')} copy` : 'Delete'}
                  </button>
                  {deleteAsk.partner && (
                    <button
                      type="button"
                      className="paper-qc__danger"
                      onClick={() => confirmDelete([deleteAsk.question.id, deleteAsk.partner!.id])}
                      disabled={deleteBusy}
                    >
                      Delete both copies ({title(deleteAsk.question.language ?? '')} + {title(deleteAsk.partner.language ?? '')})
                    </button>
                  )}
                </div>
              </div>
            </div>
          )}
          {restoredCount > 0 && drafts.length + (editor ? 1 : 0) > 0 && (
            <p className="paper-qc__restored">
              Your unsaved work from before ({restoredCount} question{restoredCount === 1 ? '' : 's'}) is back — check it and
              click "Save &amp; re-check count".
            </p>
          )}

          <div className="paper-qc__list" ref={listRef}>

          {visiblePages.length === 0 && (
            <p className="group-search-results__empty">
              {onlyGapPages ? 'No missing or misread question numbers — untick "Only pages to check" to see the whole paper.' : 'No questions.'}
            </p>
          )}

          {visiblePages.map((p) => {
            const key = p.page == null ? 'unknown' : String(p.page);
            const left = hasColumns ? p.questions.filter((q) => q.printColumn !== 'RIGHT') : p.questions;
            const right = hasColumns ? p.questions.filter((q) => q.printColumn === 'RIGHT') : [];
            return (
              <section key={key} id={`paper-qc-page-${key}`} className="paper-qc__page">
                <h2 className="paper-qc__page-title">
                  <button type="button" onClick={() => jumpTo(p.page)}>{p.page == null ? 'Page unknown' : `Page ${p.page}`}</button>
                </h2>
                <div className={hasColumns ? 'paper-qc__columns' : 'paper-qc__single'}>
                  <div className="paper-qc__column">
                    {hasColumns && <span className="paper-qc__label">Left column</span>}
                    {renderColumn(left)}
                  </div>
                  {hasColumns && (
                    <div className="paper-qc__column">
                      <span className="paper-qc__label">Right column</span>
                      {renderColumn(right)}
                    </div>
                  )}
                </div>
              </section>
            );
          })}
          </div>
        </div>
      </div>

      {chartKeyboard && <TypingChartModal keyboard={chartKeyboard} onClose={() => setChartKeyboard(null)} />}

      {result && (
        <div className="modal-backdrop" role="presentation">
          <div className="modal modal--wide" role="dialog" aria-label="Number of Questions result">
            <div className="modal__header">
              <h2>Saved — question count re-checked</h2>
              <button type="button" className="modal__close" onClick={() => setResult(null)} aria-label="Close">×</button>
            </div>
            <div className={`paper-qc__verdict${result.check.passed ? '' : ' paper-qc__verdict--fail'}`}>
              <strong>Number of Questions — {result.check.passed ? 'Passed' : 'Not yet'}</strong>
              <span>
                Expected {result.check.expected} · Found{' '}
                {Object.entries(result.check.found).map(([label, count]) => `${count} ${title(label)}`).join(' · ')}
              </span>
              {result.check.problems.map((p, i) => (
                <span key={i} className="paper-qc__hint">{p}</span>
              ))}
            </div>
            <div className="modal__section">
              <span className="paper-qc__label">Saved changes</span>
              {result.saved.map((d) => (
                <span key={d.key}>
                  + Q{d.questionNumber}
                  {d.copies.map((c) => c.language).filter(Boolean).length ? ` (${d.copies.map((c) => title(c.language)).join(' + ')})` : ''}
                  {d.pageNumber ? `, page ${d.pageNumber}` : ''} — {d.position === 'AFTER' ? 'after' : 'before'} Q
                  {questionById.get(d.anchorQuestionId)?.questionNumber ?? '?'}
                </span>
              ))}
              <span className="paper-qc__hint">Recorded in the Transaction Log under your name.</span>
              {result.check.completion?.transferredNow && (
                <span className="paper-qc__done">
                  Review complete — the whole paper has been sent to Master Content automatically.
                </span>
              )}
              {result.check.completion && !result.check.completion.transferred && result.check.completion.remaining.length > 0 && (
                <span className="paper-qc__hint">
                  Goes to Master Content automatically when finished. Still to do: {result.check.completion.remaining.join(' · ')}.
                </span>
              )}
            </div>
            <div className="paper-qc__editor-actions">
              <button type="button" onClick={() => setResult(null)}>Back to paper</button>
              <button
                type="button"
                className="paper-qc__primary"
                onClick={() => navigate(`/question-qc?transaction=${encodeURIComponent(data.transactionId)}`)}
              >
                Continue to Question QC
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

/** Where a manuscript's unsaved Paper QC work is kept in this browser. */
function keptKey(transactionId: string, part: 'drafts' | 'editor'): string {
  return `qpaperqc-paperqc-${part}:${transactionId}`;
}

function readKept<T>(key: string): T | null {
  try {
    const raw = localStorage.getItem(key);
    return raw ? (JSON.parse(raw) as T) : null;
  } catch {
    return null;
  }
}

function keep(key: string, value: unknown): void {
  try {
    if (value === null || value === undefined) localStorage.removeItem(key);
    else localStorage.setItem(key, JSON.stringify(value));
  } catch {
    // storage full or blocked — the work stays on screen as before
  }
}
