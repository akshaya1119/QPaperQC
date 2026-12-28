import axios from 'axios';
import { useEffect, useMemo, useRef, useState } from 'react';
import {
  applyCoverTemplateForCatch,
  createCoverTemplate,
  deleteCoverTemplate,
  deleteManuscriptCover,
  getCatchCoverVariables,
  importCoverFromCatch,
  importCoverFromFile,
  listCoverTemplates,
  listSavedCatchCovers,
  saveCoverPageCounts,
  saveManuscriptCover,
  updateCoverTemplate,
  type BookletSeries,
  type CoverImportTarget,
  type CoverPageDesign,
  type CoverPageItem,
  type CoverTemplate,
  type CoverVariablesResponse,
  type ManuscriptCoverResponse,
  type SavedCatchCoverSummary,
  type VariableChange,
} from '../api/coverPages';
import {
  adaptCoverTextForSeries,
  adaptPageItemForSeries,
  ensureCoverPageArrays,
  layoutCoverPagesWithOverflow,
  makePageFromBackLegacy,
  makePageFromFrontLegacy,
  syncLegacyFieldsFromPages,
} from '../utils/coverPageLayout';
import CoverPageItemEditor from './CoverPageItemEditor';
import CoverPageSheet from './CoverPageSheet';
import './CoverPageDesigner.css';

interface CoverPageDesignerProps {
  transactionId: string;
  manuscriptName: string;
  initial: ManuscriptCoverResponse;
  frontCoverPageCount?: number;
  backCoverPageCount?: number;
  onSaved: (saved: ManuscriptCoverResponse) => void;
  onDeleted: () => void;
  onClose: () => void;
}

type EditorTab = 'page' | 'templates';
type PreviewFilter = 'front' | 'back' | 'all';
type PageSelection = { side: 'front' | 'back'; index: number };

const ALL_SERIES: BookletSeries[] = ['A', 'B', 'C', 'D'];

export function previewDesignForSeries(
  design: CoverPageDesign,
  targetSeries: BookletSeries,
  header = '',
  footer = '',
): CoverPageDesign {
  const baseSeries = design.series || 'A';
  const ov = design.seriesOverrides?.[targetSeries];
  const bookletNo = ov?.bookletNumber?.trim() ? ov.bookletNumber.trim() : design.bookletNumber;
  const sub = (t: string) => adaptCoverTextForSeries(t, baseSeries, targetSeries, design.paperCode, bookletNo, header, footer);
  return {
    ...design,
    series: targetSeries,
    bookletNumber: bookletNo,
    examTitle: sub(design.examTitle),
    courseTitle: sub(design.courseTitle),
    subjectSubtitle: sub(design.subjectSubtitle),
    seriesLabel: sub(design.seriesLabel),
    frontInstructionsTitleEn: sub(design.frontInstructionsTitleEn),
    frontInstructionsTitleHi: sub(design.frontInstructionsTitleHi),
    frontInstructions: (ov?.frontInstructions?.length ? ov.frontInstructions : design.frontInstructions).map((i) => ({
      ...i,
      en: sub(i.en),
      hi: sub(i.hi),
    })),
    frontFooterNoteEn: sub(ov?.frontFooterNoteEn?.trim() ? ov.frontFooterNoteEn : design.frontFooterNoteEn),
    frontFooterNoteHi: sub(ov?.frontFooterNoteHi?.trim() ? ov.frontFooterNoteHi : design.frontFooterNoteHi),
    frontCustomBlocks: design.frontCustomBlocks.map((b) => ({ ...b, text: sub(b.text) })),
    backInstructionsBeforeExample: (
      ov?.backInstructionsBeforeExample?.length ? ov.backInstructionsBeforeExample : design.backInstructionsBeforeExample
    ).map((i) => ({ ...i, en: sub(i.en), hi: sub(i.hi) })),
    backInstructionsAfterExample: (
      ov?.backInstructionsAfterExample?.length ? ov.backInstructionsAfterExample : design.backInstructionsAfterExample
    ).map((i) => ({ ...i, en: sub(i.en), hi: sub(i.hi) })),
    backCustomBlocks: design.backCustomBlocks.map((b) => ({ ...b, text: sub(b.text) })),
    frontPages: (design.frontPages ?? []).map((p, idx) =>
      adaptPageItemForSeries(p, design, targetSeries, idx, true, header, footer),
    ),
    backPages: (design.backPages ?? []).map((p, idx) =>
      adaptPageItemForSeries(p, design, targetSeries, idx, false, header, footer),
    ),
  };
}

export function FrontCoverSheet({ design, included }: { design: CoverPageDesign; included: boolean }) {
  const item =
    design.frontPages?.[0] ?? makePageFromFrontLegacy(design, 'front-1', 'Front Cover 1');
  return (
    <div style={{ opacity: included ? 1 : 0.35 }}>
      <CoverPageSheet
        item={item}
        bilingual={design.bilingual}
        series={design.series}
        badgeText={`Front Cover${included ? '' : ' (excluded)'}`}
      />
    </div>
  );
}

export function BackCoverSheet({ design, included }: { design: CoverPageDesign; included: boolean }) {
  const item =
    design.backPages?.[0] ?? makePageFromBackLegacy(design, 'back-1', 'Back Cover 1');
  return (
    <div style={{ opacity: included ? 1 : 0.35 }}>
      <CoverPageSheet
        item={item}
        bilingual={design.bilingual}
        series={design.series}
        badgeText={`Back Cover${included ? '' : ' (excluded)'}`}
      />
    </div>
  );
}

