import axios from 'axios';
import { useEffect, useState, type FormEvent } from 'react';
import { useAuth } from '../auth/AuthContext';
import { createSession, listSessions, updateSession, type SessionMaster } from '../api/sessions';
import { SearchIcon } from '../components/icons';
import VersionHistoryModal from '../components/VersionHistoryModal';
import { useEntityVersions } from '../hooks/useEntityVersions';
import { relativeTime } from '../utils/relativeTime';

export default function SessionMasterPage() {
  const { user } = useAuth();
  const canEdit = user?.role === 'ADMINISTRATOR';

  const [sessions, setSessions] = useState<SessionMaster[]>([]);
  const [editingSession, setEditingSession] = useState<SessionMaster | null>(null);
  const [searchResults, setSearchResults] = useState<SessionMaster[] | null>(null);
  const [historySession, setHistorySession] = useState<SessionMaster | null>(null);

  const [sessionName, setSessionName] = useState('');
  const [startDate, setStartDate] = useState('');
  const [endDate, setEndDate] = useState('');

  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const { versions, refresh: refreshVersions } = useEntityVersions('Session', canEdit);

  const loadSessions = async () => {
    setSessions(await listSessions());
  };

  useEffect(() => {
    loadSessions();
  }, []);

  const resetForm = () => {
    setEditingSession(null);
    setSessionName('');
    setStartDate('');
    setEndDate('');
    setError(null);
    setSearchResults(null);
  };

  const startEdit = (session: SessionMaster) => {
    setEditingSession(session);
    setSessionName(session.sessionName);
    setStartDate(session.startDate);
    setEndDate(session.endDate);
    setError(null);
  };

  const searchByName = () => {
    const query = sessionName.trim().toLowerCase();
    if (!query) {
      setSearchResults([]);
      return;
    }
    setSearchResults(sessions.filter((session) => session.sessionName.toLowerCase().includes(query)));
  };

  const selectSearchResult = (session: SessionMaster) => {
    startEdit(session);
    setSearchResults(null);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSubmitting(true);

    try {
      if (editingSession) {
        await updateSession(editingSession.sessionId, { sessionName, startDate, endDate });
      } else {
        await createSession({ sessionName, startDate, endDate });
      }
      resetForm();
      await loadSessions();
      refreshVersions();
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not save session';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  const editingVersion = editingSession ? versions[editingSession.sessionId] : undefined;
  const listRows = searchResults ?? sessions;

  return (
    <div className="group-master-page">
      {canEdit && (
        <div className="group-master-page__row">
          <form className="group-form" onSubmit={handleSubmit}>
            <div className="group-form__header">
              <h2>{editingSession ? 'Edit Session' : 'New Session'}</h2>
              {editingVersion && (
                <span className="group-form__version-badge">
                  v{editingVersion.version} · edited {relativeTime(editingVersion.lastChangedAt)}
                </span>
              )}
            </div>

            <label className="login-form__field">
              <span>Session Name</span>
              <div className="group-form__search-field">
                <input value={sessionName} onChange={(e) => setSessionName(e.target.value)} required />
                <button
                  type="button"
                  className="group-form__search-button"
                  onClick={searchByName}
                  aria-label="Search by session name"
                >
                  <SearchIcon className="group-form__search-icon" />
                </button>
              </div>
            </label>

            <label className="login-form__field">
              <span>Start Date</span>
              <input type="date" value={startDate} onChange={(e) => setStartDate(e.target.value)} required />
            </label>

            <label className="login-form__field">
              <span>End Date</span>
              <input type="date" value={endDate} onChange={(e) => setEndDate(e.target.value)} required />
            </label>

            {error && <p className="login-form__error">{error}</p>}

            <div className="group-form__actions">
              <button type="submit" className="login-form__submit" disabled={submitting}>
                {submitting ? 'Saving…' : editingSession ? 'Update Session' : 'Create Session'}
              </button>
              <button type="button" className="login-form__toggle-password" onClick={resetForm}>
                Reset
              </button>
            </div>

            {editingSession && editingVersion && editingVersion.history.length > 1 && (
              <button
                type="button"
                className="group-form__history-link"
                onClick={() => setHistorySession(editingSession)}
              >
                View version history →
              </button>
            )}
          </form>

          <div className="group-search-results">
            <div className="group-search-results__header">
              <h2>{searchResults !== null ? 'Search results' : 'Sessions'}</h2>
              <span className="group-search-results__count">
                {searchResults !== null
                  ? `${searchResults.length} match${searchResults.length === 1 ? '' : 'es'}`
                  : `${sessions.length} sessions · never deleted, only versioned`}
              </span>
            </div>
            {listRows.length === 0 ? (
              <p className="group-search-results__empty">No matching sessions found.</p>
            ) : (
              <table className="group-table">
                <thead>
                  <tr>
                    <th>Name</th>
                    <th>Start Date</th>
                    <th>End Date</th>
                    {canEdit && <th>Version</th>}
                    <th></th>
                  </tr>
                </thead>
                <tbody>
                  {listRows.map((session) => (
                    <tr
                      key={session.sessionId}
                      className="group-table__row--clickable"
                      onClick={() => selectSearchResult(session)}
                    >
                      <td>{session.sessionName}</td>
                      <td className="dashboard-page__mono">{session.startDate}</td>
                      <td className="dashboard-page__mono">{session.endDate}</td>
                      {canEdit && (
                        <td>
                          {versions[session.sessionId] && (
                            <span className="version-pill">v{versions[session.sessionId].version}</span>
                          )}
                        </td>
                      )}
                      <td>
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            selectSearchResult(session);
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
            <h2>Sessions</h2>
            <span className="group-search-results__count">{sessions.length} sessions</span>
          </div>
          <table className="group-table">
            <thead>
              <tr>
                <th>Name</th>
                <th>Start Date</th>
                <th>End Date</th>
              </tr>
            </thead>
            <tbody>
              {sessions.map((session) => (
                <tr key={session.sessionId}>
                  <td>{session.sessionName}</td>
                  <td className="dashboard-page__mono">{session.startDate}</td>
                  <td className="dashboard-page__mono">{session.endDate}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {historySession && versions[historySession.sessionId] && (
        <VersionHistoryModal
          title={`Version history — ${historySession.sessionName}`}
          history={versions[historySession.sessionId].history}
          onClose={() => setHistorySession(null)}
        />
      )}
    </div>
  );
}
