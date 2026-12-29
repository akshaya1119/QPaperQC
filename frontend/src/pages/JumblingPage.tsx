import { useEffect, useMemo, useState } from 'react';
import { getEligibleManuscripts, type EligibleManuscript } from '../api/manuscriptQc';
import {
  acceptJumbling,
  downloadAnswerKeyTemplate,
  exportJumblingExcel,
  exportJumblingPdf,
  generateAnswerKeys,
  generateJumbling,
  generateJumblingFromExcel,
  AS_PER_EXCEL,
  getLatestAnswerKeyStatus,
  getLatestJumbling,
  getLatestJumblingExport,
  downloadJumbledCopy,
  downloadJumbledCopiesZip,
  type JumblingExportSummary,
  jumblingErrorMessage,
  startJumblingExport,
  uploadMasterKey,
  USER_DEFINED_PAGE_AND_QUESTION_REORDER,
  USER_DEFINED_PAGE_QUESTION_AND_OPTION_REORDER,
  USER_DEFINED_PAGE_REORDER,
  type AnswerKeyGenerateResult,
  type AnswerKeyStatus,
  type CopyExportInput,
  type CopyKeyInput,
  type JumblingExportRow,
  type JumblingExportStartResult,
  type JumblingResult,
  getJumblingSetup,
  type JumblingSetup,
} from '../api/jumbling';
import { lcm, letters, range, ruleOrder } from '../utils/jumblingCycles';
import JumbledBookletPreviewModal from '../components/JumbledBookletPreviewModal';
import Pager from '../components/Pager';
import './MasterContentTransferPage.css';

type LogicChoice = 'LOGIC1' | 'LOGIC2' | 'LOGIC3' | 'EXCEL';

const LOGIC_TYPE_BY_CHOICE: Record<LogicChoice, string> = {
  LOGIC1: USER_DEFINED_PAGE_REORDER,
  LOGIC2: USER_DEFINED_PAGE_AND_QUESTION_REORDER,
  LOGIC3: USER_DEFINED_PAGE_QUESTION_AND_OPTION_REORDER,
  EXCEL: AS_PER_EXCEL,
};

function logicChoiceFor(logicType: string): LogicChoice {
  if (logicType === AS_PER_EXCEL) return 'EXCEL';
  if (logicType === USER_DEFINED_PAGE_QUESTION_AND_OPTION_REORDER) return 'LOGIC3';
  if (logicType === USER_DEFINED_PAGE_AND_QUESTION_REORDER) return 'LOGIC2';
  return 'LOGIC1';
}

interface MappingRow {
  copyNumber: number;
  pageNumberInCopy: number;
  positionInCopy: string;
  optionNumberInCopy: string;
  pageNumberInMaster: number;
  questionNumberInMaster: string;
  optionInMaster: string;
}

/** Flattens each copy's question mapping into one row per question (blank option columns) followed
 * by one row per option — the "Question Options Mapping Table" shape. For Logic 1/2 (which don't
 * reorder options), each option pair's optionNumberInCopy/optionInMaster are always equal; for
 * Logic 3 they genuinely differ — the row shape doesn't need to know which logic produced them,
 * it just reads whatever each pair says. Page numbers come straight off each QuestionMapping
 * entry — they're the same for a question's row and all of its option rows. */
function buildMappingRows(result: JumblingResult): MappingRow[] {
  const rows: MappingRow[] = [];
  for (const copy of result.copies) {
    for (const q of copy.questionMapping) {
      rows.push({
        copyNumber: copy.copyIndex,
        pageNumberInCopy: q.pageNumberInCopy,
        positionInCopy: q.newQuestionNumber,
        optionNumberInCopy: '',
        pageNumberInMaster: q.pageNumberInMaster,
        questionNumberInMaster: q.originalQuestionNumber,
        optionInMaster: '',
      });
      for (const option of q.options) {
        rows.push({
          copyNumber: copy.copyIndex,
          pageNumberInCopy: q.pageNumberInCopy,
          positionInCopy: q.newQuestionNumber,
          optionNumberInCopy: option.optionNumberInCopy,
          pageNumberInMaster: q.pageNumberInMaster,
          questionNumberInMaster: q.originalQuestionNumber,
          optionInMaster: option.optionInMaster,
        });
      }
    }
  }
  return rows;
}

function parsePositions(input: string): number[] {
  return input
    .split(',')
    .map((s) => s.trim())
    .filter((s) => s.length > 0)
    .map((s) => Number(s));
}

/** A rule may name every position there is (spelling out the whole order), never more. */
function positionsAreValid(positions: number[], max?: number): boolean {
  return (
    positions.length >= 1 &&
    (max === undefined || positions.length <= max) &&
    positions.every((n) => Number.isInteger(n) && n > 0) &&
    new Set(positions).size === positions.length
  );
}

function parseLetterPositions(input: string): string[] {
  return input
    .split(',')
    .map((s) => s.trim().toUpperCase())
    .filter((s) => s.length > 0);
}

function letterPositionsAreValid(chosen: string[], max?: number): boolean {
  return chosen.length >= 1 && (max === undefined || chosen.length <= max) && new Set(chosen).size === chosen.length;
}

/**
 * Question Jumbling Interface. Three logics so far:
 * - Logic 1, "User Defined Reordering of Pages": a chained reorder of whole content pages.
 * - Logic 2, "User Defined Reordering of Pages and Questions within Pages": pages reorder exactly as in Logic 1,
 *   and within each (already-reordered) page, the questions also reorder, via a second,
 *   independently-chained rule from a second entered sequence.
 * - Logic 3, "User Defined Reordering of Pages and Questions within Pages and Options": pages and
 *   within-page questions reorder exactly as in Logic 2, and every question's own options also
 *   reorder, via a third, independently-chained rule (option letters, not numbers) shared across
 *   every question.
 * All three are fully deterministic and chained (copy 2 is built from copy 1, copy 3 from copy 2,
 * and so on — never re-applied to the master). Output right now is the computed page order and
 * old→new question/option mapping per copy, not a re-assembled IDML file — that's a separate,
 * later step.
 */
