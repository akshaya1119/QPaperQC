import { useEffect, useRef, useState } from 'react';
import { getEligibleManuscripts, type EligibleManuscript } from '../api/manuscriptQc';
import {
  previewIdmlImport,
  confirmIdmlImport,
  idmlImportErrorMessage,
  type IdmlImportResult,
} from '../api/idmlImport';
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

  const openManuscript = (manuscript: EligibleManuscript) => {
    setActive(manuscript);
    setFile(null);
    setImageMode('EMBEDDED');
    setLinkedImages([]);
    setFrontCoverPageCount(0);
    setBackCoverPageCount(0);
    setPreview(null);
    setPreviewError(null);
    setConfirmError(null);
    setConfirmed(null);
  };

  const backToList = () => {
    setActive(null);
    setFile(null);
    setImageMode('EMBEDDED');
    setLinkedImages([]);
    setFrontCoverPageCount(0);
    setBackCoverPageCount(0);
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
                <strong>Cover pages</strong> (added in InDesign, not part of the generated content/rough-work pages)
              </p>
              <label style={{ marginRight: '1.5rem' }}>
                Front cover pages{' '}
                <input
                  type="number"
                  min={0}
                  value={frontCoverPageCount}
                  onChange={(e) => setFrontCoverPageCount(Math.max(0, Number(e.target.value)))}
                  style={{ width: '4rem' }}
                />
              </label>
              <label>
                Back cover pages{' '}
                <input
                  type="number"
                  min={0}
                  value={backCoverPageCount}
                  onChange={(e) => setBackCoverPageCount(Math.max(0, Number(e.target.value)))}
                  style={{ width: '4rem' }}
                />
              </label>
            </div>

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
          onChange={(e) => setSearch(e.target.value)}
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
            <table className="group-table">
              <thead>
                <tr>
                  <th>Group</th>
                  <th>Code</th>
                  <th>Manuscript Name</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                {filteredManuscripts.map((m) => (
                  <tr key={m.transactionId} className="group-table__row--clickable" onClick={() => openManuscript(m)}>
                    <td>{m.groupName ?? '—'}</td>
                    <td>{m.code}</td>
                    <td>{m.manuscriptName}</td>
                    <td>
                      <button type="button" onClick={(e) => { e.stopPropagation(); openManuscript(m); }}>
                        Open
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      )}
    </div>
  );
}
