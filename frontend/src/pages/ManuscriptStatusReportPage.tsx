import { useState, type FormEvent } from 'react';
import {
  getManuscriptStatusReport,
  type ManuscriptProcessingTransaction,
} from '../api/manuscriptProcessing';
import { useAuth } from '../auth/AuthContext';
import ManuscriptLogDetailModal from '../components/ManuscriptLogDetailModal';
import './ManuscriptStatusReportPage.css';

/**
 * Reports → "Manuscript Status" — search across every manuscript's status by name, received
 * date range, processed date range, and who processed it; select a result to view its extracted
 * questions on screen or download the Excel (reuses the same detail modal as Manuscript Log).
 */
export default function ManuscriptStatusReportPage() {
  const { user } = useAuth();
  const isOperator = user?.role === 'OPERATOR';

  const [fileName, setFileName] = useState('');
  const [receivedFromDate, setReceivedFromDate] = useState('');
  const [receivedToDate, setReceivedToDate] = useState('');
  const [processedBy, setProcessedBy] = useState('');
  const [processedFromDate, setProcessedFromDate] = useState('');
  const [processedToDate, setProcessedToDate] = useState('');

  const [results, setResults] = useState<ManuscriptProcessingTransaction[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [selected, setSelected] = useState<ManuscriptProcessingTransaction | null>(null);

  const handleSearch = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setLoading(true);

    try {
      const data = await getManuscriptStatusReport({
        fileName: fileName || undefined,
        receivedFromDate: receivedFromDate || undefined,
        receivedToDate: receivedToDate || undefined,
        processedBy: isOperator ? undefined : processedBy || undefined,
        processedFromDate: processedFromDate || undefined,
        processedToDate: processedToDate || undefined,
      });
      setResults(data);
    } catch {
      setError('Could not load the manuscript status report');
    } finally {
      setLoading(false);
    }
  };

  const handleReset = () => {
    setFileName('');
    setReceivedFromDate('');
    setReceivedToDate('');
    setProcessedBy('');
    setProcessedFromDate('');
    setProcessedToDate('');
    setResults(null);
    setError(null);
  };

  return (
    <div className="manuscript-status-report-page">
      <form className="manuscript-status-report-page__filters" onSubmit={handleSearch}>
        <label className="login-form__field">
          <span>Manuscript name</span>
          <input value={fileName} onChange={(e) => setFileName(e.target.value)} placeholder="Any file" />
        </label>

        <label className="login-form__field">
          <span>Received from</span>
          <input type="date" value={receivedFromDate} onChange={(e) => setReceivedFromDate(e.target.value)} />
        </label>

        <label className="login-form__field">
          <span>Received to</span>
          <input type="date" value={receivedToDate} onChange={(e) => setReceivedToDate(e.target.value)} />
        </label>

        <label className="login-form__field">
          <span>Processed from</span>
          <input type="date" value={processedFromDate} onChange={(e) => setProcessedFromDate(e.target.value)} />
        </label>

        <label className="login-form__field">
          <span>Processed to</span>
          <input type="date" value={processedToDate} onChange={(e) => setProcessedToDate(e.target.value)} />
        </label>

        {!isOperator && (
          <label className="login-form__field">
            <span>Processed by</span>
            <input value={processedBy} onChange={(e) => setProcessedBy(e.target.value)} placeholder="Any user" />
          </label>
        )}

        <div className="manuscript-status-report-page__actions">
          <button type="submit" className="login-form__submit" disabled={loading}>
            {loading ? 'Searching…' : 'Search'}
          </button>
          <button type="button" className="login-form__toggle-password" onClick={handleReset}>
            Reset
          </button>
        </div>
      </form>

      {error && <p className="login-form__error">{error}</p>}

      {results !== null && (
        <div className="manuscript-status-report-page__results">
          {results.length === 0 ? (
            <p className="group-search-results__empty">No matching manuscripts found.</p>
          ) : (
            <table className="group-table manuscript-status-report-page__table">
              <thead>
                <tr>
                  <th>Transaction ID</th>
                  <th>Manuscript Name</th>
                  <th>Code</th>
                  <th>Status</th>
                  <th>Received by</th>
                  <th>Received at</th>
                  <th>Processed by</th>
                  <th>Processed at</th>
                </tr>
              </thead>
              <tbody>
                {results.map((t) => (
                  <tr
                    key={t.transactionId}
                    className="group-table__row--clickable"
                    onClick={() => setSelected(t)}
                  >
                    <td className="dashboard-page__mono">{t.transactionId}</td>
                    <td>{t.originalFileName}</td>
                    <td>{t.code}</td>
                    <td>{t.status}</td>
                    <td>{t.uploadedBy}</td>
                    <td>{new Date(t.createdAt).toLocaleString()}</td>
                    <td>{t.processingStartedBy ?? '—'}</td>
                    <td>{t.processingStartedAt ? new Date(t.processingStartedAt).toLocaleString() : '—'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      )}

      {selected && <ManuscriptLogDetailModal transaction={selected} onClose={() => setSelected(null)} />}
    </div>
  );
}
