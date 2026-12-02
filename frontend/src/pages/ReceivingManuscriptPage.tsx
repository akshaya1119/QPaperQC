import axios from 'axios';
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { listPrograms } from '../api/programs';
import { listSubjects } from '../api/subjects';
import {
  submitManuscriptProcessing,
  type ManuscriptProcessingTransaction,
  type PaperLanguage,
} from '../api/manuscriptProcessing';
import SearchableSelect, { type SearchableSelectOption } from '../components/SearchableSelect';
import './ReceivingManuscriptPage.css';

const TODAY = new Date().toISOString().slice(0, 10);

const LANGUAGE_OPTIONS: { value: PaperLanguage; label: string }[] = [
  { value: 'ENGLISH', label: 'English only' },
  { value: 'HINDI', label: 'Hindi only' },
  { value: 'MARATHI', label: 'Marathi only' },
  { value: 'GUJARATI', label: 'Gujarati only' },
  // Also the choice for mixed papers (translated pairs + single-language sections such as
  // Sanskrit or Urdu) — all mixed-layout handling switches on from this value.
  { value: 'BILINGUAL', label: 'Bilingual / mixed languages' },
];

/**
 * Step 1 of 4 (Receiving Manuscript) — persists the manuscript and its metadata only. No PDF
 * extraction happens here; that now waits for step 3 (Digital Typing) to explicitly claim it off
 * the priority-ordered queue that step 2 (Defining Priority) maintains.
 */
/** Must match spring.servlet.multipart.max-file-size on the backend. */
const MAX_UPLOAD_MB = 40;
const MAX_UPLOAD_BYTES = MAX_UPLOAD_MB * 1024 * 1024;

function maxFileSizeMessage(file: File): string {
  return `Maximum File Size Exceeded — this file is ${(file.size / (1024 * 1024)).toFixed(1)} MB; the limit is ${MAX_UPLOAD_MB} MB.`;
}

