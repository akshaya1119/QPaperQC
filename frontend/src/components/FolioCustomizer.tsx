import { useEffect, useMemo, useRef, useState } from 'react';
import {
  getCatchCoverVariables,
  getManuscriptCover,
  type BookletSeries,
  type ManuscriptCoverResponse,
} from '../api/coverPages';
import { getIdmlFormat, previewIdml, type IdmlFormatView, type PreviewData } from '../api/idmlExport';
import { getLatestJumbling, type JumblingResult } from '../api/jumbling';
import {
  ALL_SERIES,
  FOLIO_ALIGNMENTS,
  FOLIO_ELEMENT_META,
  FOLIO_VARIABLE_META,
  alignToDefaultZone,
  cloneFolioConfig,
  createDefaultFolioConfig,
  deleteFolioPreset,
  extractVariablesFromDocument,
  loadDefaultAllPagesFolio,
  loadDocumentFolio,
  loadFolioPresets,
  resolveFolioString,
  saveDefaultAllPagesFolio,
  saveDocumentFolio,
  saveFolioPreset,
  type FolioConfig,
  type FolioElementKey,
  type FolioFontFamily,
  type FolioHorizontalAlign,
  type FolioPageNumberFormat,
  type FolioPreset,
  type FolioVariableSelection,
} from '../utils/folioConfig';
import FolioBookletPreview, { type BookletViewMode } from './FolioBookletPreview';
import './FolioCustomizer.css';

export interface FolioDocumentOption {
  transactionId: string;
  label: string;
  sublabel?: string;
  subjectName?: string | null;
  code?: string | null;
  ready?: boolean;
}

interface FolioCustomizerProps {
  documents?: FolioDocumentOption[];
  documentsReadyChecked?: boolean;
  initialTransactionId?: string;
  onApplied?: (config: FolioConfig, scope: 'document' | 'all-series' | 'all-pages', transactionId: string) => void;
  lockDocument?: boolean;
  onClose?: () => void;
}

type EditorTab = 'footer' | 'pages' | 'presets';

const DEFAULT_DOC_KEY = '__default__';

function Switch({
  checked,
  onChange,
  label,
}: {
  checked: boolean;
  onChange: (next: boolean) => void;
  label: string;
}) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={label}
      className={`fs-switch${checked ? ' fs-switch--on' : ''}`}
      onClick={() => onChange(!checked)}
    />
  );
}

function YesNoToggle({
  value,
  onChange,
  ariaLabel,
}: {
  value: boolean;
  onChange: (next: boolean) => void;
  ariaLabel: string;
}) {
  return (
    <div className="fs-seg" role="group" aria-label={ariaLabel}>
      <button
        type="button"
        className={`fs-seg__btn${value ? ' fs-seg__btn--active' : ''}`}
        onClick={() => onChange(true)}
      >
        Yes
      </button>
      <button
        type="button"
        className={`fs-seg__btn${!value ? ' fs-seg__btn--active' : ''}`}
        onClick={() => onChange(false)}
      >
        No
      </button>
    </div>
  );
}