export default function JumblingPage() {
  const [manuscripts, setManuscripts] = useState<EligibleManuscript[] | null>(null);
  const [listError, setListError] = useState<string | null>(null);
  const [listLoading, setListLoading] = useState(false);
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0); // 0-based
  const [pageSize, setPageSize] = useState(25);
  const [acceptedByTransactionId, setAcceptedByTransactionId] = useState<Record<string, boolean>>({});

  // Answer Keys popup (opened from the list, per manuscript) — master key upload + per-copy generate.
  const [keysManuscript, setKeysManuscript] = useState<EligibleManuscript | null>(null);
  const [keysJumbling, setKeysJumbling] = useState<JumblingResult | null>(null);
  const [keysLoading, setKeysLoading] = useState(false);
  const [keysLoadError, setKeysLoadError] = useState<string | null>(null);
  const [keyStatus, setKeyStatus] = useState<AnswerKeyStatus | null>(null);
  const [keyUploadFile, setKeyUploadFile] = useState<File | null>(null);
  const [keyUploading, setKeyUploading] = useState(false);
  const [keyUploadError, setKeyUploadError] = useState<string | null>(null);
  const [keyDownloadingTemplate, setKeyDownloadingTemplate] = useState(false);
  const [keyGenerateSubfolder, setKeyGenerateSubfolder] = useState('');
  const [keyGenerateCopyInputs, setKeyGenerateCopyInputs] = useState<Record<number, CopyKeyInput>>({});
  const [keyGenerating, setKeyGenerating] = useState(false);
  const [keyGenerateError, setKeyGenerateError] = useState<string | null>(null);
  const [keyGenerateResult, setKeyGenerateResult] = useState<AnswerKeyGenerateResult | null>(null);

  const [active, setActive] = useState<EligibleManuscript | null>(null);
  const [logicChoice, setLogicChoice] = useState<LogicChoice>('LOGIC1');
  const [positionsInput, setPositionsInput] = useState('');
  const [questionPositionsInput, setQuestionPositionsInput] = useState('');
  const [optionPositionsInput, setOptionPositionsInput] = useState('');
  const [copyCount, setCopyCount] = useState(4);
  const [excelFile, setExcelFile] = useState<File | null>(null);
  const [setup, setSetup] = useState<JumblingSetup | null>(null);

  const [result, setResult] = useState<JumblingResult | null>(null);
  const [loadingLatest, setLoadingLatest] = useState(false);
  const [generating, setGenerating] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [copyFilter, setCopyFilter] = useState<string>('ALL');
  const [questionFilter, setQuestionFilter] = useState('');
  const [ignoreOptions, setIgnoreOptions] = useState(false);
  const [exporting, setExporting] = useState<'excel' | 'pdf' | null>(null);
  const [exportError, setExportError] = useState<string | null>(null);

  const [accepting, setAccepting] = useState(false);
  const [acceptError, setAcceptError] = useState<string | null>(null);

  // The IDML Export popup: destination sub-folder (batch-level) + one Filename/Series/Header/
  // Footer set per generated copy. Series/Header/Footer are captured now but not yet injected into
  // the generated file's own content — "we will customize their name in future".
  const [showExportModal, setShowExportModal] = useState(false);
  const [exportSubfolder, setExportSubfolder] = useState('');
  const [exportCopyInputs, setExportCopyInputs] = useState<Record<number, CopyExportInput>>({});
  const [exportStarting, setExportStarting] = useState(false);
  const [exportStartError, setExportStartError] = useState<string | null>(null);
  const [exportStartResult, setExportStartResult] = useState<JumblingExportStartResult | null>(null);
  const [showBookletPreview, setShowBookletPreview] = useState(false);

  const loadManuscripts = async () => {
    setListError(null);
    setListLoading(true);
    try {
      const list = await getEligibleManuscripts();
      setManuscripts(list);
      setPage(0);
      // Best-effort: figure out which manuscripts already have an accepted jumbling run, so the
      // "Keys" button can be enabled/disabled per row without a click-through.
      const entries = await Promise.all(
        list.map(async (m) => {
          try {
            const latest = await getLatestJumbling(m.transactionId);
            return [m.transactionId, !!latest?.acceptedBy] as const;
          } catch {
            return [m.transactionId, false] as const;
          }
        }),
      );
      setAcceptedByTransactionId(Object.fromEntries(entries));
    } catch {
      setListError('Could not load manuscripts');
    } finally {
      setListLoading(false);
    }
  };

  useEffect(() => {
    loadManuscripts();
  }, []);

  const filteredManuscripts = (manuscripts ?? []).filter((m) => {
    const query = search.trim().toLowerCase();
    if (!query) return true;
    return (
      (m.groupName ?? '').toLowerCase().includes(query) ||
      m.code.toLowerCase().includes(query) ||
      m.manuscriptName.toLowerCase().includes(query)
    );
  });

  const totalElements = filteredManuscripts.length;
  const totalPages = totalElements === 0 ? 0 : Math.ceil(totalElements / pageSize);
  const currentPage = totalPages === 0 ? 0 : Math.min(page, totalPages - 1);
  const pagedManuscripts = filteredManuscripts.slice(currentPage * pageSize, currentPage * pageSize + pageSize);

  const goToPage = (pageIndex: number) => {
    const clamped = Math.min(Math.max(0, pageIndex), Math.max(0, totalPages - 1));
    setPage(clamped);
  };

  const pager = (
    <Pager
      page={currentPage}
      pageSize={pageSize}
      totalElements={totalElements}
      totalPages={totalPages}
      shown={pagedManuscripts.length}
      disabled={listLoading}
      onPageChange={goToPage}
      onPageSizeChange={(size) => {
        setPageSize(size);
        setPage(0);
      }}
    />
  );

  const [latestExport, setLatestExport] = useState<JumblingExportSummary | null>(null);
  const [downloadingKey, setDownloadingKey] = useState<string | null>(null);
  const [downloadError, setDownloadError] = useState<string | null>(null);

  const loadLatestExport = (transactionId: string) =>
    getLatestJumblingExport(transactionId).then(setLatestExport).catch(() => setLatestExport(null));

  const runDownload = async (key: string, action: () => Promise<void>) => {
    setDownloadingKey(key);
    setDownloadError(null);
    try {
      await action();
    } catch {
      setDownloadError('Could not download — the file may no longer be on the server. Export the copies again.');
    } finally {
      setDownloadingKey(null);
    }
  };

  /** Download buttons for an export's saved copies: one per copy, and all of them as a ZIP. */
  const renderCopyDownloads = (
    transactionId: string,
    batchId: string,
    copies: { copyId: string; copyIndex: number; filename: string; success: boolean; error: string | null }[],
  ) => {
    const saved = copies.filter((c) => c.success);
    return (
      <div className="jumbling-downloads">
        <ul>
          {copies.map((c) => (
            <li key={c.copyId}>
              Copy {c.copyIndex} ({c.filename}):{' '}
              {c.success ? (
                <button
                  type="button"
                  className="login-form__toggle-password"
                  disabled={downloadingKey !== null}
                  onClick={() => runDownload(c.copyId, () => downloadJumbledCopy(transactionId, c.copyId, c.filename))}
                >
                  {downloadingKey === c.copyId ? 'Downloading…' : '↓ Download'}
                </button>
              ) : (
                <span className="login-form__error">Failed — {c.error ?? 'unknown error'}</span>
              )}
            </li>
          ))}
        </ul>
        {saved.length > 1 && (
          <button
            type="button"
            className="login-form__submit"
            disabled={downloadingKey !== null}
            onClick={() => runDownload(batchId, () => downloadJumbledCopiesZip(transactionId, batchId))}
          >
            {downloadingKey === batchId ? 'Preparing ZIP…' : `↓ Download all ${saved.length} copies (ZIP)`}
          </button>
        )}
        {downloadError && <p className="login-form__error">{downloadError}</p>}
      </div>
    );
  };

  const resetRunState = () => {
    setLogicChoice('LOGIC1');
    setPositionsInput('');
    setQuestionPositionsInput('');
    setOptionPositionsInput('');
    setCopyCount(4);
    setExcelFile(null);
    setResult(null);
    setError(null);
    setCopyFilter('ALL');
    setQuestionFilter('');
    setIgnoreOptions(false);
    setExportError(null);
    setAccepting(false);
    setAcceptError(null);
    setShowExportModal(false);
    setExportSubfolder('');
    setExportCopyInputs({});
    setExportStarting(false);
    setExportStartError(null);
    setExportStartResult(null);
  };

  const openManuscript = async (manuscript: EligibleManuscript) => {
    setActive(manuscript);
    resetRunState();
    setLatestExport(null);
    loadLatestExport(manuscript.transactionId);
    setLoadingLatest(true);
    try {
      const latest = await getLatestJumbling(manuscript.transactionId);
      if (latest) {
        setResult(latest);
        setLogicChoice(logicChoiceFor(latest.logicType));
        setPositionsInput(latest.positions.join(','));
        setQuestionPositionsInput(latest.questionPositions?.join(',') ?? '');
        setOptionPositionsInput(latest.optionPositions?.join(',') ?? '');
        setCopyCount(latest.copies.length);
      }
    } catch (err) {
      setError(jumblingErrorMessage(err));
    } finally {
      setLoadingLatest(false);
    }
  };

  const backToList = () => {
    setActive(null);
    resetRunState();
    loadManuscripts();
  };

  // What the rules are checked against — the pages as imported, the most questions on a page, the options.
  useEffect(() => {
    setSetup(null);
    if (!active) return;
    let cancelled = false;
    getJumblingSetup(active.transactionId)
      .then((value) => !cancelled && setSetup(value))
      .catch(() => undefined); // generating still validates on the server
    return () => {
      cancelled = true;
    };
  }, [active?.transactionId]);

  // Two-column papers offer only page reordering and As Per Excel.
  useEffect(() => {
    if (setup?.twoColumns && (logicChoice === 'LOGIC2' || logicChoice === 'LOGIC3')) {
      setLogicChoice('LOGIC1');
    }
  }, [setup?.twoColumns, logicChoice]);

  const pageUniverse = setup
    ? range(setup.lastPageMovable || setup.contentPages <= 1 ? setup.contentPages : setup.contentPages - 1)
    : null;
  const questionUniverse = setup ? range(setup.maxQuestionsPerPage) : null;
  const optionUniverse = setup ? letters(setup.optionCount) : null;

  const parsedPositions = parsePositions(positionsInput);
  const isExcel = logicChoice === 'EXCEL';
  const positionsValid = isExcel || positionsAreValid(parsedPositions, pageUniverse?.length);

  const parsedQuestionPositions = parsePositions(questionPositionsInput);
  const questionPositionsValid = logicChoice === 'LOGIC1' || isExcel || positionsAreValid(parsedQuestionPositions, questionUniverse?.length);

  const parsedOptionPositions = parseLetterPositions(optionPositionsInput);
  const optionPositionsValid = (logicChoice !== 'LOGIC3' && !isExcel) || (isExcel && optionPositionsInput.trim() === '') || letterPositionsAreValid(parsedOptionPositions, optionUniverse?.length);

  // Copies until the original order comes back — all the rules in use repeat together.
  const distinctCycle = (() => {
    if (isExcel || !pageUniverse || !questionUniverse || !optionUniverse) return null;
    const orders = [ruleOrder(parsedPositions, pageUniverse)];
    if (logicChoice !== 'LOGIC1') orders.push(ruleOrder(parsedQuestionPositions, questionUniverse));
    if (logicChoice === 'LOGIC3') orders.push(ruleOrder(parsedOptionPositions, optionUniverse));
    if (orders.some((o) => o === null)) return null;
    return (orders as number[]).reduce(lcm, 1);
  })();

  const repeatWarning = (count: number, cycle: number): string | null => {
    if (count < cycle) return null;
    const repeats: string[] = [];
    for (let copy = cycle; copy <= count && repeats.length < 4; copy++) {
      const same = copy % cycle;
      repeats.push(`Copy ${copy} = ${same === 0 ? 'original' : `Copy ${same}`}`);
    }
    return `You asked for ${count} copies, but these rules give only ${cycle - 1} set${cycle - 1 === 1 ? '' : 's'} `
      + `different from the original: ${repeats.join(', ')}${count - cycle >= 4 ? ', …' : ''}.`;
  };

  const handleGenerate = async () => {
    if (!active || !positionsValid || !questionPositionsValid || !optionPositionsValid) return;
    if (isExcel && !excelFile) return;
    const warning = distinctCycle === null ? null : repeatWarning(copyCount, distinctCycle);
    if (warning && !window.confirm(`${warning}\n\nGenerate anyway? (Better: choose a different rule.)`)) return;
    setError(null);
    setGenerating(true);
    try {
      if (isExcel && excelFile) {
        setResult(await generateJumblingFromExcel(active.transactionId, excelFile, parsedOptionPositions));
        return;
      }
      const logicType = LOGIC_TYPE_BY_CHOICE[logicChoice];
      const questionPositions = logicChoice === 'LOGIC2' || logicChoice === 'LOGIC3' ? parsedQuestionPositions : undefined;
      const optionPositions = logicChoice === 'LOGIC3' ? parsedOptionPositions : undefined;
      setResult(await generateJumbling(
        active.transactionId, logicType, parsedPositions, questionPositions, optionPositions, copyCount));
    } catch (err) {
      setError(jumblingErrorMessage(err));
    } finally {
      setGenerating(false);
    }
  };

  /** "2", or "2 (Set C)" for an As Per Excel run, so a copy can be matched to the sheet's set. */
  const copyTag = (r: JumblingResult, copyIndex: number): string => {
    const label = r.setLabels?.[copyIndex - 1];
    return label ? `${copyIndex} (Set ${label})` : String(copyIndex);
  };

  const isAccepted = !!result?.acceptedBy;

  const handleAccept = async () => {
    if (!active || !result || accepting) return;
    setAcceptError(null);
    setAccepting(true);
    try {
      await acceptJumbling(active.transactionId);
      // Re-fetch so acceptedBy/acceptedAt come straight from the server — the source of truth
      // that survives logout/login, not something we synthesize client-side.
      const latest = await getLatestJumbling(active.transactionId);
      if (latest) {
        setResult(latest);
      }
    } catch (err) {
      setAcceptError(jumblingErrorMessage(err));
    } finally {
      setAccepting(false);
    }
  };

  const openExportModal = () => {
    if (!result) return;
    const inputs: Record<number, CopyExportInput> = {};
    for (const copy of result.copies) {
      inputs[copy.copyIndex] = { copyIndex: copy.copyIndex, filename: '', series: '', header: '', footer: '' };
    }
    setExportCopyInputs(inputs);
    setExportSubfolder('');
    setExportStartError(null);
    setExportStartResult(null);
    setShowExportModal(true);
  };

  const updateExportCopyInput = (copyIndex: number, field: keyof CopyExportInput, value: string) => {
    setExportCopyInputs((prev) => ({
      ...prev,
      [copyIndex]: { ...prev[copyIndex], [field]: value },
    }));
  };

  const exportFilenames = Object.values(exportCopyInputs).map((c) => c.filename.trim());
  const exportInputsValid =
    exportFilenames.length > 0 &&
    exportFilenames.every((f) => f.length > 0) &&
    new Set(exportFilenames).size === exportFilenames.length;

  const handleStartExport = async () => {
    if (!active || !exportInputsValid || exportStarting) return;
    setExportStartError(null);
    setExportStarting(true);
    try {
      const copies = Object.values(exportCopyInputs);
      setExportStartResult(await startJumblingExport(active.transactionId, exportSubfolder, copies));
      loadLatestExport(active.transactionId);
    } catch (err) {
      setExportStartError(jumblingErrorMessage(err));
    } finally {
      setExportStarting(false);
    }
  };

  const openKeysModal = async (manuscript: EligibleManuscript) => {
    setKeysManuscript(manuscript);
    setKeysJumbling(null);
    setKeysLoadError(null);
    setKeyStatus(null);
    setKeyUploadFile(null);
    setKeyUploadError(null);
    setKeyGenerateSubfolder('');
    setKeyGenerateCopyInputs({});
    setKeyGenerateError(null);
    setKeyGenerateResult(null);
    setKeysLoading(true);
    try {
      const [latest, status] = await Promise.all([
        getLatestJumbling(manuscript.transactionId),
        getLatestAnswerKeyStatus(manuscript.transactionId),
      ]);
      setKeysJumbling(latest);
      setKeyStatus(status);
      if (latest) {
        const inputs: Record<number, CopyKeyInput> = {};
        for (const copy of latest.copies) {
          inputs[copy.copyIndex] = { copyIndex: copy.copyIndex, filename: '' };
        }
        setKeyGenerateCopyInputs(inputs);
      }
    } catch (err) {
      setKeysLoadError(jumblingErrorMessage(err));
    } finally {
      setKeysLoading(false);
    }
  };

  const closeKeysModal = () => {
    setKeysManuscript(null);
  };

  const handleDownloadKeyTemplate = async () => {
    if (!keysManuscript || keyDownloadingTemplate) return;
    setKeyDownloadingTemplate(true);
    try {
      await downloadAnswerKeyTemplate(keysManuscript.transactionId);
    } catch (err) {
      setKeyUploadError(jumblingErrorMessage(err));
    } finally {
      setKeyDownloadingTemplate(false);
    }
  };

  const handleUploadKey = async () => {
    if (!keysManuscript || !keyUploadFile || keyUploading) return;
    setKeyUploadError(null);
    setKeyUploading(true);
    try {
      const upload = await uploadMasterKey(keysManuscript.transactionId, keyUploadFile);
      setKeyStatus({ uploaded: true, questionCount: upload.questionCount, uploadedBy: upload.uploadedBy, uploadedAt: upload.uploadedAt });
      setKeyUploadFile(null);
    } catch (err) {
      setKeyUploadError(jumblingErrorMessage(err));
    } finally {
      setKeyUploading(false);
    }
  };

  const updateKeyGenerateCopyInput = (copyIndex: number, filename: string) => {
    setKeyGenerateCopyInputs((prev) => ({ ...prev, [copyIndex]: { copyIndex, filename } }));
  };

  const keyGenerateFilenames = Object.values(keyGenerateCopyInputs).map((c) => c.filename.trim());
  const keyGenerateInputsValid =
    keyGenerateFilenames.length > 0 &&
    keyGenerateFilenames.every((f) => f.length > 0) &&
    new Set(keyGenerateFilenames).size === keyGenerateFilenames.length;

  const handleGenerateKeys = async () => {
    if (!keysManuscript || !keyStatus?.uploaded || !keyGenerateInputsValid || keyGenerating) return;
    setKeyGenerateError(null);
    setKeyGenerating(true);
    try {
      const copies = Object.values(keyGenerateCopyInputs);
      setKeyGenerateResult(await generateAnswerKeys(keysManuscript.transactionId, keyGenerateSubfolder, copies));
    } catch (err) {
      setKeyGenerateError(jumblingErrorMessage(err));
    } finally {
      setKeyGenerating(false);
    }
  };

  const mappingRows = useMemo(() => (result ? buildMappingRows(result) : []), [result]);

  const filteredMappingRows = useMemo(() => {
    const question = questionFilter.trim().toLowerCase();
    return mappingRows.filter((row) => {
      if (copyFilter !== 'ALL' && String(row.copyNumber) !== copyFilter) return false;
      if (question && !row.questionNumberInMaster.toLowerCase().includes(question)) return false;
      // Ignore Options: keep only the "question" rows — the ones with no option in either column
      // (blank/empty), i.e. drop every per-option (A/B/C/D) row.
      if (ignoreOptions && (row.optionNumberInCopy.trim() !== '' || row.optionInMaster.trim() !== '')) return false;
      return true;
    });
  }, [mappingRows, copyFilter, questionFilter, ignoreOptions]);

  const toExportRows = (rows: MappingRow[]): JumblingExportRow[] =>
    rows.map((r) => ({
      copyNumber: r.copyNumber,
      pageNumberInCopy: String(r.pageNumberInCopy),
      positionInCopy: r.positionInCopy,
      optionNumberInCopy: r.optionNumberInCopy,
      pageNumberInMaster: String(r.pageNumberInMaster),
      questionNumberInMaster: r.questionNumberInMaster,
      optionInMaster: r.optionInMaster,
    }));

  const handleExport = async (format: 'excel' | 'pdf') => {
    if (!active || filteredMappingRows.length === 0) return;
    setExportError(null);
    setExporting(format);
    try {
      const rows = toExportRows(filteredMappingRows);
      if (format === 'excel') {
        await exportJumblingExcel(active.manuscriptName, rows);
      } else {
        await exportJumblingPdf(active.manuscriptName, rows);
      }
    } catch (err) {
      setExportError(jumblingErrorMessage(err));
    } finally {
      setExporting(null);
    }
  };

  // Not allowed on a "Multiple"-subject manuscript until a logic for its alternative language
  // sections (which reuse question numbers) is decided — the backend refuses it too.
  if (active && (active.subjectName ?? '').trim().toLowerCase() === 'multiple') {
    return (
      <div className="master-content-transfer-page">
        <button type="button" className="login-form__toggle-password" onClick={backToList}>
          ← Back to list
        </button>
        <div className="master-content-transfer-page__header">
          <h2>{active.manuscriptName}</h2>
          <p className="master-content-transfer-page__meta">
            {active.groupName ?? '—'} · {active.code}
          </p>
        </div>
        <p className="login-form__error">
          Jumbling isn't available yet for manuscripts whose subject is "{active.subjectName}". Their alternative
          language sections reuse the same question numbers, and the logic for jumbling them hasn't been decided.
        </p>
      </div>
    );
  }

  if (active) {
    return (
      <div className="master-content-transfer-page">
        <button type="button" className="login-form__toggle-password" onClick={backToList}>
          ← Back to list
        </button>

        <div className="master-content-transfer-page__header">
          <h2>{active.manuscriptName}</h2>
          <p className="master-content-transfer-page__meta">
            {active.groupName ?? '—'} · {active.code}
          </p>
        </div>

        <div className="master-content-transfer-page__status">
          <p>
            <strong>Logic</strong>
          </p>
          <label style={{ marginRight: '1.5rem' }}>
            <input
              type="radio"
              name="logicChoice"
              checked={logicChoice === 'LOGIC1'}
              onChange={() => setLogicChoice('LOGIC1')}
            />{' '}
            Reordering of Pages
          </label>
          <label style={{ marginRight: '1.5rem' }}>
            <input
              type="radio"
              name="logicChoice"
              checked={logicChoice === 'LOGIC2'}
              disabled={!!setup?.twoColumns}
              onChange={() => setLogicChoice('LOGIC2')}
            />{' '}
            Reordering of Pages and Questions within Pages
          </label>
          <label style={{ marginRight: '1.5rem' }}>
            <input
              type="radio"
              name="logicChoice"
              checked={logicChoice === 'LOGIC3'}
              disabled={!!setup?.twoColumns}
              onChange={() => setLogicChoice('LOGIC3')}
            />{' '}
            Reordering of Pages and Questions within Pages and Options
          </label>
          <label>
            <input
              type="radio"
              name="logicChoice"
              checked={logicChoice === 'EXCEL'}
              onChange={() => setLogicChoice('EXCEL')}
            />{' '}
            As Per Excel
          </label>
          {setup?.twoColumns && (
            <p className="master-content-transfer-page__meta" style={{ marginTop: '0.25rem' }}>
              This paper is in two columns, so its pages are packed by question height: reordering questions within a page
              could leave a page that no longer fits its columns. Use Reordering of Pages or As Per Excel.
            </p>
          )}

          <p className="master-content-transfer-page__meta" style={{ marginTop: '0.5rem' }}>
            {logicChoice === 'LOGIC1' &&
              'Enter distinct content-page positions (comma-separated) — as many as you like, up to every page that can move. The first copy places those pages first, then the rest of the content pages in order. Each further copy applies the same rule again to the previous copy, not to the master. The last content page stays last unless it is nearly as full as the others (see the note below and the Jumbling Master); rough-work pages are never jumbled.'}
            {logicChoice === 'LOGIC2' &&
              'Pages reorder exactly as in Logic 1. Within each page, questions also reorder: enter distinct positions among that page’s questions (comma-separated) — e.g. "2,3" means the page’s 2nd question becomes the 1st question on that page in Copy 1, its 3rd question becomes the 2nd, and so on. Each further copy chains the same rule again, for both pages and questions.'}
            {logicChoice === 'EXCEL' &&
              'Upload a jumble chart (.xlsx): a "Question Number" column and one column per set (Set A, Set B…). Each cell is the new number that question takes in that set — e.g. row 1 under Set B = 51 means Q1 becomes Q51 in Set B. Every set that differs from the original becomes one copy, in the order of the sheet. Questions are placed exactly as the sheet says, on any page; every set uses exactly the same number of pages as the original, with the questions spread by their real heights, so a page can hold more or fewer questions than before. A question is never split across pages; a set that can’t fit on that many pages is refused, with how much room is missing. Optionally, the options of the questions that land on page 1 of each set are reordered by the option order you type — e.g. "B,C" makes option B the new (A), C the new (B), the rest following in order — applied again set after set (Set C takes Set B’s order one step further); questions with an "All of the above"-type option keep theirs. Rough-work pages are never jumbled.'}
            {logicChoice === 'LOGIC3' &&
              'Pages and within-page questions reorder exactly as in Logic 2. Every question’s own options also reorder, using one shared rule: enter distinct option letters (comma-separated) — e.g. "B,C" means each question’s option B becomes its option A (1st), option C becomes its option B (2nd), and so on, remaining options filling in ascending order. Each further copy chains the same rule again, for pages, questions, and options.'}
          </p>

          {isExcel && (
            <label className="login-form__field">
              <span>Jumble chart (.xlsx)</span>
              <input
                type="file"
                accept=".xlsx,.xls"
                onChange={(e) => setExcelFile(e.target.files?.[0] ?? null)}
              />
            </label>
          )}

          {isExcel && (
            <label className="login-form__field" style={{ marginTop: '0.75rem' }}>
              <span>Option order for the questions on page 1 (e.g. B,C) — leave empty to keep options as they are</span>
              <input
                type="text"
                value={optionPositionsInput}
                onChange={(e) => setOptionPositionsInput(e.target.value)}
                placeholder="B,C"
              />
            </label>
          )}

          {!isExcel && (
          <label className="login-form__field">
            <span>Page positions (e.g. 5,4,7,9,12)</span>
            <input
              type="text"
              value={positionsInput}
              onChange={(e) => setPositionsInput(e.target.value)}
              placeholder="5,4,7,9,12"
            />
          </label>
          )}

          {(logicChoice === 'LOGIC2' || logicChoice === 'LOGIC3') && (
            <label className="login-form__field" style={{ marginTop: '0.75rem' }}>
              <span>Question order within page (e.g. 2,3)</span>
              <input
                type="text"
                value={questionPositionsInput}
                onChange={(e) => setQuestionPositionsInput(e.target.value)}
                placeholder="2,3"
              />
            </label>
          )}

          {logicChoice === 'LOGIC3' && (
            <label className="login-form__field" style={{ marginTop: '0.75rem' }}>
              <span>Option order (e.g. B,C)</span>
              <input
                type="text"
                value={optionPositionsInput}
                onChange={(e) => setOptionPositionsInput(e.target.value)}
                placeholder="B,C"
              />
            </label>
          )}

          {setup?.lastPageNote && (
            <p className="master-content-transfer-page__meta" style={{ marginTop: '0.5rem' }}>
              {setup.lastPageNote}
            </p>
          )}

          {isExcel && result?.copies.some((c) => c.tightSpacing != null) && (
            <p className="master-content-transfer-page__meta" style={{ marginTop: '0.5rem' }}>
              To keep the same number of pages as the original, the space around questions was reduced:{' '}
              {result.copies
                .filter((c) => c.tightSpacing != null)
                .map((c) => `${result.setLabels?.[c.copyIndex - 1] ? `Set ${result.setLabels[c.copyIndex - 1]}` : `Copy ${c.copyIndex}`} to ${c.tightSpacing} pt`)
                .join(', ')}{' '}
              (never below 3 pt; nothing else about the questions changes).
            </p>
          )}

          {isExcel && result?.skippedSets && result.skippedSets.length > 0 && (
            <p className="master-content-transfer-page__meta" style={{ marginTop: '0.5rem' }}>
              Left out (same as the original): {result.skippedSets.map((l) => `Set ${l}`).join(', ')}.
            </p>
          )}

          {!isExcel && (
          <label className="login-form__field" style={{ marginTop: '0.75rem' }}>
            <span>Number of copies</span>
            <input
              type="number"
              min={1}
              max={50}
              value={copyCount}
              onChange={(e) => setCopyCount(Math.max(1, Number(e.target.value)))}
              style={{ width: '5rem' }}
            />
          </label>
          )}

          {distinctCycle !== null && (
            <p
              className={repeatWarning(copyCount, distinctCycle) ? 'login-form__error' : 'master-content-transfer-page__meta'}
              style={{ marginTop: '0.5rem' }}
            >
              {distinctCycle === 1
                ? 'These rules change nothing — every copy would be the same as the original.'
                : `These rules give ${distinctCycle - 1} set${distinctCycle - 1 === 1 ? '' : 's'} different from the original before it repeats (Copy ${distinctCycle} would be the same as the original).`}
              {repeatWarning(copyCount, distinctCycle) && <><br />{repeatWarning(copyCount, distinctCycle)} Choose a different rule.</>}
            </p>
          )}

          {error && <p className="login-form__error">{error}</p>}
          {acceptError && <p className="login-form__error">{acceptError}</p>}

          <div style={{ marginTop: '0.75rem' }}>
            <button
              type="button"
              className="login-form__submit"
              onClick={handleGenerate}
              disabled={!positionsValid || !questionPositionsValid || !optionPositionsValid || (isExcel && !excelFile) || generating || loadingLatest}
              style={{ marginRight: '0.75rem' }}
            >
              {generating ? 'Generating…' : 'Generate'}
            </button>
            <button
              type="button"
              className="login-form__submit"
              onClick={handleAccept}
              disabled={!result || isAccepted || accepting || loadingLatest}
              style={{ marginRight: '0.75rem' }}
            >
              {accepting ? 'Accepting…' : isAccepted ? 'Accepted' : 'Accept'}
            </button>
            <button
              type="button"
              className="login-form__submit"
              onClick={openExportModal}
              disabled={!isAccepted}
              style={{ marginRight: '0.75rem' }}
            >
              Export
            </button>
            <button
              type="button"
              className="login-form__toggle-password"
              onClick={() => setShowBookletPreview(true)}
              disabled={!result}
            >
              Preview Full Booklet (All Series)
            </button>
          </div>
          {showBookletPreview && active && result && (
            <JumbledBookletPreviewModal
              transactionId={active.transactionId}
              manuscriptName={active.manuscriptName}
              result={result}
              exportCopyInputs={exportCopyInputs}
              onClose={() => setShowBookletPreview(false)}
            />
          )}
          {isAccepted && result?.acceptedAt && (
            <p className="master-content-transfer-page__meta" style={{ marginTop: '0.25rem' }}>
              Accepted by {result.acceptedBy} on {new Date(result.acceptedAt).toLocaleString()}
            </p>
          )}
          {latestExport && active && !showExportModal && (
            <div style={{ marginTop: '0.75rem' }}>
              <p className="master-content-transfer-page__meta">
                <strong>Jumbled copies</strong> — exported by {latestExport.exportedBy} on{' '}
                {new Date(latestExport.exportedAt).toLocaleString()}
              </p>
              {renderCopyDownloads(active.transactionId, latestExport.batchId, latestExport.copies)}
            </div>
          )}
        </div>

        {loadingLatest && <p className="master-content-transfer-page__meta">Loading latest run…</p>}

        {result && (
          <div className="master-content-transfer-page__results">
            <div className="master-content-transfer-page__status">
              <p>
                <strong>Question Options Mapping</strong>
              </p>
              {(result.optionsKeptInPlace?.length ?? 0) > 0 && (
                <p className="master-content-transfer-page__meta">
                  Options not jumbled for {result.optionsKeptInPlace!.length} question
                  {result.optionsKeptInPlace!.length === 1 ? '' : 's'} with a pinned option (e.g. &quot;All of the above&quot;):{' '}
                  {result.optionsKeptInPlace!.map((q) => `Q${q}`).join(', ')}
                </p>
              )}

              <label style={{ marginRight: '1.5rem' }}>
                Copy Number{' '}
                <select value={copyFilter} onChange={(e) => setCopyFilter(e.target.value)}>
                  <option value="ALL">All</option>
                  {result.copies.map((copy) => (
                    <option key={copy.copyIndex} value={String(copy.copyIndex)}>
                      {copyTag(result, copy.copyIndex)}
                    </option>
                  ))}
                </select>
              </label>

              <label style={{ marginRight: '1.5rem' }}>
                Question Number{' '}
                <input
                  type="text"
                  value={questionFilter}
                  onChange={(e) => setQuestionFilter(e.target.value)}
                  placeholder="e.g. 05"
                  style={{ width: '6rem' }}
                />
              </label>

              <label>
                <input
                  type="checkbox"
                  checked={ignoreOptions}
                  onChange={(e) => setIgnoreOptions(e.target.checked)}
                />{' '}
                Ignore Options (questions only)
              </label>

              <div style={{ marginTop: '0.75rem' }}>
                <button
                  type="button"
                  className="login-form__toggle-password"
                  onClick={() => handleExport('excel')}
                  disabled={exporting !== null || filteredMappingRows.length === 0}
                  style={{ marginRight: '0.75rem' }}
                >
                  {exporting === 'excel' ? 'Exporting…' : 'Export to Excel'}
                </button>
                <button
                  type="button"
                  className="login-form__toggle-password"
                  onClick={() => handleExport('pdf')}
                  disabled={exporting !== null || filteredMappingRows.length === 0}
                >
                  {exporting === 'pdf' ? 'Exporting…' : 'Export to PDF'}
                </button>
              </div>

              {exportError && <p className="login-form__error">{exportError}</p>}
            </div>

            <table className="group-table">
              <thead>
                <tr>
                  <th>Copy Number</th>
                  <th>Page Number in Copy</th>
                  <th>Position in Copy</th>
                  <th>Option Number in Copy</th>
                  <th>Page Number in Master</th>
                  <th>Question Number in Master</th>
                  <th>Option In Master</th>
                </tr>
              </thead>
              <tbody>
                {filteredMappingRows.map((row, i) => (
                  <tr key={`${row.copyNumber}-${row.positionInCopy}-${row.optionNumberInCopy || 'Q'}-${i}`}>
                    <td>{row.copyNumber}</td>
                    <td>{row.pageNumberInCopy}</td>
                    <td>{row.positionInCopy}</td>
                    <td>{row.optionNumberInCopy}</td>
                    <td>{row.pageNumberInMaster}</td>
                    <td>{row.questionNumberInMaster}</td>
                    <td>{row.optionInMaster}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            {filteredMappingRows.length === 0 && (
              <p className="group-search-results__empty">No rows match the current filters.</p>
            )}
          </div>
        )}

        {showExportModal && result && (
          <div
            style={{
              position: 'fixed', inset: 0, background: 'rgba(0,0,0,0.4)',
              display: 'flex', alignItems: 'center', justifyContent: 'center', zIndex: 1000,
            }}
          >
            <div
              className="master-content-transfer-page__status"
              style={{ background: 'var(--color-bg, #fff)', maxWidth: '48rem', width: '90%', maxHeight: '85vh', overflowY: 'auto' }}
            >
              <p>
                <strong>Export IDML Files</strong>
              </p>

              <label className="login-form__field">
                <span>Destination sub-folder</span>
                <input
                  type="text"
                  value={exportSubfolder}
                  onChange={(e) => setExportSubfolder(e.target.value)}
                  placeholder="e.g. Final Sets"
                />
              </label>

              <table className="group-table" style={{ marginTop: '0.75rem' }}>
                <thead>
                  <tr>
                    <th>Copy</th>
                    <th>Filename</th>
                    <th>Series</th>
                    <th>Header</th>
                    <th>Footer</th>
                  </tr>
                </thead>
                <tbody>
                  {result.copies.map((copy) => {
                    const input = exportCopyInputs[copy.copyIndex] ?? {
                      copyIndex: copy.copyIndex, filename: '', series: '', header: '', footer: '',
                    };
                    return (
                      <tr key={copy.copyIndex}>
                        <td>{copyTag(result, copy.copyIndex)}</td>
                        <td>
                          <input
                            type="text"
                            value={input.filename}
                            onChange={(e) => updateExportCopyInput(copy.copyIndex, 'filename', e.target.value)}
                            placeholder="e.g. SetA.idml"
                            style={{ width: '9rem' }}
                          />
                        </td>
                        <td>
                          <input
                            type="text"
                            value={input.series}
                            onChange={(e) => updateExportCopyInput(copy.copyIndex, 'series', e.target.value)}
                            style={{ width: '6rem' }}
                          />
                        </td>
                        <td>
                          <input
                            type="text"
                            value={input.header}
                            onChange={(e) => updateExportCopyInput(copy.copyIndex, 'header', e.target.value)}
                            style={{ width: '8rem' }}
                          />
                        </td>
                        <td>
                          <input
                            type="text"
                            value={input.footer}
                            onChange={(e) => updateExportCopyInput(copy.copyIndex, 'footer', e.target.value)}
                            style={{ width: '8rem' }}
                          />
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>

              {exportStartError && <p className="login-form__error">{exportStartError}</p>}

              {exportStartResult && (
                <div style={{ marginTop: '0.75rem' }}>
                  <p>
                    <strong>Results</strong>
                  </p>
                  {active && renderCopyDownloads(active.transactionId, exportStartResult.batchId, exportStartResult.results)}
                </div>
              )}

              <div style={{ marginTop: '1rem' }}>
                <button
                  type="button"
                  className="login-form__submit"
                  onClick={handleStartExport}
                  disabled={!exportInputsValid || exportStarting}
                  style={{ marginRight: '0.75rem' }}
                >
                  {exportStarting ? 'Starting…' : 'Start'}
                </button>
                <button type="button" className="login-form__toggle-password" onClick={() => setShowExportModal(false)}>
                  Close
                </button>
              </div>
            </div>
          </div>
        )}
      </div>
    );
  }

  return (
    <div className="master-content-transfer-page">
      <div className="master-content-transfer-page__toolbar">
        <input
          className="master-content-transfer-page__search"
          placeholder="Search by group, code, or manuscript name"
          value={search}
          onChange={(e) => {
            setSearch(e.target.value);
            setPage(0);
          }}
        />
        <button type="button" className="login-form__toggle-password" onClick={loadManuscripts} disabled={listLoading}>
          {listLoading ? 'Refreshing…' : 'Refresh'}
        </button>
      </div>

      {listError && <p className="login-form__error">{listError}</p>}

      {manuscripts && (
        <div className="master-content-transfer-page__results">
          {filteredManuscripts.length === 0 ? (
            <p className="group-search-results__empty">No manuscripts are ready for jumbling yet.</p>
          ) : (
            <>
              {pager}
              <table className="group-table master-content-transfer-page__list-table">
                <thead>
                  <tr>
                    <th>S.N.</th>
                    <th>Group</th>
                    <th>Code</th>
                    <th>Manuscript Name</th>
                    <th>Action</th>
                  </tr>
                </thead>
                <tbody>
                  {pagedManuscripts.map((m, index) => (
                    <tr key={m.transactionId} className="group-table__row--clickable" onClick={() => openManuscript(m)}>
                      <td>{currentPage * pageSize + index + 1}</td>
                      <td>{m.groupName ?? '—'}</td>
                      <td>{m.code}</td>
                      <td>{m.manuscriptName}</td>
                      <td>
                        <button
                          type="button"
                          className="master-content-transfer-page__action-icon-btn"
                          title="Open"
                          aria-label="Open"
                          onClick={(e) => { e.stopPropagation(); openManuscript(m); }}
                          style={{ marginRight: '0.4rem' }}
                        >
                          <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                            <path d="M1 12s4-7 11-7 11 7 11 7-4 7-11 7-11-7-11-7z" />
                            <circle cx="12" cy="12" r="3" />
                          </svg>
                        </button>
                        <button
                          type="button"
                          className="master-content-transfer-page__action-icon-btn"
                          disabled={!acceptedByTransactionId[m.transactionId]}
                          title={acceptedByTransactionId[m.transactionId] ? 'Answer Keys' : 'Accept a jumbling run first'}
                          aria-label={acceptedByTransactionId[m.transactionId] ? 'Answer Keys' : 'Accept a jumbling run first'}
                          onClick={(e) => { e.stopPropagation(); openKeysModal(m); }}
                        >
                          <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                            <circle cx="7.5" cy="15.5" r="4.5" />
                            <path d="M10.8 12.2L21 2" />
                            <path d="M17 6l3 3" />
                            <path d="M14.5 8.5l2.5 2.5" />
                          </svg>
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              {pager}
            </>
          )}
        </div>
      )}

      {keysManuscript && (
        <div
          style={{
            position: 'fixed', inset: 0, background: 'rgba(0,0,0,0.4)',
            display: 'flex', alignItems: 'center', justifyContent: 'center', zIndex: 1000,
          }}
        >
          <div
            className="master-content-transfer-page__status"
            style={{ background: 'var(--color-bg, #fff)', maxWidth: '48rem', width: '90%', maxHeight: '85vh', overflowY: 'auto' }}
          >
            <p>
              <strong>Answer Keys — {keysManuscript.manuscriptName}</strong>
            </p>

            {keysLoading && <p className="master-content-transfer-page__meta">Loading…</p>}
            {keysLoadError && <p className="login-form__error">{keysLoadError}</p>}

            {!keysLoading && !keysLoadError && (
              <>
                <div style={{ marginTop: '0.75rem' }}>
                  <p>
                    <strong>Master Key</strong>
                  </p>
                  {keyStatus?.uploaded ? (
                    <p className="master-content-transfer-page__meta">
                      {keyStatus.questionCount} questions on file — uploaded by {keyStatus.uploadedBy}
                      {keyStatus.uploadedAt ? ` on ${new Date(keyStatus.uploadedAt).toLocaleString()}` : ''}
                    </p>
                  ) : (
                    <p className="master-content-transfer-page__meta">No master key uploaded yet.</p>
                  )}

                  <button
                    type="button"
                    className="login-form__toggle-password"
                    onClick={handleDownloadKeyTemplate}
                    disabled={keyDownloadingTemplate}
                    style={{ marginRight: '0.75rem' }}
                  >
                    {keyDownloadingTemplate ? 'Downloading…' : 'Download Template'}
                  </button>

                  <input
                    type="file"
                    accept=".csv"
                    onChange={(e) => setKeyUploadFile(e.target.files?.[0] ?? null)}
                    style={{ marginRight: '0.75rem' }}
                  />
                  <button
                    type="button"
                    className="login-form__submit"
                    onClick={handleUploadKey}
                    disabled={!keyUploadFile || keyUploading}
                  >
                    {keyUploading ? 'Uploading…' : 'Upload'}
                  </button>

                  {keyUploadError && <p className="login-form__error">{keyUploadError}</p>}
                </div>

                <div style={{ marginTop: '1.25rem' }}>
                  <p>
                    <strong>Generate Copy Keys</strong>
                  </p>

                  {!keysJumbling ? (
                    <p className="master-content-transfer-page__meta">No accepted jumbling run found for this manuscript.</p>
                  ) : (
                    <>
                      <label className="login-form__field">
                        <span>Destination sub-folder</span>
                        <input
                          type="text"
                          value={keyGenerateSubfolder}
                          onChange={(e) => setKeyGenerateSubfolder(e.target.value)}
                          placeholder="e.g. Final Sets"
                        />
                      </label>

                      <table className="group-table" style={{ marginTop: '0.75rem' }}>
                        <thead>
                          <tr>
                            <th>Copy</th>
                            <th>Filename</th>
                          </tr>
                        </thead>
                        <tbody>
                          {keysJumbling.copies.map((copy) => {
                            const input = keyGenerateCopyInputs[copy.copyIndex] ?? { copyIndex: copy.copyIndex, filename: '' };
                            return (
                              <tr key={copy.copyIndex}>
                                <td>{copy.copyIndex}</td>
                                <td>
                                  <input
                                    type="text"
                                    value={input.filename}
                                    onChange={(e) => updateKeyGenerateCopyInput(copy.copyIndex, e.target.value)}
                                    placeholder="e.g. SetA-Key.pdf"
                                    style={{ width: '12rem' }}
                                  />
                                </td>
                              </tr>
                            );
                          })}
                        </tbody>
                      </table>

                      {keyGenerateError && <p className="login-form__error">{keyGenerateError}</p>}

                      {keyGenerateResult && (
                        <div style={{ marginTop: '0.75rem' }}>
                          <p>
                            <strong>Results</strong>
                          </p>
                          <ul>
                            {keyGenerateResult.results.map((r) => (
                              <li key={r.copyIndex}>
                                Copy {r.copyIndex} ({r.filename}): {r.success ? 'Saved' : `Failed — ${r.error ?? 'unknown error'}`}
                              </li>
                            ))}
                          </ul>
                        </div>
                      )}

                      <div style={{ marginTop: '0.75rem' }}>
                        <button
                          type="button"
                          className="login-form__submit"
                          onClick={handleGenerateKeys}
                          disabled={!keyStatus?.uploaded || !keyGenerateInputsValid || keyGenerating}
                        >
                          {keyGenerating ? 'Generating…' : 'Generate'}
                        </button>
                      </div>
                    </>
                  )}
                </div>
              </>
            )}

            <div style={{ marginTop: '1rem' }}>
              <button type="button" className="login-form__toggle-password" onClick={closeKeysModal}>
                Close
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