export default function ReceivingManuscriptPage() {
  const [programOptions, setProgramOptions] = useState<SearchableSelectOption[]>([]);
  const [subjectOptions, setSubjectOptions] = useState<SearchableSelectOption[]>([]);

  const [programId, setProgramId] = useState('');
  const [subjectId, setSubjectId] = useState('');
  const [code, setCode] = useState('');
  const [processingDate, setProcessingDate] = useState(TODAY);
  const [language, setLanguage] = useState<PaperLanguage>('ENGLISH');
  const [imageCaptureEnabled, setImageCaptureEnabled] = useState(false);
  const [sectionedPaper, setSectionedPaper] = useState(false);
  const [field1, setField1] = useState('');
  const [field2, setField2] = useState('');
  const [field3, setField3] = useState('');
  const [field4, setField4] = useState('');
  const [field5, setField5] = useState('');
  const [file, setFile] = useState<File | null>(null);

  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [received, setReceived] = useState<ManuscriptProcessingTransaction | null>(null);

  const fileInputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    listPrograms().then((programs) =>
      setProgramOptions(
        [...programs]
          .map((p) => ({ value: p.programId, label: `${p.programCode} — ${p.programName}` }))
          .sort((a, b) => a.label.localeCompare(b.label)),
      ),
    );
    listSubjects().then((subjects) =>
      setSubjectOptions(
        [...subjects]
          .map((s) => ({ value: s.subjectId, label: s.subjectName }))
          .sort((a, b) => a.label.localeCompare(b.label)),
      ),
    );
  }, []);

  const resetForm = () => {
    setProgramId('');
    setSubjectId('');
    setCode('');
    setProcessingDate(TODAY);
    setLanguage('ENGLISH');
    setImageCaptureEnabled(false);
    setSectionedPaper(false);
    setField1('');
    setField2('');
    setField3('');
    setField4('');
    setField5('');
    setFile(null);
    setError(null);
    setReceived(null);
    if (fileInputRef.current) fileInputRef.current.value = '';
  };

  // Checked as soon as a file is picked, so an oversized manuscript is never uploaded at all.
  const handleFileChosen = (chosen: File | null) => {
    setFile(chosen);
    setError(chosen && chosen.size > MAX_UPLOAD_BYTES ? maxFileSizeMessage(chosen) : null);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);

    if (!file) {
      setError('Select a PDF or image file to receive');
      return;
    }
    if (file.size > MAX_UPLOAD_BYTES) {
      setError(maxFileSizeMessage(file));
      return;
    }

    setSubmitting(true);
    const formData = new FormData();
    formData.append('programId', programId);
    formData.append('subjectId', subjectId);
    formData.append('code', code);
    formData.append('processingDate', processingDate);
    formData.append('language', language);
    formData.append('imageCaptureEnabled', String(imageCaptureEnabled));
    formData.append('sectionedPaper', String(sectionedPaper));
    if (field1) formData.append('field1', field1);
    if (field2) formData.append('field2', field2);
    if (field3) formData.append('field3', field3);
    if (field4) formData.append('field4', field4);
    if (field5) formData.append('field5', field5);
    formData.append('file', file);

    try {
      const created = await submitManuscriptProcessing(formData);
      setReceived(created);
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error
          ? err.response.data.error
          : axios.isAxiosError(err) && err.response?.status === 413
            ? maxFileSizeMessage(file)
            : 'Could not receive this manuscript';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  if (received) {
    return (
      <div className="receiving-manuscript-page">
        <div className="receiving-manuscript-page__result">
          <h2>Manuscript received</h2>
          <p className="receiving-manuscript-page__result-hint">
            It's now waiting in the priority queue — Defining Priority can rank it, and Digital
            Typing will pick it up from there. Nothing is extracted yet.
          </p>

          <div className="receiving-manuscript-page__transaction-id">{received.transactionId}</div>
          <dl className="receiving-manuscript-page__summary">
            <div>
              <dt>Program</dt>
              <dd>{received.programName ?? '—'}</dd>
            </div>
            <div>
              <dt>Subject</dt>
              <dd>{received.subjectName}</dd>
            </div>
            <div>
              <dt>Code</dt>
              <dd>{received.code}</dd>
            </div>
            <div>
              <dt>Processing date</dt>
              <dd>{received.processingDate}</dd>
            </div>
            <div>
              <dt>File</dt>
              <dd>{received.originalFileName}</dd>
            </div>
            <div>
              <dt>Images for Questions</dt>
              <dd>{received.imageCaptureEnabled ? 'Images exist for Questions' : 'No Images'}</dd>
            </div>
            <div>
              <dt>Paper Layout</dt>
              <dd>{received.sectionedPaper ? 'Sectioned' : 'Normal'}</dd>
            </div>
            <div>
              <dt>Status</dt>
              <dd>Pending processing</dd>
            </div>
          </dl>

          <button type="button" className="login-form__submit" onClick={resetForm}>
            Receive another manuscript
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="receiving-manuscript-page">
      <form className="receiving-manuscript-page__form" onSubmit={handleSubmit}>
        <div className="receiving-manuscript-page__grid">
          <label className="login-form__field">
            <span>Program</span>
            <SearchableSelect
              options={programOptions}
              value={programId}
              onChange={setProgramId}
              placeholder="Search programs…"
              required
            />
          </label>

          <label className="login-form__field">
            <span>Subject</span>
            <SearchableSelect
              options={subjectOptions}
              value={subjectId}
              onChange={setSubjectId}
              placeholder="Search subjects…"
              required
            />
          </label>

          <label className="login-form__field">
            <span>Code</span>
            <input value={code} onChange={(e) => setCode(e.target.value)} required />
          </label>

          <label className="login-form__field">
            <span>Date of Processing</span>
            <input
              type="date"
              value={processingDate}
              onChange={(e) => setProcessingDate(e.target.value)}
              required
            />
          </label>

          <label className="login-form__field">
            <span>Paper Language</span>
            <select value={language} onChange={(e) => setLanguage(e.target.value as PaperLanguage)}>
              {LANGUAGE_OPTIONS.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
          </label>

          <label className="login-form__field">
            <span>Images for Questions</span>
            <select
              value={imageCaptureEnabled ? 'YES' : 'NO'}
              onChange={(e) => setImageCaptureEnabled(e.target.value === 'YES')}
            >
              <option value="NO">No Images</option>
              <option value="YES">Images exist for Questions</option>
            </select>
          </label>

          <label className="login-form__field">
            <span>Paper Layout</span>
            <select value={sectionedPaper ? 'SECTIONED' : 'NORMAL'} onChange={(e) => setSectionedPaper(e.target.value === 'SECTIONED')}>
              <option value="NORMAL">Normal — numbered 1, 2, 3 … through the paper</option>
              <option value="SECTIONED">Sectioned — प्र.१ अ) / ब) … with own instructions</option>
            </select>
          </label>

          <label className="login-form__field">
            <span>Manuscript file (PDF or image)</span>
            <input
              ref={fileInputRef}
              type="file"
              accept="application/pdf,image/png,image/jpeg,image/tiff,image/gif,image/webp"
              onChange={(e) => handleFileChosen(e.target.files?.[0] ?? null)}
              required
            />
          </label>

          <label className="login-form__field">
            <span>Field 1</span>
            <input value={field1} onChange={(e) => setField1(e.target.value)} />
          </label>

          <label className="login-form__field">
            <span>Field 2</span>
            <input value={field2} onChange={(e) => setField2(e.target.value)} />
          </label>

          <label className="login-form__field">
            <span>Field 3</span>
            <input value={field3} onChange={(e) => setField3(e.target.value)} />
          </label>

          <label className="login-form__field">
            <span>Field 4</span>
            <input value={field4} onChange={(e) => setField4(e.target.value)} />
          </label>

          <label className="login-form__field">
            <span>Field 5</span>
            <input value={field5} onChange={(e) => setField5(e.target.value)} />
          </label>
        </div>

        {error && <p className="login-form__error">{error}</p>}

        <div className="group-form__actions receiving-manuscript-page__actions">
          <button type="submit" className="login-form__submit" disabled={submitting}>
            {submitting ? 'Receiving…' : 'Receive Manuscript'}
          </button>
          <button type="button" className="login-form__toggle-password" onClick={resetForm}>
            Reset
          </button>
        </div>
      </form>
    </div>
  );
}