function errMsg(err: unknown, fallback: string): string {
  if (axios.isAxiosError(err) && err.response?.data?.error) {
    return String(err.response.data.error);
  }
  return err instanceof Error ? err.message : fallback;
}

export default function CoverPageDesigner({
  transactionId,
  manuscriptName,
  initial,
  frontCoverPageCount: propFrontCount,
  backCoverPageCount: propBackCount,
  onSaved,
  onDeleted,
  onClose,
}: CoverPageDesignerProps) {
  const initialFrontCount =
    propFrontCount !== undefined
      ? Math.max(0, Math.floor(propFrontCount))
      : initial.design.frontCoverPageCount != null
        ? Math.max(0, initial.design.frontCoverPageCount)
        : initial.includeFrontCover
          ? 1
          : 0;
  const initialBackCount =
    propBackCount !== undefined
      ? Math.max(0, Math.floor(propBackCount))
      : initial.design.backCoverPageCount != null
        ? Math.max(0, initial.design.backCoverPageCount)
        : initial.includeBackCover
          ? 1
          : 0;

  const [frontCount, setFrontCount] = useState(initialFrontCount);
  const [backCount, setBackCount] = useState(initialBackCount);
  const [design, setDesign] = useState<CoverPageDesign>(() =>
    ensureCoverPageArrays(initial.design, initialFrontCount, initialBackCount),
  );
  const [templateId, setTemplateId] = useState<string | null>(initial.templateId);
  const [isSaved, setIsSaved] = useState(initial.saved);

  const [tab, setTab] = useState<EditorTab>('page');
  const [previewFilter, setPreviewFilter] = useState<PreviewFilter>('all');
  const [zoom, setZoom] = useState(0.58);
  const [previewSeries, setPreviewSeries] = useState<BookletSeries>(initial.design.series || 'A');
  const [selected, setSelected] = useState<PageSelection>(() =>
    initialFrontCount > 0 ? { side: 'front', index: 0 } : { side: 'back', index: 0 },
  );

  const [templates, setTemplates] = useState<CoverTemplate[]>([]);
  const [templatesLoading, setTemplatesLoading] = useState(false);
  const [newTemplateName, setNewTemplateName] = useState('');

  const [savedCatches, setSavedCatches] = useState<SavedCatchCoverSummary[]>([]);
  const [savedCatchesLoading, setSavedCatchesLoading] = useState(false);
  const [catchSearch, setCatchSearch] = useState('');
  const [catchVars, setCatchVars] = useState<CoverVariablesResponse | null>(null);

  const importFileInputRef = useRef<HTMLInputElement>(null);
  const countsSaveTimerRef = useRef<number | null>(null);
  const [importFile, setImportFile] = useState<File | null>(null);
  const [importTarget, setImportTarget] = useState<CoverImportTarget>('BOTH');
  const [importExactLayout, setImportExactLayout] = useState(true);
  const [importApplyVars, setImportApplyVars] = useState(false);
  const [importingFile, setImportingFile] = useState(false);
  const [adapting, setAdapting] = useState(false);
  const [variableChanges, setVariableChanges] = useState<VariableChange[]>([]);
  const [importWarnings, setImportWarnings] = useState<string[]>([]);
  const [selectedElementId, setSelectedElementId] = useState<string | null>(null);

  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const loadTemplates = async () => {
    setTemplatesLoading(true);
    try {
      setTemplates(await listCoverTemplates());
    } catch {
      // ignore transient error
    } finally {
      setTemplatesLoading(false);
    }
  };

  const loadSavedCatches = async () => {
    setSavedCatchesLoading(true);
    try {
      setSavedCatches(await listSavedCatchCovers(transactionId));
    } catch {
      // ignore transient error
    } finally {
      setSavedCatchesLoading(false);
    }
  };

  const loadCatchVariables = async () => {
    try {
      setCatchVars(await getCatchCoverVariables(transactionId));
    } catch {
      // optional hint
    }
  };

  useEffect(() => {
    loadTemplates();
    loadSavedCatches();
    loadCatchVariables();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [transactionId]);

  const frontPages = useMemo(() => design.frontPages ?? [], [design.frontPages]);
  const backPages = useMemo(() => design.backPages ?? [], [design.backPages]);

  const applyPageCounts = (nextFront: number, nextBack: number) => {
    const f = Math.max(0, Math.min(20, Math.floor(nextFront)));
    const b = Math.max(0, Math.min(20, Math.floor(nextBack)));
    setFrontCount(f);
    setBackCount(b);
    setDesign((prev) => ensureCoverPageArrays(prev, f, b));
    setSelected((cur) => {
      if (cur.side === 'front' && cur.index < f) return cur;
      if (cur.side === 'back' && cur.index < b) return cur;
      if (f > 0) return { side: 'front', index: 0 };
      if (b > 0) return { side: 'back', index: 0 };
      return cur;
    });
    setSelectedElementId(null);
    setMessage(null);
    if (countsSaveTimerRef.current) {
      window.clearTimeout(countsSaveTimerRef.current);
    }
    countsSaveTimerRef.current = window.setTimeout(() => {
      saveCoverPageCounts(transactionId, f, b)
        .then((saved) => {
          setIsSaved(true);
          onSaved(saved);
        })
        .catch(() => {
          // Will persist on full Save Design as well
        });
    }, 350);
  };

  const updateSelectedPage = (nextItem: CoverPageItem) => {
    setDesign((prev) => {
      if (selected.side === 'front') {
        const list = [...(prev.frontPages ?? [])];
        if (selected.index < list.length) list[selected.index] = nextItem;
        return syncLegacyFieldsFromPages({ ...prev, frontPages: list });
      }
      const list = [...(prev.backPages ?? [])];
      if (selected.index < list.length) list[selected.index] = nextItem;
      return syncLegacyFieldsFromPages({ ...prev, backPages: list });
    });
    setMessage(null);
  };

  const selectedPage: CoverPageItem | null =
    selected.side === 'front'
      ? frontPages[selected.index] ?? null
      : backPages[selected.index] ?? null;

  const adaptedFrontPages = useMemo(
    () => frontPages.map((p, idx) => adaptPageItemForSeries(p, design, previewSeries, idx, true)),
    [frontPages, design, previewSeries],
  );
  const adaptedBackPages = useMemo(
    () => backPages.map((p, idx) => adaptPageItemForSeries(p, design, previewSeries, idx, false)),
    [backPages, design, previewSeries],
  );

  // Automatic overflow distribution within each section — strictly NEVER creates extra pages!
  const flowedFront = useMemo(
    () => layoutCoverPagesWithOverflow(adaptedFrontPages, design.bilingual),
    [adaptedFrontPages, design.bilingual],
  );
  const flowedBack = useMemo(
    () => layoutCoverPagesWithOverflow(adaptedBackPages, design.bilingual),
    [adaptedBackPages, design.bilingual],
  );

  const visibleSlots = useMemo(() => {
    const frontSlots = flowedFront.map((flowed, idx) => ({
      side: 'front' as const,
      index: idx,
      key: `front-${idx}`,
      displayTitle: flowed.item.label || `Front Cover ${idx + 1}`,
      flowed,
    }));
    const backSlots = flowedBack.map((flowed, idx) => ({
      side: 'back' as const,
      index: idx,
      key: `back-${idx}`,
      displayTitle: flowed.item.label || `Back Cover ${idx + 1}`,
      flowed,
    }));
    if (previewFilter === 'front') return frontSlots;
    if (previewFilter === 'back') return backSlots;
    return [...frontSlots, ...backSlots];
  }, [flowedFront, flowedBack, previewFilter]);

  const copyTargets = useMemo(() => {
    const out: { key: string; label: string; item: CoverPageItem }[] = [];
    frontPages.forEach((p, idx) => {
      if (!(selected.side === 'front' && selected.index === idx)) {
        out.push({ key: `front-${idx}`, label: p.label || `Front Cover ${idx + 1}`, item: p });
      }
    });
    backPages.forEach((p, idx) => {
      if (!(selected.side === 'back' && selected.index === idx)) {
        out.push({ key: `back-${idx}`, label: p.label || `Back Cover ${idx + 1}`, item: p });
      }
    });
    return out;
  }, [frontPages, backPages, selected]);

  const handleSelectPage = (side: 'front' | 'back', index: number) => {
    if (selected.side !== side || selected.index !== index) {
      setSelectedElementId(null);
    }
    setSelected({ side, index });
    setTab('page');
  };

  const handleUpdateElementText = (side: 'front' | 'back', pageIdx: number, elementId: string, nextText: string) => {
    setDesign((prev) => {
      const key = side === 'front' ? 'frontPages' : 'backPages';
      const list = [...(prev[key] ?? [])];
      const page = list[pageIdx];
      if (!page) return prev;
      list[pageIdx] = {
        ...page,
        layoutElements: (page.layoutElements ?? []).map((el) =>
          el.id === elementId ? { ...el, text: nextText } : el,
        ),
      };
      return { ...prev, [key]: list };
    });
    setMessage(null);
  };

  const handleSaveManuscript = async () => {
    setError(null);
    setMessage(null);
    setSaving(true);
    try {
      const strictDesign = syncLegacyFieldsFromPages(ensureCoverPageArrays(design, frontCount, backCount));
      const saved = await saveManuscriptCover(transactionId, {
        templateId,
        includeFrontCover: frontCount > 0,
        includeBackCover: backCount > 0,
        design: strictDesign,
      });
      setDesign(ensureCoverPageArrays(saved.design, frontCount, backCount));
      setIsSaved(true);
      setMessage(
        `Saved ${frontCount} front + ${backCount} back cover page${frontCount + backCount === 1 ? '' : 's'} independently.`,
      );
      onSaved(saved);
    } catch (err) {
      setError(errMsg(err, 'Could not save cover design'));
    } finally {
      setSaving(false);
    }
  };

  const handleRemoveManuscriptCover = async () => {
    if (!window.confirm('Remove the saved cover page design for this paper?')) return;
    setError(null);
    setMessage(null);
    setSaving(true);
    try {
      await deleteManuscriptCover(transactionId);
      setIsSaved(false);
      setTemplateId(null);
      setMessage('Removed saved cover design from this paper.');
      onDeleted();
    } catch (err) {
      setError(errMsg(err, 'Could not remove cover design'));
    } finally {
      setSaving(false);
    }
  };

  const handleCreateTemplate = async () => {
    const name = newTemplateName.trim();
    if (!name) {
      setError('Enter a name for the reusable template.');
      return;
    }
    setError(null);
    setMessage(null);
    setSaving(true);
    try {
      const payload = syncLegacyFieldsFromPages(ensureCoverPageArrays(design, frontCount, backCount));
      const created = await createCoverTemplate(name, payload);
      setTemplateId(created.id);
      setNewTemplateName('');
      await loadTemplates();
      setMessage(`Saved reusable template "${created.name}".`);
    } catch (err) {
      setError(errMsg(err, 'Could not save template'));
    } finally {
      setSaving(false);
    }
  };

  const handleUpdateTemplate = async (tpl: CoverTemplate) => {
    setError(null);
    setMessage(null);
    setSaving(true);
    try {
      const payload = syncLegacyFieldsFromPages(ensureCoverPageArrays(design, frontCount, backCount));
      await updateCoverTemplate(tpl.id, tpl.name, payload);
      await loadTemplates();
      setMessage(`Updated template "${tpl.name}" with current design.`);
    } catch (err) {
      setError(errMsg(err, 'Could not update template'));
    } finally {
      setSaving(false);
    }
  };

  const handleDeleteTemplate = async (tpl: CoverTemplate) => {
    if (!window.confirm(`Delete template "${tpl.name}"?`)) return;
    setError(null);
    setMessage(null);
    try {
      await deleteCoverTemplate(tpl.id);
      if (templateId === tpl.id) setTemplateId(null);
      await loadTemplates();
      setMessage(`Deleted template "${tpl.name}".`);
    } catch (err) {
      setError(errMsg(err, 'Could not delete template'));
    }
  };

  const handleImportFile = async (overrideTarget?: CoverImportTarget) => {
    if (!importFile) {
      setError('Select a .pdf or .idml file first.');
      return;
    }
    const chosenTarget = overrideTarget ?? importTarget;
    setError(null);
    setMessage(null);
    setImportWarnings([]);
    setVariableChanges([]);
    setImportingFile(true);
    try {
      const res = await importCoverFromFile(
        transactionId,
        importFile,
        chosenTarget,
        importExactLayout ? false : importApplyVars,
        frontCount,
        backCount,
        importExactLayout,
      );
      const nextF =
        res.design.frontCoverPageCount != null
          ? Math.max(0, res.design.frontCoverPageCount)
          : res.includeFrontCover
            ? Math.max(1, frontCount)
            : frontCount;
      const nextB =
        res.design.backCoverPageCount != null
          ? Math.max(0, res.design.backCoverPageCount)
          : res.includeBackCover
            ? Math.max(1, backCount)
            : backCount;
      setFrontCount(nextF);
      setBackCount(nextB);
      setDesign(ensureCoverPageArrays(res.design, nextF, nextB));
      setPreviewSeries(res.design.series || 'A');
      setTemplateId(null);
      setSelectedElementId(null);
      setImportWarnings(res.warnings ?? []);
      setVariableChanges(res.variableChanges ?? []);
      const destLabel =
        chosenTarget === 'FRONT'
          ? 'Front Cover(s)'
          : chosenTarget === 'BACK'
            ? 'Back Cover(s)'
            : 'Front & Back Covers';
      setMessage(
        `Imported ${res.sourceType} (${res.pageCount} page${res.pageCount === 1 ? '' : 's'}) into ${destLabel} — total ${nextF + nextB} cover page(s) (${nextF} front + ${nextB} back). Click any text to edit, then Save Design.`,
      );
      if (chosenTarget === 'BACK' && nextB > 0) {
        setSelected({ side: 'back', index: 0 });
      } else if (nextF > 0) {
        setSelected({ side: 'front', index: 0 });
      } else if (nextB > 0) {
        setSelected({ side: 'back', index: 0 });
      }
      setTab('page');
      setImportFile(null);
      if (importFileInputRef.current) importFileInputRef.current.value = '';
    } catch (err) {
      setError(errMsg(err, 'Could not import cover design file'));
    } finally {
      setImportingFile(false);
    }
  };

  const handleApplyTemplate = async (tpl: CoverTemplate) => {
    setError(null);
    setMessage(null);
    setImportWarnings([]);
    setVariableChanges([]);
    setAdapting(true);
    try {
      const res = await applyCoverTemplateForCatch(transactionId, tpl.id);
      setTemplateId(res.templateId ?? tpl.id);
      setDesign(ensureCoverPageArrays(res.design, frontCount, backCount));
      setPreviewSeries(res.design.series || 'A');
      setVariableChanges(res.variableChanges ?? []);
      setMessage(`Applied template "${tpl.name}" within your ${frontCount} front + ${backCount} back cover limit.`);
      setTab('page');
    } catch (err) {
      setError(errMsg(err, 'Could not apply template'));
    } finally {
      setAdapting(false);
    }
  };

  const handleImportFromCatch = async (src: SavedCatchCoverSummary) => {
    setError(null);
    setMessage(null);
    setImportWarnings([]);
    setVariableChanges([]);
    setAdapting(true);
    try {
      const res = await importCoverFromCatch(transactionId, src.transactionId);
      setTemplateId(res.templateId);
      setDesign(ensureCoverPageArrays(res.design, frontCount, backCount));
      setPreviewSeries(res.design.series || 'A');
      setVariableChanges(res.variableChanges ?? []);
      setMessage(`Imported design from "${res.sourceLabel}" within your ${frontCount} front + ${backCount} back cover limit.`);
      setTab('page');
    } catch (err) {
      setError(errMsg(err, 'Could not import cover design from selected catch'));
    } finally {
      setAdapting(false);
    }
  };

  const handleCopyToken = async (token: string) => {
    const placeholder = `{{${token}}}`;
    try {
      await navigator.clipboard.writeText(placeholder);
      setMessage(`Copied ${placeholder} — paste it into any cover page field or instruction.`);
    } catch {
      setMessage(`Use placeholder ${placeholder} in any field or instruction.`);
    }
  };

  const filteredSavedCatches = savedCatches.filter((c) => {
    const q = catchSearch.trim().toLowerCase();
    if (!q) return true;
    return (
      (c.code ?? '').toLowerCase().includes(q) ||
      (c.subjectName ?? '').toLowerCase().includes(q) ||
      (c.groupName ?? '').toLowerCase().includes(q) ||
      (c.manuscriptName ?? '').toLowerCase().includes(q)
    );
  });

  const totalDefined = frontCount + backCount;

  return (
    <div className="cover-designer-backdrop" role="dialog" aria-modal="true" aria-label="Booklet Cover Page Designer">
      <div className="cover-designer-modal">
        <div className="cover-designer-header">
          <div>
            <h3>Design Booklet Cover Pages</h3>
            <div className="cover-designer-header__meta">
              {manuscriptName} · {transactionId} · Strictly{' '}
              <strong>
                {totalDefined} cover page{totalDefined === 1 ? '' : 's'}
              </strong>{' '}
              ({frontCount} front + {backCount} back)
              {isSaved ? ' · Saved' : ' · Unsaved draft'}
            </div>
          </div>
          <div className="cover-designer-header__actions">
            <label className="cover-count-inline" title="Strict number of front cover pages">
              Front
              <input
                type="number"
                min={0}
                max={10}
                value={frontCount}
                onChange={(e) => applyPageCounts(Number(e.target.value), backCount)}
              />
            </label>
            <label className="cover-count-inline" title="Strict number of back cover pages">
              Back
              <input
                type="number"
                min={0}
                max={10}
                value={backCount}
                onChange={(e) => applyPageCounts(frontCount, Number(e.target.value))}
              />
            </label>
            <label style={{ fontSize: '0.82rem', display: 'inline-flex', alignItems: 'center', gap: 4 }}>
              <input
                type="checkbox"
                checked={design.bilingual}
                onChange={(e) => {
                  setDesign((prev) => ({ ...prev, bilingual: e.target.checked }));
                  setMessage(null);
                }}
              />
              Bilingual
            </label>
            {isSaved && (
              <button
                type="button"
                className="cover-btn-small cover-btn-small--danger"
                onClick={handleRemoveManuscriptCover}
                disabled={saving}
              >
                Remove Saved
              </button>
            )}
            <button type="button" className="cover-btn-primary" onClick={handleSaveManuscript} disabled={saving}>
              {saving ? 'Saving…' : 'Save Design'}
            </button>
            <button type="button" className="cover-btn-small" onClick={onClose}>
              Close
            </button>
          </div>
        </div>

        {(error || message) && (
          <div
            style={{
              padding: '0.45rem 1.15rem',
              fontSize: '0.83rem',
              background: error ? '#fef3f2' : '#ecfdf3',
              color: error ? '#b42318' : '#067647',
              borderBottom: '1px solid var(--border-color, #d0d5dd)',
            }}
          >
            {error || message}
          </div>
        )}

        {(importWarnings.length > 0 || variableChanges.length > 0) && (
          <div
            style={{
              padding: '0.4rem 1.15rem',
              fontSize: '0.77rem',
              background: '#f8fafc',
              borderBottom: '1px solid var(--border-color, #d0d5dd)',
              display: 'flex',
              flexDirection: 'column',
              gap: 3,
            }}
          >
            {variableChanges.length > 0 && (
              <div>
                <strong>Auto-updated variables:</strong>{' '}
                {variableChanges.map((c) => `${c.field} ("${c.oldValue}" → "${c.newValue}")`).join(' · ')}
              </div>
            )}
            {importWarnings.map((w, i) => (
              <div key={i} style={{ color: '#92400e' }}>
                ⚠ {w}
              </div>
            ))}
          </div>
        )}

        <div className="cover-designer-body">
          {/* LEFT: Individual Page Editor + Templates/Import */}
          <div className="cover-designer-editor">
            <div className="cover-designer-tabs">
              <button
                type="button"
                className={tab === 'page' ? 'cover-designer-tab cover-designer-tab--active' : 'cover-designer-tab'}
                onClick={() => setTab('page')}
              >
                Page Designer ({totalDefined})
              </button>
              <button
                type="button"
                className={tab === 'templates' ? 'cover-designer-tab cover-designer-tab--active' : 'cover-designer-tab'}
                onClick={() => setTab('templates')}
              >
                Import &amp; Templates ({templates.length})
              </button>
            </div>

            {tab === 'page' && totalDefined > 0 && (
              <div className="cover-page-picker" aria-label="Select individual cover page">
                {frontPages.map((p, idx) => (
                  <button
                    key={`pick-front-${idx}`}
                    type="button"
                    className={
                      selected.side === 'front' && selected.index === idx
                        ? 'cover-page-chip cover-page-chip--active'
                        : 'cover-page-chip'
                    }
                    onClick={() => handleSelectPage('front', idx)}
                  >
                    {p.label || `Front ${idx + 1}`}
                  </button>
                ))}
                {backPages.map((p, idx) => (
                  <button
                    key={`pick-back-${idx}`}
                    type="button"
                    className={
                      selected.side === 'back' && selected.index === idx
                        ? 'cover-page-chip cover-page-chip--active'
                        : 'cover-page-chip'
                    }
                    onClick={() => handleSelectPage('back', idx)}
                  >
                    {p.label || `Back ${idx + 1}`}
                  </button>
                ))}
              </div>
            )}

            <div className="cover-designer-editor__scroll">
              {tab === 'page' && totalDefined === 0 && (
                <div className="cover-designer-section">
                  <div className="cover-designer-section__title">No cover pages defined</div>
                  <div style={{ fontSize: '0.82rem', opacity: 0.78 }}>
                    Set <strong>Front</strong> and/or <strong>Back</strong> page count above (at least 1) to customize
                    individual cover pages.
                  </div>
                </div>
              )}

              {tab === 'page' && selectedPage && (
                <CoverPageItemEditor
                  page={selectedPage}
                  pageLabel={
                    selectedPage.label ||
                    `${selected.side === 'front' ? 'Front Cover' : 'Back Cover'} ${selected.index + 1}`
                  }
                  bilingual={design.bilingual}
                  activeSeries={previewSeries}
                  onChangeSeries={(s) => {
                    setPreviewSeries(s);
                    setDesign((prev) => ({ ...prev, series: s }));
                  }}
                  onChange={updateSelectedPage}
                  copyTargets={copyTargets}
                  onCopyFrom={(copied) => {
                    updateSelectedPage(copied);
                    setMessage(`Copied layout onto ${selectedPage.label}.`);
                  }}
                  selectedElementId={selectedElementId}
                  onSelectElement={setSelectedElementId}
                />
              )}

              {tab === 'templates' && (
                <>
                  <div className="cover-designer-section">
                    <div className="cover-designer-section__title">Import Cover Design (PDF / IDML)</div>
                    <div style={{ fontSize: '0.74rem', opacity: 0.78, lineHeight: 1.35 }}>
                      Upload a <strong>.pdf</strong> or InDesign <strong>.idml</strong> cover file. It will ask whether
                      you are importing <strong>Front</strong>, <strong>Back</strong>, or <strong>Both</strong> cover
                      pages while keeping your exact configured page counts ({frontCount} front + {backCount} back ={' '}
                      {totalDefined} pages).
                    </div>
                    <div className="cover-import-file-row">
                      <input
                        ref={importFileInputRef}
                        type="file"
                        accept=".pdf,.idml"
                        onChange={(e) => setImportFile(e.target.files?.[0] ?? null)}
                      />
                      <div className="cover-designer-checks">
                        <label>
                          <input
                            type="checkbox"
                            checked={importExactLayout}
                            onChange={(e) => setImportExactLayout(e.target.checked)}
                          />
                          Keep exact original PDF layout (with editable text overlays)
                        </label>
                        {!importExactLayout && (
                          <label>
                            <input
                              type="checkbox"
                              checked={importApplyVars}
                              onChange={(e) => setImportApplyVars(e.target.checked)}
                            />
                            Auto-replace variables with this catch&apos;s details
                          </label>
                        )}
                      </div>

                      {importFile ? (
                        <div className="cover-import-prompt">
                          <div style={{ fontSize: '0.8rem', fontWeight: 700, marginBottom: 4 }}>
                            What are you importing from &ldquo;{importFile.name}&rdquo;?
                          </div>
                          <div style={{ fontSize: '0.72rem', opacity: 0.78, marginBottom: 8 }}>
                            Current saved counts: <strong>{frontCount} Front</strong> + <strong>{backCount} Back</strong>{' '}
                            = <strong>{totalDefined} page{totalDefined === 1 ? '' : 's'}</strong>
                          </div>
                          <div className="cover-import-choice-grid">
                            <button
                              type="button"
                              className="cover-btn-primary"
                              disabled={importingFile || adapting}
                              onClick={() => {
                                setImportTarget('FRONT');
                                handleImportFile('FRONT');
                              }}
                            >
                              {importingFile && importTarget === 'FRONT' ? 'Importing…' : 'Front Cover(s)'}
                            </button>
                            <button
                              type="button"
                              className="cover-btn-primary"
                              disabled={importingFile || adapting}
                              onClick={() => {
                                setImportTarget('BACK');
                                handleImportFile('BACK');
                              }}
                            >
                              {importingFile && importTarget === 'BACK' ? 'Importing…' : 'Back Cover(s)'}
                            </button>
                            <button
                              type="button"
                              className="cover-btn-primary"
                              disabled={importingFile || adapting}
                              onClick={() => {
                                setImportTarget('BOTH');
                                handleImportFile('BOTH');
                              }}
                            >
                              {importingFile && importTarget === 'BOTH'
                                ? 'Importing…'
                                : `Both (${totalDefined} pages)`}
                            </button>
                          </div>
                        </div>
                      ) : (
                        <div style={{ fontSize: '0.74rem', opacity: 0.65 }}>
                          Choose a PDF or IDML file above to pick Front, Back, or Both cover pages.
                        </div>
                      )}
                    </div>
                  </div>

                  <div className="cover-designer-section">
                    <div className="cover-designer-section__title">
                      <span>Import from Another Saved Catch</span>
                      <button type="button" className="cover-btn-small" onClick={loadSavedCatches} disabled={savedCatchesLoading}>
                        Refresh
                      </button>
                    </div>
                    <input
                      type="text"
                      className="cover-catch-search"
                      placeholder="Filter by catch code, group, subject, or file name…"
                      value={catchSearch}
                      onChange={(e) => setCatchSearch(e.target.value)}
                    />
                    {savedCatchesLoading ? (
                      <div style={{ fontSize: '0.8rem', opacity: 0.7 }}>Loading saved catches…</div>
                    ) : filteredSavedCatches.length === 0 ? (
                      <div style={{ fontSize: '0.78rem', opacity: 0.7 }}>No matching saved catches found.</div>
                    ) : (
                      <div className="cover-catch-list">
                        {filteredSavedCatches.map((c) => (
                          <div key={c.transactionId} className="cover-template-row">
                            <div style={{ minWidth: 0 }}>
                              <div style={{ fontWeight: 600, fontSize: '0.82rem', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                                {c.code || c.paperCode || c.transactionId}
                                {c.subjectName ? ` · ${c.subjectName}` : ''}
                              </div>
                              <div style={{ fontSize: '0.72rem', opacity: 0.72 }}>
                                {c.groupName ? `${c.groupName} · ` : ''}
                                {c.manuscriptName} · Series {c.series}
                              </div>
                            </div>
                            <button
                              type="button"
                              className="cover-btn-small"
                              disabled={adapting || importingFile}
                              onClick={() => handleImportFromCatch(c)}
                            >
                              Import
                            </button>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>

                  <div className="cover-designer-section">
                    <div className="cover-designer-section__title">Save Current Design as Reusable Template</div>
                    <label className="cover-designer-field">
                      <span>Template Name</span>
                      <input
                        type="text"
                        placeholder="e.g. B.Sc. 2+2 Booklet Covers"
                        value={newTemplateName}
                        onChange={(e) => setNewTemplateName(e.target.value)}
                      />
                    </label>
                    <button type="button" className="cover-btn-primary" onClick={handleCreateTemplate} disabled={saving}>
                      Save as New Template
                    </button>
                    <div style={{ fontSize: '0.72rem', opacity: 0.78, marginTop: 4 }}>
                      Dynamic variables (click to copy):
                    </div>
                    <div className="cover-var-chips">
                      {[
                        'PAPER_CODE',
                        'SUBJECT',
                        'PROGRAM',
                        'GROUP',
                        'EXAM_TYPE',
                        'SESSION',
                        'TIME_EN',
                        'TIME_HI',
                        'TOTAL_QUESTIONS',
                        'SERIES',
                        'BOOKLET_NO',
                      ].map((token) => {
                        const resolved = catchVars?.tokens?.[token];
                        return (
                          <button
                            key={token}
                            type="button"
                            className="cover-var-chip cover-var-chip--btn"
                            title={resolved ? `For this catch: ${resolved}` : 'Resolved automatically at import/export'}
                            onClick={() => handleCopyToken(token)}
                          >
                            {`{{${token}}}`}
                          </button>
                        );
                      })}
                    </div>
                  </div>

                  <div className="cover-designer-section">
                    <div className="cover-designer-section__title">Saved Reusable Templates</div>
                    {templatesLoading ? (
                      <div style={{ fontSize: '0.8rem', opacity: 0.7 }}>Loading templates…</div>
                    ) : templates.length === 0 ? (
                      <div style={{ fontSize: '0.8rem', opacity: 0.7 }}>No saved templates yet.</div>
                    ) : (
                      templates.map((tpl) => (
                        <div
                          key={tpl.id}
                          className={
                            templateId === tpl.id
                              ? 'cover-template-row cover-template-row--active'
                              : 'cover-template-row'
                          }
                        >
                          <div style={{ minWidth: 0 }}>
                            <div style={{ fontWeight: 600, fontSize: '0.84rem' }}>{tpl.name}</div>
                            <div style={{ fontSize: '0.73rem', opacity: 0.7 }}>
                              Series {tpl.design.series} · {tpl.design.bilingual ? 'Bilingual' : 'Single-lang'} ·{' '}
                              {tpl.design.paperCode || 'No code'}
                            </div>
                          </div>
                          <div style={{ display: 'flex', gap: 4, flexShrink: 0 }}>
                            <button
                              type="button"
                              className="cover-btn-small"
                              disabled={adapting || importingFile}
                              onClick={() => handleApplyTemplate(tpl)}
                            >
                              Apply
                            </button>
                            <button
                              type="button"
                              className="cover-btn-small"
                              onClick={() => handleUpdateTemplate(tpl)}
                              disabled={saving}
                            >
                              Update
                            </button>
                            <button
                              type="button"
                              className="cover-btn-small cover-btn-small--danger"
                              onClick={() => handleDeleteTemplate(tpl)}
                            >
                              Delete
                            </button>
                          </div>
                        </div>
                      ))
                    )}
                  </div>
                </>
              )}
            </div>
          </div>

          {/* RIGHT: Vertical Stacked Live Preview (Front Covers | Back Covers | All Covers) */}
          <div className="cover-designer-preview">
            <div className="cover-designer-preview__toolbar">
              <strong>Live View:</strong>
              <button
                type="button"
                className="cover-btn-small"
                style={
                  previewFilter === 'front'
                    ? { borderColor: 'var(--accent, #3f6fd8)', background: 'rgba(63,111,216,0.1)', fontWeight: 700 }
                    : undefined
                }
                onClick={() => setPreviewFilter('front')}
              >
                Front Covers ({frontCount})
              </button>
              <button
                type="button"
                className="cover-btn-small"
                style={
                  previewFilter === 'back'
                    ? { borderColor: 'var(--accent, #3f6fd8)', background: 'rgba(63,111,216,0.1)', fontWeight: 700 }
                    : undefined
                }
                onClick={() => setPreviewFilter('back')}
              >
                Back Covers ({backCount})
              </button>
              <button
                type="button"
                className="cover-btn-small"
                style={
                  previewFilter === 'all'
                    ? { borderColor: 'var(--accent, #3f6fd8)', background: 'rgba(63,111,216,0.1)', fontWeight: 700 }
                    : undefined
                }
                onClick={() => setPreviewFilter('all')}
              >
                All Covers ({totalDefined})
              </button>

              <span style={{ display: 'inline-flex', alignItems: 'center', gap: 4, marginLeft: 8 }}>
                Series:
                {ALL_SERIES.map((s) => (
                  <button
                    key={s}
                    type="button"
                    className="cover-btn-small"
                    style={
                      previewSeries === s
                        ? { borderColor: 'var(--accent, #3f6fd8)', background: 'rgba(63,111,216,0.1)', fontWeight: 700 }
                        : undefined
                    }
                    onClick={() => setPreviewSeries(s)}
                  >
                    {s}
                  </button>
                ))}
              </span>

              <label style={{ marginLeft: 'auto', display: 'inline-flex', alignItems: 'center', gap: 6 }}>
                Zoom
                <select value={zoom} onChange={(e) => setZoom(Number(e.target.value))}>
                  <option value={0.45}>45%</option>
                  <option value={0.58}>58%</option>
                  <option value={0.72}>72%</option>
                  <option value={0.85}>85%</option>
                  <option value={1}>100%</option>
                </select>
              </label>
            </div>

            <div className="cover-designer-preview__stage">
              <div className="cover-pages-stack">
                {visibleSlots.length === 0 ? (
                  <div style={{ fontSize: '0.9rem', opacity: 0.65, padding: '2rem' }}>
                    No pages in this view. Adjust Front / Back cover counts above.
                  </div>
                ) : (
                  visibleSlots.map((slot) => {
                    const isSelected = selected.side === slot.side && selected.index === slot.index;
                    const { flowed } = slot;
                    return (
                      <div
                        key={slot.key}
                        className={`cover-page-slot${isSelected ? ' cover-page-slot--selected' : ''}`}
                        onClick={() => handleSelectPage(slot.side, slot.index)}
                      >
                        <div className="cover-page-slot__header">
                          <span>
                            {slot.side === 'front' ? 'Front' : 'Back'} {slot.index + 1} · {slot.displayTitle}
                          </span>
                          {isSelected && <span className="cover-flow-badge">Selected — Editing</span>}
                          {flowed.flowedOutCount > 0 && (
                            <span className="cover-flow-badge">
                              ↳ {flowed.flowedOutCount} item{flowed.flowedOutCount === 1 ? '' : 's'} flowed to next page
                            </span>
                          )}
                          {flowed.flowedInCount > 0 && (
                            <span className="cover-flow-badge">
                              ↵ {flowed.flowedInCount} item{flowed.flowedInCount === 1 ? '' : 's'} flowed from previous page
                            </span>
                          )}
                          {flowed.compacted && (
                            <span className="cover-flow-badge cover-flow-badge--warn">
                              Auto-fit {Math.round(flowed.scale * 100)}% to stay within page limit
                            </span>
                          )}
                          {flowed.stillOverflows && (
                            <span className="cover-flow-badge cover-flow-badge--warn">
                              Content very tall — consider shortening text or adding a cover page
                            </span>
                          )}
                        </div>
                        <div className="cover-page-slot__frame" style={{ zoom }}>
                          <CoverPageSheet
                            item={flowed.item}
                            bilingual={design.bilingual}
                            series={previewSeries}
                            scale={flowed.scale}
                            badgeText={`${slot.side === 'front' ? 'Front' : 'Back'} ${slot.index + 1}`}
                            selectedElementId={isSelected ? selectedElementId : null}
                            onSelectElement={(elId) => {
                              handleSelectPage(slot.side, slot.index);
                              setSelectedElementId(elId);
                            }}
                            onUpdateElementText={(elId, nextText) =>
                              handleUpdateElementText(slot.side, slot.index, elId, nextText)
                            }
                          />
                        </div>
                      </div>
                    );
                  })
                )}
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
