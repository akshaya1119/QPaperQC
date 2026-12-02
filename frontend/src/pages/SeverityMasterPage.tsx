import axios from 'axios';
import { useEffect, useState, type FormEvent } from 'react';
import {
  createSeverity,
  listSeverities,
  updateSeverity,
  type SeverityMaster,
} from '../api/severityMasters';
import { useAuth } from '../auth/AuthContext';
import VersionHistoryModal from '../components/VersionHistoryModal';
import { useEntityVersions } from '../hooks/useEntityVersions';
import { relativeTime } from '../utils/relativeTime';

/** Severity classification for Error Rule Master — every violation of a rule inherits its
 * severity from here, set once by an Administrator on the rule (Error QC plan). */
export default function SeverityMasterPage() {
  const { user } = useAuth();
  const canEdit = user?.role === 'ADMINISTRATOR';

  const [severities, setSeverities] = useState<SeverityMaster[]>([]);
  const [editing, setEditing] = useState<SeverityMaster | null>(null);
  const [historySeverity, setHistorySeverity] = useState<SeverityMaster | null>(null);

  const [severityName, setSeverityName] = useState('');
  const [rank, setRank] = useState('');

  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const { versions, refresh: refreshVersions } = useEntityVersions('Severity', canEdit);

  const load = async () => {
    setSeverities((await listSeverities()).sort((a, b) => a.rank - b.rank));
  };

  useEffect(() => {
    load();
  }, []);

  const resetForm = () => {
    setEditing(null);
    setSeverityName('');
    setRank('');
    setError(null);
  };

  const startEdit = (severity: SeverityMaster) => {
    setEditing(severity);
    setSeverityName(severity.severityName);
    setRank(String(severity.rank));
    setError(null);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);

    const parsedRank = Number(rank);
    if (!rank.trim() || Number.isNaN(parsedRank) || !Number.isInteger(parsedRank)) {
      setError('Rank must be a whole number');
      return;
    }

    setSubmitting(true);
    try {
      const request = { severityName, rank: parsedRank };
      if (editing) {
        await updateSeverity(editing.severityId, request);
      } else {
        await createSeverity(request);
      }
      resetForm();
      await load();
      refreshVersions();
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not save the severity';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  const editingVersion = editing ? versions[editing.severityId] : undefined;

  return (
    <div className="group-master-page">
      {canEdit && (
        <div className="group-master-page__row">
          <form className="group-form" onSubmit={handleSubmit}>
            <div className="group-form__header">
              <h2>{editing ? 'Edit Severity' : 'New Severity'}</h2>
              {editingVersion && (
                <span className="group-form__version-badge">
                  v{editingVersion.version} · edited {relativeTime(editingVersion.lastChangedAt)}
                </span>
              )}
            </div>

            <label className="login-form__field">
              <span>Name</span>
              <input value={severityName} onChange={(e) => setSeverityName(e.target.value)} required />
            </label>

            <label className="login-form__field">
              <span>Rank</span>
              <input type="number" value={rank} onChange={(e) => setRank(e.target.value)} required />
            </label>

            {error && <p className="login-form__error">{error}</p>}

            <div className="group-form__actions">
              <button type="submit" className="login-form__submit" disabled={submitting}>
                {submitting ? 'Saving…' : editing ? 'Update Severity' : 'Create Severity'}
              </button>
              <button type="button" className="login-form__toggle-password" onClick={resetForm}>
                Reset
              </button>
            </div>

            {editing && editingVersion && editingVersion.history.length > 1 && (
              <button type="button" className="group-form__history-link" onClick={() => setHistorySeverity(editing)}>
                View version history →
              </button>
            )}
          </form>

          <div className="group-search-results">
            <div className="group-search-results__header">
              <h2>Severities</h2>
              <span className="group-search-results__count">
                {severities.length} severit{severities.length === 1 ? 'y' : 'ies'} · never deleted, only versioned
              </span>
            </div>
            {severities.length === 0 ? (
              <p className="group-search-results__empty">No severities defined yet.</p>
            ) : (
              <table className="group-table">
                <thead>
                  <tr>
                    <th>Rank</th>
                    <th>Name</th>
                    {canEdit && <th>Version</th>}
                    <th></th>
                  </tr>
                </thead>
                <tbody>
                  {severities.map((severity) => (
                    <tr
                      key={severity.severityId}
                      className="group-table__row--clickable"
                      onClick={() => startEdit(severity)}
                    >
                      <td>{severity.rank}</td>
                      <td>{severity.severityName}</td>
                      {canEdit && (
                        <td>
                          {versions[severity.severityId] && (
                            <span className="version-pill">v{versions[severity.severityId].version}</span>
                          )}
                        </td>
                      )}
                      <td>
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            startEdit(severity);
                          }}
                        >
                          Edit
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        </div>
      )}

      {!canEdit && (
        <div className="group-search-results">
          <div className="group-search-results__header">
            <h2>Severities</h2>
            <span className="group-search-results__count">{severities.length} severities</span>
          </div>
          <table className="group-table">
            <thead>
              <tr>
                <th>Rank</th>
                <th>Name</th>
              </tr>
            </thead>
            <tbody>
              {severities.map((severity) => (
                <tr key={severity.severityId}>
                  <td>{severity.rank}</td>
                  <td>{severity.severityName}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {historySeverity && versions[historySeverity.severityId] && (
        <VersionHistoryModal
          title={`Version history — ${historySeverity.severityName}`}
          history={versions[historySeverity.severityId].history}
          onClose={() => setHistorySeverity(null)}
        />
      )}
    </div>
  );
}
