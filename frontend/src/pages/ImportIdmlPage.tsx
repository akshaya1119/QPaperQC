import { useEffect, useRef, useState } from 'react';
import { getEligibleManuscripts, type EligibleManuscript } from '../api/manuscriptQc';
import {
  previewIdmlImport,
  confirmIdmlImport,
  idmlImportErrorMessage,
  type IdmlImportResult,
} from '../api/idmlImport';
import { getManuscriptCover, saveCoverPageCounts, type ManuscriptCoverResponse } from '../api/coverPages';
import CoverPageDesigner from '../components/CoverPageDesigner';
import Pager from '../components/Pager';
import './MasterContentTransferPage.css';

/**
 * Reads back a human-corrected IDML — the reverse of Export to IDML. Two-step: Preview parses and
 * validates the upload without saving anything; Confirm Import re-submits the same file and
 * persists it (a fresh parse, not "commit the preview" — no server-side staging to drift out of
 * sync with what's actually in the file).
 */
export default function ImportIdmlPage() {
  const [manuscripts, setManuscripts] = useState<EligibleManuscript[] | null>(null);
  const [listError, setListError] = useState<string | null>(null);
  const [listLoading, setListLoading] = useState(false);
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0); // 0-based
  const [pageSize, setPageSize] = useState(25);

  const [active, setActive] = useState<EligibleManuscript | null>(null);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const [file, setFile] = useState<File | null>(null);

  // Whether placed images were embedded in the IDML (the common/recommended case, already
  // extracted directly from the file) or left as links (InDesign's own default for placed
  // images) — in which case the actual image files must be uploaded separately so the backend
  // can match them to questions by filename.
  const [imageMode, setImageMode] = useState<'EMBEDDED' | 'LINKED'>('EMBEDDED');
  const [linkedImages, setLinkedImages] = useState<File[]>([]);

  // How many pages at the very start/end of the corrected file are cover pages the human added in
  // InDesign — everything else is assumed to be content + rough work, computed automatically from
  // Page Count Master. This is what lets the (not-yet-built beyond this) jumbling engine know which
  // page positions are actual content vs. fixed covers.
  const [frontCoverPageCount, setFrontCoverPageCount] = useState(0);
  const [backCoverPageCount, setBackCoverPageCount] = useState(0);

  const [coverDesign, setCoverDesign] = useState<ManuscriptCoverResponse | null>(null);
  const [coverLoading, setCoverLoading] = useState(false);
  const [coverError, setCoverError] = useState<string | null>(null);
  const [countsSavedNote, setCountsSavedNote] = useState<string | null>(null);
  const [designerOpen, setDesignerOpen] = useState(false);
  const countsTimerRef = useRef<number | null>(null);

  const persistCoverCounts = (txId: string, nextFront: number, nextBack: number) => {
    setFrontCoverPageCount(nextFront);
    setBackCoverPageCount(nextBack);
    setCountsSavedNote('Saving…');
    if (countsTimerRef.current) {
      window.clearTimeout(countsTimerRef.current);
    }
    countsTimerRef.current = window.setTimeout(async () => {
      try {
        const saved = await saveCoverPageCounts(txId, nextFront, nextBack);
        setCoverDesign(saved);
        setCountsSavedNote('Saved');
      } catch {
        setCountsSavedNote('Could not save counts');
      }
    }, 300);
  };

  const [preview, setPreview] = useState<IdmlImportResult | null>(null);
  const [previewing, setPreviewing] = useState(false);
  const [previewError, setPreviewError] = useState<string | null>(null);

  const [confirming, setConfirming] = useState(false);
  const [confirmError, setConfirmError] = useState<string | null>(null);
  const [confirmed, setConfirmed] = useState<IdmlImportResult | null>(null);

  const loadManuscripts = async () => {
    setListError(null);
    setListLoading(true);
    try {
      setManuscripts(await getEligibleManuscripts());
      setPage(0);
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

  const loadCoverDesign = async (transactionId: string) => {
    setCoverLoading(true);
    setCoverError(null);
    try {
      const res = await getManuscriptCover(transactionId);
      setCoverDesign(res);
      if (res.saved) {
        const fCount = res.design.frontCoverPageCount != null
          ? Math.max(0, res.design.frontCoverPageCount)
          : res.includeFrontCover
            ? 1
            : 0;
        const bCount = res.design.backCoverPageCount != null
          ? Math.max(0, res.design.backCoverPageCount)
          : res.includeBackCover
            ? 1
            : 0;
        setFrontCoverPageCount(fCount);
        setBackCoverPageCount(bCount);
      }
    } catch {
      setCoverError('Could not load saved cover page design');
    } finally {
      setCoverLoading(false);
    }
  };

  useEffect(() => {
    if (active?.transactionId && !coverDesign && !coverLoading && !coverError) {
      loadCoverDesign(active.transactionId);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [active?.transactionId]);

  const openManuscript = (manuscript: EligibleManuscript) => {
    setActive(manuscript);
    setFile(null);
    setImageMode('EMBEDDED');
    setLinkedImages([]);
    setFrontCoverPageCount(0);
    setBackCoverPageCount(0);
    setCoverDesign(null);
    setCoverError(null);
    setDesignerOpen(false);
    setPreview(null);
    setPreviewError(null);
    setConfirmError(null);
    setConfirmed(null);
    loadCoverDesign(manuscript.transactionId);
  };

  const backToList = () => {
    setActive(null);
    setFile(null);
    setImageMode('EMBEDDED');
    setLinkedImages([]);
    setFrontCoverPageCount(0);
    setBackCoverPageCount(0);
    setCoverDesign(null);
    setCoverError(null);
    setDesignerOpen(false);
    setPreview(null);
    setPreviewError(null);
    setConfirmError(null);
    setConfirmed(null);
    loadManuscripts();
  };

  const handleFileChange = (selected: File | null) => {
    setFile(selected);
    setPreview(null);
    setPreviewError(null);
    setConfirmError(null);
    setConfirmed(null);
  };

  const activeLinkedImages = imageMode === 'LINKED' ? linkedImages : undefined;

  const handlePreview = async () => {
    if (!active || !file) return;
    setPreviewError(null);
    setPreviewing(true);
    try {
      setPreview(await previewIdmlImport(active.transactionId, file, frontCoverPageCount, backCoverPageCount, activeLinkedImages));
    } catch (err) {
      setPreviewError(idmlImportErrorMessage(err));
    } finally {
      setPreviewing(false);
    }
  };

  const handleConfirm = async () => {
    if (!active || !file) return;
    setConfirmError(null);
    setConfirming(true);
    try {
      setConfirmed(await confirmIdmlImport(active.transactionId, file, frontCoverPageCount, backCoverPageCount, activeLinkedImages));
    } catch (err) {
      setConfirmError(idmlImportErrorMessage(err));
    } finally {
      setConfirming(false);
    }
  };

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
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: '0.75rem', marginBottom: '0.5rem' }}>
            <div>
              <p>
                <strong>Cover pages</strong> (design in-app for exported IDML, or enter counts for covers added in InDesign)
              </p>
              {coverDesign?.saved ? (
                <p className="master-content-transfer-page__meta">
                  Saved design: Series <strong>{coverDesign.design.series}</strong> ·{' '}
                  {coverDesign.design.frontCoverPageCount ?? (coverDesign.includeFrontCover ? 1 : 0)} front cover page(s) ·{' '}
                  {coverDesign.design.backCoverPageCount ?? (coverDesign.includeBackCover ? 1 : 0)} back cover page(s)
                  {coverDesign.design.paperCode ? ` · Code ${coverDesign.design.paperCode}` : ''}
                </p>
              ) : (
                <p className="master-content-transfer-page__meta">
                  {coverLoading ? 'Loading cover design…' : 'No cover page design saved yet — design front & back covers or load a reusable template.'}
                </p>
              )}
              {coverError && <p className="login-form__error">{coverError}</p>}
            </div>
            <button
              type="button"
              className="login-form__toggle-password"
              disabled={coverLoading}
              onClick={async () => {
                if (!coverDesign && active) {
                  await loadCoverDesign(active.transactionId);
                }
                setDesignerOpen(true);
              }}
            >
              {coverDesign?.saved ? 'Edit Cover Pages' : 'Design Cover Pages'}
            </button>
          </div>
          <label style={{ marginRight: '1.5rem' }}>
            Front cover pages{' '}
            <input
              type="number"
              min={0}
              max={10}
              value={frontCoverPageCount}
              onChange={(e) => {
                const next = Math.max(0, Math.min(10, Number(e.target.value)));
                if (active) persistCoverCounts(active.transactionId, next, backCoverPageCount);
                else setFrontCoverPageCount(next);
              }}
              style={{ width: '4rem' }}
            />
          </label>
          <label>
            Back cover pages{' '}
            <input
              type="number"
              min={0}
              max={10}
              value={backCoverPageCount}
              onChange={(e) => {
                const next = Math.max(0, Math.min(10, Number(e.target.value)));
                if (active) persistCoverCounts(active.transactionId, frontCoverPageCount, next);
                else setBackCoverPageCount(next);
              }}
              style={{ width: '4rem' }}
            />
          </label>
          {countsSavedNote && (
            <span className="master-content-transfer-page__meta" style={{ marginLeft: '0.75rem' }}>
              {countsSavedNote}
            </span>
          )}
        </div>

        {designerOpen && coverDesign && (
          <CoverPageDesigner
            transactionId={active.transactionId}
            manuscriptName={active.manuscriptName}
            initial={coverDesign}
            frontCoverPageCount={frontCoverPageCount}
            backCoverPageCount={backCoverPageCount}
            onSaved={(saved) => {
              setCoverDesign(saved);
              setFrontCoverPageCount(
                saved.design.frontCoverPageCount != null
                  ? saved.design.frontCoverPageCount
                  : saved.includeFrontCover
                    ? 1
                    : 0,
              );
              setBackCoverPageCount(
                saved.design.backCoverPageCount != null
                  ? saved.design.backCoverPageCount
                  : saved.includeBackCover
                    ? 1
                    : 0,
              );
            }}
            onDeleted={() => {
              loadCoverDesign(active.transactionId);
            }}
            onClose={() => setDesignerOpen(false)}
          />
        )}

        {confirmed ? (
          <div className="master-content-transfer-page__status master-content-transfer-page__status--done">
            <p>
              Import confirmed — <strong>{confirmed.actualPageCount}</strong> page(s),{' '}
              <strong>{confirmed.questions.length}</strong> question(s) recorded.
            </p>
          </div>
        ) : (
          <>
            <label className="login-form__field">
              <span>Corrected IDML file</span>
              <input
                ref={fileInputRef}
                type="file"
                accept=".idml"
                onChange={(e) => handleFileChange(e.target.files?.[0] ?? null)}
              />
            </label>

            <div className="master-content-transfer-page__status">
              <p>
                <strong>Placed images</strong>
              </p>
              <label style={{ marginRight: '1.5rem' }}>
                <input
                  type="radio"
                  name="imageMode"
                  checked={imageMode === 'EMBEDDED'}
                  onChange={() => setImageMode('EMBEDDED')}
                />{' '}
                Embedded (already inside the IDML)
              </label>
              <label>
                <input
                  type="radio"
                  name="imageMode"
                  checked={imageMode === 'LINKED'}
                  onChange={() => setImageMode('LINKED')}
                />{' '}
                Linked (not embedded)
              </label>

              {imageMode === 'LINKED' && (
                <label className="login-form__field" style={{ marginTop: '0.75rem' }}>
                  <span>Linked image files</span>
                  <input
                    type="file"
                    accept="image/*"
                    multiple
                    onChange={(e) => setLinkedImages(Array.from(e.target.files ?? []))}
                  />
                  {linkedImages.length > 0 && (
                    <span className="master-content-transfer-page__meta">{linkedImages.length} file(s) selected</span>
                  )}
                </label>
              )}
            </div>

            {previewError && <p className="login-form__error">{previewError}</p>}

            <button type="button" className="login-form__submit" onClick={handlePreview} disabled={!file || previewing}>
              {previewing ? 'Previewing…' : 'Preview'}
            </button>

            {preview && (
              <div className="master-content-transfer-page__status">
                <p>
                  <strong>Page count:</strong> {preview.actualPageCount} &nbsp;·&nbsp;{' '}
                  <strong>Questions found:</strong> {preview.questions.length}
                </p>
                {preview.questionsPerPage?.length > 0 && (
                  <p className="master-content-transfer-page__meta">
                    Questions on each content page: {preview.questionsPerPage.join(', ')} &nbsp;·&nbsp; {preview.roughWorkPages}{' '}
                    rough-work page{preview.roughWorkPages === 1 ? '' : 's'}. Jumbling will follow these pages.
                  </p>
                )}
                <table className="group-table">
                  <thead>
                    <tr>
                      <th>Question</th>
                      <th>Rendered Height</th>
                      <th>Image</th>
                    </tr>
                  </thead>
                  <tbody>
                    {preview.questions.map((q) => (
                      <tr key={q.questionNumber}>
                        <td>{q.questionNumber}</td>
                        <td>{q.renderedHeightPoints.toFixed(1)}</td>
                        <td>
                          {q.hasRealImage
                            ? 'Placed'
                            : q.imagePlacedButNotEmbedded
                              ? 'Placed but NOT embedded — re-export with links embedded'
                              : '—'}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>

                {confirmError && <p className="login-form__error">{confirmError}</p>}

                <button type="button" className="login-form__submit" onClick={handleConfirm} disabled={confirming}>
                  {confirming ? 'Confirming…' : 'Confirm Import'}
                </button>
              </div>
            )}
          </>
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
            <p className="group-search-results__empty">No manuscripts are ready for import yet.</p>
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
                        >
                          <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                            <path d="M1 12s4-7 11-7 11 7 11 7-4 7-11 7-11-7-11-7z" />
                            <circle cx="12" cy="12" r="3" />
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
    </div>
  );
}
