import axios from 'axios';
import { useEffect, useRef, useState } from 'react';
import { compressPdf, COMPRESS_PDF_MAX_MB } from '../api/utility';
import './CompressPdfPage.css';

/** Must match UploadLimits.MANUSCRIPT_MAX_BYTES on the backend (and Receiving Manuscript). */
const MANUSCRIPT_LIMIT_MB = 40;
const MB = 1024 * 1024;

type Phase = 'idle' | 'uploading' | 'compressing' | 'done';

interface CompressedResult {
  blob: Blob;
  fileName: string;
  originalBytes: number;
}

function formatMb(bytes: number): string {
  return `${(bytes / MB).toFixed(1)} MB`;
}

/** Error replies arrive as a Blob (the request expects a PDF back), so the message is unpacked here. */
async function errorMessage(err: unknown): Promise<string> {
  if (axios.isAxiosError(err)) {
    const data = err.response?.data;
    if (data instanceof Blob) {
      try {
        const parsed = JSON.parse(await data.text());
        if (parsed?.error) return parsed.error;
      } catch {
        // not JSON — fall through to the generic message
      }
    }
    if (err.response?.status === 413) return `Maximum File Size Exceeded — the limit is ${COMPRESS_PDF_MAX_MB} MB.`;
  }
  return 'Could not compress this PDF.';
}

/**
 * Utility → Compress PDF. Large scanned manuscripts are often over the 40 MB upload limit; this
 * shrinks their page images (text untouched) so they can then be uploaded on Receiving Manuscript.
 * Nothing is stored — the compressed copy is only offered for download.
 */
export default function CompressPdfPage() {
  const [file, setFile] = useState<File | null>(null);
  const [phase, setPhase] = useState<Phase>('idle');
  const [uploadPercent, setUploadPercent] = useState(0);
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<CompressedResult | null>(null);
  const [downloadUrl, setDownloadUrl] = useState<string | null>(null);
  const fileInputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    return () => {
      if (downloadUrl) URL.revokeObjectURL(downloadUrl);
    };
  }, [downloadUrl]);

  const tooLarge = file !== null && file.size > COMPRESS_PDF_MAX_MB * MB;

  const chooseFile = (chosen: File | null) => {
    setFile(chosen);
    setResult(null);
    setDownloadUrl(null);
    setPhase('idle');
    setError(
      chosen && chosen.size > COMPRESS_PDF_MAX_MB * MB
        ? `Maximum File Size Exceeded — this file is ${formatMb(chosen.size)}; the limit is ${COMPRESS_PDF_MAX_MB} MB.`
        : null,
    );
  };

  const handleCompress = async () => {
    if (!file || tooLarge) return;
    setError(null);
    setResult(null);
    setDownloadUrl(null);
    setUploadPercent(0);
    setPhase('uploading');
    try {
      const blob = await compressPdf(file, (percent) => {
        setUploadPercent(percent);
        if (percent >= 100) setPhase('compressing');
      });
      const fileName = file.name.replace(/\.pdf$/i, '') + '-compressed.pdf';
      setResult({ blob, fileName, originalBytes: file.size });
      setDownloadUrl(URL.createObjectURL(blob));
      setPhase('done');
    } catch (err) {
      setError(await errorMessage(err));
      setPhase('idle');
    }
  };

  const busy = phase === 'uploading' || phase === 'compressing';
  const reduced = result !== null && result.blob.size < result.originalBytes;
  const savedPercent = result ? Math.round((1 - result.blob.size / result.originalBytes) * 100) : 0;
  const fitsManuscriptLimit = result !== null && result.blob.size <= MANUSCRIPT_LIMIT_MB * MB;

  return (
    <div className="compress-pdf-page">
      <p className="compress-pdf-page__intro">
        Large scanned papers are often over the {MANUSCRIPT_LIMIT_MB} MB manuscript limit. Compress the PDF here (up to{' '}
        {COMPRESS_PDF_MAX_MB} MB), download the smaller copy, then upload it on Receiving Manuscript. Scanned page
        images are reduced to about 200 DPI; typed text is left untouched.
      </p>

      <div className="compress-pdf-page__panel">
        <label className="login-form__field">
          <span>PDF to compress</span>
          <input
            ref={fileInputRef}
            type="file"
            accept="application/pdf"
            disabled={busy}
            onChange={(e) => chooseFile(e.target.files?.[0] ?? null)}
          />
        </label>

        {file && !tooLarge && (
          <p className="compress-pdf-page__file">
            {file.name} — {formatMb(file.size)}
            {file.size <= MANUSCRIPT_LIMIT_MB * MB && (
              <span className="compress-pdf-page__note">
                {' '}
                (already under {MANUSCRIPT_LIMIT_MB} MB — it can be uploaded as it is)
              </span>
            )}
          </p>
        )}

        {error && <p className="login-form__error">{error}</p>}

        <div className="compress-pdf-page__actions">
          <button type="button" className="login-form__submit" onClick={handleCompress} disabled={!file || tooLarge || busy}>
            {phase === 'uploading'
              ? `Uploading… ${uploadPercent}%`
              : phase === 'compressing'
                ? 'Compressing…'
                : 'Compress'}
          </button>
          {phase === 'compressing' && (
            <span className="compress-pdf-page__note">Large scans can take up to a minute.</span>
          )}
        </div>
      </div>

      {result && downloadUrl && (
        <div className="compress-pdf-page__panel compress-pdf-page__result">
          <dl className="compress-pdf-page__sizes">
            <div>
              <dt>Original</dt>
              <dd>{formatMb(result.originalBytes)}</dd>
            </div>
            <div>
              <dt>Compressed</dt>
              <dd>
                {formatMb(result.blob.size)}
                {reduced && <span className="compress-pdf-page__saved"> (−{savedPercent}%)</span>}
              </dd>
            </div>
          </dl>

          {!reduced ? (
            <p className="compress-pdf-page__status compress-pdf-page__status--neutral">
              This PDF couldn't be made smaller — its images are already compact. The download is the original file.
            </p>
          ) : fitsManuscriptLimit ? (
            <p className="compress-pdf-page__status compress-pdf-page__status--ok">
              Under the {MANUSCRIPT_LIMIT_MB} MB limit — ready to upload on Receiving Manuscript.
            </p>
          ) : (
            <p className="compress-pdf-page__status compress-pdf-page__status--warn">
              Still over the {MANUSCRIPT_LIMIT_MB} MB manuscript limit. Try splitting the PDF into parts.
            </p>
          )}

          <a className="login-form__submit compress-pdf-page__download" href={downloadUrl} download={result.fileName}>
            Download {result.fileName}
          </a>
        </div>
      )}
    </div>
  );
}