export default function FolioCustomizer({
  documents = [],
  documentsReadyChecked = true,
  initialTransactionId,
  onApplied,
  lockDocument = false,
  onClose,
}: FolioCustomizerProps) {
  const [selectedDocId, setSelectedDocId] = useState<string>(
    initialTransactionId || documents.find((d) => d.ready)?.transactionId || DEFAULT_DOC_KEY,
  );
  const didAutoSelectRef = useRef<boolean>(Boolean(initialTransactionId));
  const [presets, setPresets] = useState<FolioPreset[]>(() => loadFolioPresets());

  // Wait until transfer status is checked, then auto-select the first READY manuscript (one that
  // actually has transferred Master Content pages) so the user sees a real designed booklet first.
  useEffect(() => {
    if (didAutoSelectRef.current || !documentsReadyChecked) return;
    if (documents.length === 0) return;
    const firstReady = documents.find((d) => d.ready) ?? null;
    if (firstReady) {
      didAutoSelectRef.current = true;
      setSelectedDocId(firstReady.transactionId);
    }
  }, [documents, documentsReadyChecked]);
  const [activePresetId, setActivePresetId] = useState<string | null>(null);

  const [config, setConfig] = useState<FolioConfig>(() => {
    const docId = initialTransactionId || documents[0]?.transactionId;
    if (docId) {
      const saved = loadDocumentFolio(docId);
      if (saved) return cloneFolioConfig(saved.config);
    }
    const fallback = loadDefaultAllPagesFolio();
    return fallback ? cloneFolioConfig(fallback) : createDefaultFolioConfig();
  });

  // Real designed booklet state (loaded automatically when a document is picked)
  const [bookletLoading, setBookletLoading] = useState(false);
  const [bookletNote, setBookletNote] = useState<string | null>(null);
  const [previewData, setPreviewData] = useState<PreviewData | null>(null);
  const [formatView, setFormatView] = useState<IdmlFormatView | null>(null);
  const [coverData, setCoverData] = useState<ManuscriptCoverResponse | null>(null);
  const [jumblingData, setJumblingData] = useState<JumblingResult | null>(null);

  // UI state
  const [tab, setTab] = useState<EditorTab>('footer');
  const [activeSeries, setActiveSeries] = useState<BookletSeries>('A');
  const [layoutSide, setLayoutSide] = useState<'odd' | 'even'>('odd');
  const [viewMode, setViewMode] = useState<BookletViewMode>('all');
  const [activePage, setActivePage] = useState<number>(1);
  const [zoom, setZoom] = useState<number>(0.65);
  const [showGuides, setShowGuides] = useState<boolean>(false);
  const [selectedElement, setSelectedElement] = useState<FolioElementKey | null>(null);
  const [toast, setToast] = useState<string | null>(null);

  // Save Preset inline state
  const [presetName, setPresetName] = useState('');
  const [presetDesc, setPresetDesc] = useState('');

  const activeDocument = useMemo(
    () => documents.find((d) => d.transactionId === selectedDocId) ?? null,
    [documents, selectedDocId],
  );

  // Load real document booklet (covers + all target pages + auto-populated variables)
  useEffect(() => {
    if (!selectedDocId || selectedDocId === DEFAULT_DOC_KEY) {
      setPreviewData(null);
      setFormatView(null);
      setCoverData(null);
      setJumblingData(null);
      setBookletNote(null);
      return;
    }

    let cancelled = false;
    setBookletLoading(true);
    setBookletNote(null);

    Promise.all([
      previewIdml(selectedDocId).then(
        (data) => ({ data, err: null as string | null }),
        (err: unknown) => {
          const msg =
            typeof err === 'object' &&
            err !== null &&
            'response' in err &&
            (err as { response?: { data?: { error?: string } } }).response?.data?.error
              ? String((err as { response?: { data?: { error?: string } } }).response!.data!.error)
              : 'No transferred Master Content found for this manuscript.';
          return { data: null, err: msg };
        },
      ),
      getIdmlFormat(selectedDocId).catch(() => null),
      getManuscriptCover(selectedDocId).catch(() => null),
      getCatchCoverVariables(selectedDocId).catch(() => null),
      getLatestJumbling(selectedDocId).catch(() => null),
    ])
      .then(([pvRes, fv, cv, vars, jm]) => {
        if (cancelled) return;
        const pv = pvRes.data;
        setPreviewData(pv);
        setFormatView(fv);
        setCoverData(cv);
        setJumblingData(jm);

        const savedDocFolio = loadDocumentFolio(selectedDocId);
        if (savedDocFolio) {
          setConfig(cloneFolioConfig(savedDocFolio.config));
          setActivePresetId(savedDocFolio.presetId ?? null);
          setActiveSeries(savedDocFolio.config.masterSeries || 'A');
        } else {
          // Auto-fill folio variables from the real selected document (including cover examTitle/paperCode)
          const extracted = extractVariablesFromDocument({
            subjectName: vars?.subjectName ?? activeDocument?.subjectName,
            code: vars?.code ?? activeDocument?.code,
            sessionName: vars?.sessionName,
            paperCode: cv?.design?.paperCode,
            examTitle: cv?.design?.examTitle,
            series: cv?.design?.series ?? 'A',
            tokens: vars?.tokens,
          });
          setConfig((prev) => ({
            ...prev,
            variables: {
              ...prev.variables,
              ...extracted,
            },
            previewTotalPages: pv?.check.expectedPages || prev.previewTotalPages,
          }));
          if (cv?.design?.series) setActiveSeries(cv.design.series);
        }

        setActivePage(1);

        if (!pv) {
          setBookletNote(
            pvRes.err || 'This manuscript is not transferred to Master Content yet — select a transferred manuscript (e.g. one with a cover & IDML batch) to preview its exact designed booklet.',
          );
        } else if (!cv?.saved) {
          setBookletNote('Loaded real content pages. No custom cover saved yet — open Import IDML → Design Cover Pages to add front & back covers.');
        }
      })
      .finally(() => {
        if (!cancelled) setBookletLoading(false);
      });

    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [selectedDocId]);

  const showToast = (msg: string) => setToast(msg);

  const liveFolioSample = useMemo(
    () => resolveFolioString(config, activeSeries, config.covers.startPageNumberCount || 2, config.previewTotalPages),
    [config, activeSeries],
  );

  const availableSeries: BookletSeries[] = coverData?.saved && coverData.design.availableSeries?.length
    ? coverData.design.availableSeries
    : ALL_SERIES;

  // Toggle global item on/off
  const getGlobalEnabled = (key: FolioElementKey): boolean => {
    switch (key) {
      case 'folio':
        return config.folioEnabled;
      case 'pageNumber':
        return config.pageNumber.enabled;
      case 'pto':
        return config.pto.enabled;
      case 'footerText':
        return config.footerTextEnabled;
    }
  };

  const setGlobalEnabled = (key: FolioElementKey, enabled: boolean) => {
    setConfig((prev) => {
      switch (key) {
        case 'folio':
          return { ...prev, folioEnabled: enabled };
        case 'pageNumber':
          return { ...prev, pageNumber: { ...prev.pageNumber, enabled } };
        case 'pto':
          return { ...prev, pto: { ...prev.pto, enabled } };
        case 'footerText':
          return { ...prev, footerTextEnabled: enabled };
      }
    });
  };

  const currentLayout = config.sameForOddAndEven || layoutSide === 'odd' ? config.oddLayout : config.evenLayout;

  const setElementAlign = (key: FolioElementKey, align: FolioHorizontalAlign) => {
    const zone = alignToDefaultZone(align);
    setConfig((prev) => {
      const targetKey = prev.sameForOddAndEven || layoutSide === 'odd' ? 'oddLayout' : 'evenLayout';
      return {
        ...prev,
        [targetKey]: {
          ...prev[targetKey],
          elements: {
            ...prev[targetKey].elements,
            [key]: { ...prev[targetKey].elements[key], align, zone, visible: true },
          },
        },
      };
    });
  };

  const toggleVariable = (key: keyof FolioVariableSelection) => {
    setConfig((prev) => ({
      ...prev,
      customFolioTemplate: '',
      variableSelection: {
        ...prev.variableSelection,
        [key]: !prev.variableSelection[key],
      },
    }));
  };

  const handleApplyToDocument = () => {
    const activePreset = presets.find((p) => p.id === activePresetId);
    const updated = cloneFolioConfig(config);
    updated.masterSeries = activeSeries;
    if (selectedDocId !== DEFAULT_DOC_KEY) {
      saveDocumentFolio({
        transactionId: selectedDocId,
        manuscriptName: activeDocument?.label,
        config: updated,
        appliedScope: 'document',
        presetId: activePreset?.id,
        presetName: activePreset?.name,
        appliedAt: new Date().toISOString(),
      });
    } else {
      saveDefaultAllPagesFolio(updated);
    }
    onApplied?.(updated, 'document', selectedDocId);
    showToast(`Saved folio for ${activeDocument?.label || 'default template'} (Series ${activeSeries}).`);
  };

  const handleApplyToAllSeries = () => {
    const unified = cloneFolioConfig(config);
    unified.masterSeries = activeSeries;
    unified.availableSeries = availableSeries;
    unified.seriesOverrides = {}; // Every series inherits Master Series settings with its own {series} letter!
    setConfig(unified);
    if (selectedDocId !== DEFAULT_DOC_KEY) {
      saveDocumentFolio({
        transactionId: selectedDocId,
        manuscriptName: activeDocument?.label,
        config: unified,
        appliedScope: 'all-series',
        appliedAt: new Date().toISOString(),
      });
    } else {
      saveDefaultAllPagesFolio(unified);
    }
    onApplied?.(unified, 'all-series', selectedDocId);
    showToast(`Applied Master Series ${activeSeries} settings to all series (${availableSeries.join(', ')}). Switch tabs above to inspect each series.`);
  };

  const handleReset = () => {
    if (!window.confirm('Reset folio settings to defaults? Saved presets will remain untouched.')) return;
    setConfig(createDefaultFolioConfig());
    setActivePresetId(null);
    setSelectedElement(null);
    showToast('Reset to default folio settings.');
  };

  const handleSavePreset = () => {
    const name = presetName.trim();
    if (!name) return;
    const saved = saveFolioPreset(name, config, undefined, presetDesc.trim() || undefined);
    setPresets(loadFolioPresets());
    setActivePresetId(saved.id);
    setPresetName('');
    setPresetDesc('');
    showToast(`Saved preset "${saved.name}".`);
  };

  const totalPreviewPages = previewData?.check.expectedPages || config.previewTotalPages || 32;

  return (
    <div className="folio-studio">
      {/* Clean Single-Row Top Bar */}
      <div className="fs-topbar">
        <div className="fs-topbar__left">
          {!lockDocument && (
            <select
              className="fs-doc-select"
              value={selectedDocId}
              onChange={(e) => setSelectedDocId(e.target.value)}
              aria-label="Select document"
            >
              <option value={DEFAULT_DOC_KEY}>Sample 32-Page Booklet (Default)</option>
              {documents.map((doc) => (
                <option key={doc.transactionId} value={doc.transactionId}>
                  {doc.label}
                  {doc.sublabel ? ` · ${doc.sublabel}` : ''}
                </option>
              ))}
            </select>
          )}

          <div className="fs-series-group">
            <span className="fs-series-label">Series</span>
            <div className="fs-series-pills" role="tablist" aria-label="Booklet series">
              {availableSeries.map((s) => (
                <button
                  key={s}
                  type="button"
                  role="tab"
                  aria-selected={activeSeries === s}
                  className={`fs-series-pill${activeSeries === s ? ' fs-series-pill--active' : ''}`}
                  onClick={() => setActiveSeries(s)}
                >
                  {s}
                </button>
              ))}
            </div>
          </div>
        </div>

        <div className="fs-topbar__actions">
          <button
            type="button"
            className="fs-btn fs-btn--soft"
            onClick={handleApplyToAllSeries}
            title="Apply the current configuration to all series (automatically swaps the Series letter)"
          >
            Apply to All Series
          </button>
          <button type="button" className="fs-btn fs-btn--primary" onClick={handleApplyToDocument}>
            Save &amp; Apply
          </button>
          <button type="button" className="fs-btn fs-btn--danger" onClick={handleReset}>
            Reset
          </button>
          {onClose && (
            <button type="button" className="fs-btn" onClick={onClose}>
              Close
            </button>
          )}
        </div>
      </div>

      {toast && (
        <div className="fs-toast" role="status">
          <span>{toast}</span>
          <button type="button" onClick={() => setToast(null)} aria-label="Dismiss">
            ×
          </button>
        </div>
      )}

      {/* Main 2-Pane Workspace */}
      <div className="fs-workspace">
        {/* LEFT: Compact, Uncluttered 3-Tab Editor */}
        <div className="fs-panel">
          <div className="fs-tabs" role="tablist">
            <button
              type="button"
              role="tab"
              aria-selected={tab === 'footer'}
              className={`fs-tab${tab === 'footer' ? ' fs-tab--active' : ''}`}
              onClick={() => setTab('footer')}
            >
              Footer
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={tab === 'pages'}
              className={`fs-tab${tab === 'pages' ? ' fs-tab--active' : ''}`}
              onClick={() => setTab('pages')}
            >
              Pages &amp; Offset
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={tab === 'presets'}
              className={`fs-tab${tab === 'presets' ? ' fs-tab--active' : ''}`}
              onClick={() => setTab('presets')}
            >
              Presets ({presets.length})
            </button>
          </div>

          <div className="fs-panel__body">
            {/* TAB 1: FOOTER CONTENT, VARIABLES & ALIGNMENT */}
            {tab === 'footer' && (
              <>
                {/* Checklist of footer items + inline alignment */}
                <div className="fs-group">
                  <div className="fs-group__title">
                    <span>Include in Footer</span>
                    {!config.sameForOddAndEven && (
                      <div className="fs-seg">
                        <button
                          type="button"
                          className={`fs-seg__btn${layoutSide === 'odd' ? ' fs-seg__btn--active' : ''}`}
                          onClick={() => setLayoutSide('odd')}
                        >
                          Odd
                        </button>
                        <button
                          type="button"
                          className={`fs-seg__btn${layoutSide === 'even' ? ' fs-seg__btn--active' : ''}`}
                          onClick={() => setLayoutSide('even')}
                        >
                          Even
                        </button>
                      </div>
                    )}
                  </div>

                  {FOLIO_ELEMENT_META.map(({ key, label }) => {
                    const enabled = getGlobalEnabled(key);
                    const align = currentLayout.elements[key].align;
                    return (
                      <div
                        key={key}
                        className={`fs-item-row${selectedElement === key ? ' fs-item-row--selected' : ''}`}
                        onClick={() => setSelectedElement(key)}
                      >
                        <Switch
                          checked={enabled}
                          label={`Toggle ${label}`}
                          onChange={(next) => setGlobalEnabled(key, next)}
                        />
                        <span className="fs-item-row__name">{label}</span>
                        <div className="fs-seg" role="group" aria-label={`${label} alignment`}>
                          {FOLIO_ALIGNMENTS.map((a) => (
                            <button
                              key={a.value}
                              type="button"
                              className={`fs-seg__btn${align === a.value ? ' fs-seg__btn--active' : ''}`}
                              onClick={() => setElementAlign(key, a.value)}
                              title={a.value === 'left' ? 'Align Left' : a.value === 'center' ? 'Align Centre' : 'Align Right'}
                            >
                              {a.label}
                            </button>
                          ))}
                        </div>
                      </div>
                    );
                  })}
                </div>

                {/* Folio Variable Builder */}
                {config.folioEnabled && (
                  <div className="fs-group">
                    <div className="fs-group__title">
                      <span>Folio Variables</span>
                      <span className="fs-formula-preview__tag">Series {activeSeries}</span>
                    </div>

                    <div className="fs-formula-preview">
                      <span>{liveFolioSample || '—'}</span>
                      <span className="fs-formula-preview__tag">Live</span>
                    </div>

                    <div className="fs-var-pills">
                      {FOLIO_VARIABLE_META.map((v) => {
                        const on = config.variableSelection[v.key];
                        return (
                          <button
                            key={v.key}
                            type="button"
                            className={`fs-var-pill${on ? ' fs-var-pill--on' : ''}`}
                            onClick={() => toggleVariable(v.key)}
                            title={on ? `Click to remove ${v.label}` : `Click to include ${v.label}`}
                          >
                            {on ? '✓ ' : '+ '}
                            {v.label}
                          </button>
                        );
                      })}
                    </div>

                    <div className="fs-grid-2">
                      {config.variableSelection.subject && (
                        <label className="fs-field">
                          <span>Subject</span>
                          <input
                            type="text"
                            value={config.variables.subject}
                            placeholder="Physics"
                            onChange={(e) =>
                              setConfig((prev) => ({ ...prev, variables: { ...prev.variables, subject: e.target.value } }))
                            }
                          />
                        </label>
                      )}
                      {config.variableSelection.semester && (
                        <label className="fs-field">
                          <span>Semester</span>
                          <input
                            type="text"
                            value={config.variables.semester}
                            placeholder="II"
                            onChange={(e) =>
                              setConfig((prev) => ({ ...prev, variables: { ...prev.variables, semester: e.target.value } }))
                            }
                          />
                        </label>
                      )}
                      {config.variableSelection.subjectCode && (
                        <label className="fs-field">
                          <span>Subject Code</span>
                          <input
                            type="text"
                            value={config.variables.subjectCode}
                            placeholder="13"
                            onChange={(e) =>
                              setConfig((prev) => ({
                                ...prev,
                                variables: { ...prev.variables, subjectCode: e.target.value },
                              }))
                            }
                          />
                        </label>
                      )}
                      {config.variableSelection.year && (
                        <label className="fs-field">
                          <span>Year</span>
                          <input
                            type="text"
                            value={config.variables.year}
                            placeholder="2026"
                            onChange={(e) =>
                              setConfig((prev) => ({ ...prev, variables: { ...prev.variables, year: e.target.value } }))
                            }
                          />
                        </label>
                      )}
                      {config.variableSelection.catchNumber && (
                        <label className="fs-field">
                          <span>Catch Number</span>
                          <input
                            type="text"
                            value={config.variables.catchNumber}
                            placeholder="CN-001"
                            onChange={(e) =>
                              setConfig((prev) => ({
                                ...prev,
                                variables: { ...prev.variables, catchNumber: e.target.value },
                              }))
                            }
                          />
                        </label>
                      )}
                      <label className="fs-field">
                        <span>Separator</span>
                        <select
                          value={config.segmentSeparator}
                          onChange={(e) =>
                            setConfig((prev) => ({ ...prev, segmentSeparator: e.target.value, customFolioTemplate: '' }))
                          }
                        >
                          <option value="\">\ (Backslash)</option>
                          <option value="/">/ (Slash)</option>
                          <option value="-">- (Hyphen)</option>
                          <option value=" · ">· (Dot)</option>
                          <option value=" | ">| (Pipe)</option>
                        </select>
                      </label>
                    </div>
                    <p className="fs-hint">
                      Series automatically updates when you switch between A / B / C / D or click <strong>Apply to All Series</strong>.
                    </p>
                  </div>
                )}

                {/* Page Number Options */}
                {config.pageNumber.enabled && (
                  <div className="fs-group">
                    <div className="fs-group__title">
                      <span>Page Number Format</span>
                    </div>
                    <div className="fs-grid-2">
                      <label className="fs-field">
                        <span>Style</span>
                        <select
                          value={config.pageNumber.format}
                          onChange={(e) =>
                            setConfig((prev) => ({
                              ...prev,
                              pageNumber: { ...prev.pageNumber, format: e.target.value as FolioPageNumberFormat },
                            }))
                          }
                        >
                          <option value="bracket">[ 2 ]</option>
                          <option value="numeric">2</option>
                          <option value="page-prefix">Page 2</option>
                          <option value="of-total">2 / {totalPreviewPages}</option>
                          <option value="dash">– 2 –</option>
                        </select>
                      </label>
                      <label className="fs-field">
                        <span>Starts at count</span>
                        <input
                          type="number"
                          min={0}
                          max={999}
                          value={config.covers.startPageNumberCount}
                          onChange={(e) =>
                            setConfig((prev) => ({
                              ...prev,
                              covers: { ...prev.covers, startPageNumberCount: Math.max(0, Number(e.target.value) || 0) },
                            }))
                          }
                        />
                      </label>
                    </div>
                  </div>
                )}

                {/* PTO Options */}
                {config.pto.enabled && (
                  <div className="fs-group">
                    <div className="fs-group__title">
                      <span>P.T.O. Settings</span>
                    </div>
                    <div className="fs-grid-2">
                      <label className="fs-field">
                        <span>Text</span>
                        <input
                          type="text"
                          value={config.pto.text}
                          onChange={(e) =>
                            setConfig((prev) => ({ ...prev, pto: { ...prev.pto, text: e.target.value } }))
                          }
                        />
                      </label>
                      <div style={{ display: 'flex', flexDirection: 'column', justifyContent: 'center', gap: 6 }}>
                        <div className="fs-toggle-line">
                          <span style={{ fontSize: 12 }}>Odd pages</span>
                          <Switch
                            checked={config.pto.oddEnabled}
                            label="Show PTO on odd pages"
                            onChange={(next) =>
                              setConfig((prev) => ({ ...prev, pto: { ...prev.pto, oddEnabled: next } }))
                            }
                          />
                        </div>
                        <div className="fs-toggle-line">
                          <span style={{ fontSize: 12 }}>Even pages</span>
                          <Switch
                            checked={config.pto.evenEnabled}
                            label="Show PTO on even pages"
                            onChange={(next) =>
                              setConfig((prev) => ({ ...prev, pto: { ...prev.pto, evenEnabled: next } }))
                            }
                          />
                        </div>
                      </div>
                    </div>
                    <div className="fs-toggle-line">
                      <span style={{ fontSize: 12 }}>Hide on last page</span>
                      <Switch
                        checked={config.pto.hideOnLastPage}
                        label="Hide PTO on last page"
                        onChange={(next) =>
                          setConfig((prev) => ({ ...prev, pto: { ...prev.pto, hideOnLastPage: next } }))
                        }
                      />
                    </div>
                  </div>
                )}

                {/* Optional Custom Text */}
                {config.footerTextEnabled && (
                  <div className="fs-group">
                    <div className="fs-group__title">
                      <span>Custom Footer Text</span>
                    </div>
                    <label className="fs-field">
                      <input
                        type="text"
                        value={config.footerText}
                        placeholder="e.g. CONFIDENTIAL — Do not detach pages"
                        onChange={(e) => setConfig((prev) => ({ ...prev, footerText: e.target.value }))}
                      />
                    </label>
                  </div>
                )}
              </>
            )}

            {/* TAB 2: PAGES, COVERS, OFFSET & ODD/EVEN */}
            {tab === 'pages' && (
              <>
                <div className="fs-group">
                  <div className="fs-group__title">
                    <span>Offset Below Text Area</span>
                    <span>{config.styling.offsetBelowTextPt} pt</span>
                  </div>
                  <div className="fs-offset-row">
                    <input
                      type="range"
                      min={10}
                      max={70}
                      step={1}
                      value={config.styling.offsetBelowTextPt}
                      onChange={(e) =>
                        setConfig((prev) => ({
                          ...prev,
                          styling: { ...prev.styling, offsetBelowTextPt: Number(e.target.value) },
                        }))
                      }
                    />
                    <label className="fs-field">
                      <input
                        type="number"
                        min={0}
                        max={75}
                        value={config.styling.offsetBelowTextPt}
                        onChange={(e) =>
                          setConfig((prev) => ({
                            ...prev,
                            styling: {
                              ...prev.styling,
                              offsetBelowTextPt: Math.max(0, Math.min(75, Number(e.target.value) || 0)),
                            },
                          }))
                        }
                      />
                    </label>
                  </div>
                  <p className="fs-hint">Default is <strong>50 pt</strong> below the bottom edge of the page text area.</p>
                </div>

                {/* Front & Back Cover Yes/No Rules */}
                <div className="fs-group">
                  <div className="fs-group__title">
                    <span>Front &amp; Back Covers</span>
                  </div>

                  <div className="fs-cover-card">
                    <span className="fs-cover-card__title">Front Cover</span>
                    <div className="fs-yn-row">
                      <span>Include in page count</span>
                      <YesNoToggle
                        value={config.covers.includeFrontInCount}
                        ariaLabel="Include front cover in page count"
                        onChange={(next) =>
                          setConfig((prev) => ({ ...prev, covers: { ...prev.covers, includeFrontInCount: next } }))
                        }
                      />
                    </div>
                    <div className="fs-yn-row">
                      <span>Show folio on front cover</span>
                      <YesNoToggle
                        value={config.covers.showFolioOnFront}
                        ariaLabel="Show folio on front cover"
                        onChange={(next) =>
                          setConfig((prev) => ({ ...prev, covers: { ...prev.covers, showFolioOnFront: next } }))
                        }
                      />
                    </div>
                    <div className="fs-yn-row">
                      <span>Show page number on front cover</span>
                      <YesNoToggle
                        value={config.covers.showPageNumberOnFront}
                        ariaLabel="Show page number on front cover"
                        onChange={(next) =>
                          setConfig((prev) => ({ ...prev, covers: { ...prev.covers, showPageNumberOnFront: next } }))
                        }
                      />
                    </div>
                  </div>

                  <div className="fs-cover-card">
                    <span className="fs-cover-card__title">Back Cover</span>
                    <div className="fs-yn-row">
                      <span>Include in page count</span>
                      <YesNoToggle
                        value={config.covers.includeBackInCount}
                        ariaLabel="Include back cover in page count"
                        onChange={(next) =>
                          setConfig((prev) => ({ ...prev, covers: { ...prev.covers, includeBackInCount: next } }))
                        }
                      />
                    </div>
                    <div className="fs-yn-row">
                      <span>Show folio on back cover</span>
                      <YesNoToggle
                        value={config.covers.showFolioOnBack}
                        ariaLabel="Show folio on back cover"
                        onChange={(next) =>
                          setConfig((prev) => ({ ...prev, covers: { ...prev.covers, showFolioOnBack: next } }))
                        }
                      />
                    </div>
                    <div className="fs-yn-row">
                      <span>Show page number on back cover</span>
                      <YesNoToggle
                        value={config.covers.showPageNumberOnBack}
                        ariaLabel="Show page number on back cover"
                        onChange={(next) =>
                          setConfig((prev) => ({ ...prev, covers: { ...prev.covers, showPageNumberOnBack: next } }))
                        }
                      />
                    </div>
                  </div>
                </div>

                {/* Numbering Start */}
                <div className="fs-group">
                  <div className="fs-group__title">
                    <span>Numbering Start</span>
                  </div>
                  <div className="fs-grid-2">
                    <label className="fs-field">
                      <span>Start folio on page #</span>
                      <input
                        type="number"
                        min={0}
                        max={200}
                        value={config.covers.startFolioFromPage}
                        onChange={(e) =>
                          setConfig((prev) => ({
                            ...prev,
                            covers: { ...prev.covers, startFolioFromPage: Math.max(0, Number(e.target.value) || 0) },
                          }))
                        }
                      />
                    </label>
                    <label className="fs-field">
                      <span>Starting page number</span>
                      <input
                        type="number"
                        min={0}
                        max={999}
                        value={config.covers.startPageNumberCount}
                        onChange={(e) =>
                          setConfig((prev) => ({
                            ...prev,
                            covers: { ...prev.covers, startPageNumberCount: Math.max(0, Number(e.target.value) || 0) },
                          }))
                        }
                      />
                    </label>
                  </div>
                  <p className="fs-hint">
                    Set <strong>Start folio on page #</strong> to <code>0</code> for automatic (starts right after front cover).
                  </p>
                  <div className="fs-yn-row">
                    <span>Show folio on rough-work pages</span>
                    <YesNoToggle
                      value={config.covers.showOnRoughWork}
                      ariaLabel="Show folio on rough work pages"
                      onChange={(next) =>
                        setConfig((prev) => ({ ...prev, covers: { ...prev.covers, showOnRoughWork: next } }))
                      }
                    />
                  </div>
                </div>

                {/* Odd & Even Layout */}
                <div className="fs-group">
                  <div className="fs-toggle-line">
                    <span>Same layout for Odd &amp; Even</span>
                    <Switch
                      checked={config.sameForOddAndEven}
                      label="Same settings for odd and even pages"
                      onChange={(next) => setConfig((prev) => ({ ...prev, sameForOddAndEven: next }))}
                    />
                  </div>
                  {!config.sameForOddAndEven && (
                    <p className="fs-hint">
                      Switch back to the <strong>Footer</strong> tab and toggle <strong>Odd / Even</strong> to set independent alignments.
                    </p>
                  )}
                </div>

                {/* Typography */}
                <div className="fs-group">
                  <div className="fs-group__title">
                    <span>Typography</span>
                  </div>
                  <div className="fs-grid-2">
                    <label className="fs-field">
                      <span>Font size (pt)</span>
                      <input
                        type="number"
                        min={7}
                        max={16}
                        step={0.5}
                        value={config.styling.fontSizePt}
                        onChange={(e) =>
                          setConfig((prev) => ({
                            ...prev,
                            styling: { ...prev.styling, fontSizePt: Math.max(7, Math.min(16, Number(e.target.value) || 10)) },
                          }))
                        }
                      />
                    </label>
                    <label className="fs-field">
                      <span>Font family</span>
                      <select
                        value={config.styling.fontFamily}
                        onChange={(e) =>
                          setConfig((prev) => ({
                            ...prev,
                            styling: { ...prev.styling, fontFamily: e.target.value as FolioFontFamily },
                          }))
                        }
                      >
                        <option value="sans">Sans-serif (Clean)</option>
                        <option value="serif">Serif (Print)</option>
                        <option value="mono">Monospace</option>
                      </select>
                    </label>
                  </div>
                  <div className="fs-toggle-line">
                    <span style={{ fontSize: 12 }}>Bold folio text</span>
                    <Switch
                      checked={config.styling.boldFolio}
                      label="Bold folio text"
                      onChange={(next) =>
                        setConfig((prev) => ({ ...prev, styling: { ...prev.styling, boldFolio: next } }))
                      }
                    />
                  </div>
                  <div className="fs-toggle-line">
                    <span style={{ fontSize: 12 }}>Hairline divider above footer</span>
                    <Switch
                      checked={config.styling.dividerLine}
                      label="Divider rule above footer"
                      onChange={(next) =>
                        setConfig((prev) => ({ ...prev, styling: { ...prev.styling, dividerLine: next } }))
                      }
                    />
                  </div>
                </div>
              </>
            )}

            {/* TAB 3: PRESETS */}
            {tab === 'presets' && (
              <>
                <div className="fs-group">
                  <div className="fs-group__title">
                    <span>Save Current as Preset</span>
                  </div>
                  <label className="fs-field">
                    <span>Preset name</span>
                    <input
                      type="text"
                      value={presetName}
                      placeholder="e.g. University Physics Booklet"
                      onChange={(e) => setPresetName(e.target.value)}
                    />
                  </label>
                  <label className="fs-field">
                    <span>Notes (optional)</span>
                    <input
                      type="text"
                      value={presetDesc}
                      placeholder="32-page exam booklet format"
                      onChange={(e) => setPresetDesc(e.target.value)}
                    />
                  </label>
                  <button
                    type="button"
                    className="fs-btn fs-btn--primary"
                    disabled={!presetName.trim()}
                    onClick={handleSavePreset}
                  >
                    Save Preset
                  </button>
                </div>

                <div className="fs-group">
                  <div className="fs-group__title">
                    <span>Saved Presets</span>
                  </div>
                  {presets.map((p) => (
                    <div
                      key={p.id}
                      className={`fs-preset-row${activePresetId === p.id ? ' fs-preset-row--active' : ''}`}
                    >
                      <div style={{ minWidth: 0 }}>
                        <div className="fs-preset-row__name">{p.name}</div>
                        {p.description && <div className="fs-preset-row__desc">{p.description}</div>}
                      </div>
                      <div style={{ display: 'flex', gap: 6, flexShrink: 0 }}>
                        <button
                          type="button"
                          className="fs-btn fs-btn--xs"
                          onClick={() => {
                            setConfig(cloneFolioConfig(p.config));
                            setActivePresetId(p.id);
                            showToast(`Loaded preset "${p.name}".`);
                          }}
                        >
                          Load
                        </button>
                        <button
                          type="button"
                          className="fs-btn fs-btn--xs fs-btn--danger"
                          onClick={() => {
                            if (!window.confirm(`Delete preset "${p.name}"?`)) return;
                            setPresets(deleteFolioPreset(p.id));
                            if (activePresetId === p.id) setActivePresetId(null);
                          }}
                        >
                          Delete
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
              </>
            )}
          </div>
        </div>

        {/* RIGHT: Full Designed Booklet Preview (Covers + All Target Pages) */}
        <aside className="fs-preview-pane" aria-label="Live Booklet Preview">
          <div className="fs-preview-toolbar">
            <div className="fs-preview-toolbar__group">
              <div className="fs-seg" role="tablist" aria-label="Preview view mode">
                {(
                  [
                    { key: 'all', label: 'All Pages' },
                    { key: 'tabbed', label: 'Tabbed' },
                    { key: 'single', label: 'Single' },
                  ] as { key: BookletViewMode; label: string }[]
                ).map((m) => (
                  <button
                    key={m.key}
                    type="button"
                    role="tab"
                    aria-selected={viewMode === m.key}
                    className={`fs-seg__btn${viewMode === m.key ? ' fs-seg__btn--active' : ''}`}
                    style={{ padding: '5px 10px' }}
                    onClick={() => setViewMode(m.key)}
                  >
                    {m.label}
                  </button>
                ))}
              </div>
              <span style={{ fontSize: 11.5, color: 'var(--text-muted)', fontWeight: 600 }}>
                Series {activeSeries}
              </span>
            </div>

            <div className="fs-preview-toolbar__group">
              <div className="fs-stepper">
                <button
                  type="button"
                  disabled={activePage <= 1}
                  onClick={() => setActivePage((p) => Math.max(1, p - 1))}
                  title="Previous page"
                >
                  ‹
                </button>
                <span>
                  #{activePage}/{totalPreviewPages}
                </span>
                <button
                  type="button"
                  disabled={activePage >= totalPreviewPages}
                  onClick={() => setActivePage((p) => Math.min(totalPreviewPages, p + 1))}
                  title="Next page"
                >
                  ›
                </button>
              </div>
              <button
                type="button"
                className={`fs-btn fs-btn--xs${showGuides ? ' fs-btn--soft' : ''}`}
                onClick={() => setShowGuides((v) => !v)}
              >
                {showGuides ? 'Hide Guides' : 'Guides'}
              </button>
              <select
                value={zoom}
                onChange={(e) => setZoom(Number(e.target.value))}
                aria-label="Zoom"
              >
                {[0.35, 0.45, 0.55, 0.65, 0.75, 0.9].map((z) => (
                  <option key={z} value={z}>
                    {Math.round(z * 100)}%
                  </option>
                ))}
              </select>
            </div>
          </div>

          <FolioBookletPreview
            config={config}
            activeSeries={activeSeries}
            documentLabel={activeDocument?.label}
            isSampleDocument={selectedDocId === DEFAULT_DOC_KEY}
            previewData={previewData}
            formatView={formatView}
            cover={coverData}
            jumbling={jumblingData}
            loading={bookletLoading}
            loadNote={bookletNote}
            viewMode={viewMode}
            activePage={activePage}
            onSelectPage={setActivePage}
            zoom={zoom}
            showGuides={showGuides}
            selectedElement={selectedElement}
            onSelectElement={(key, side) => {
              setSelectedElement(key);
              if (!config.sameForOddAndEven) setLayoutSide(side);
              setTab('footer');
            }}
          />
        </aside>
      </div>
    </div>
  );
}
