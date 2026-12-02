import axios from 'axios';
import { useEffect, useState, type FormEvent } from 'react';
import { useAuth } from '../auth/AuthContext';
import { createExamTypeName, listExamTypeNames, updateExamTypeName, type ExamTypeName } from '../api/examTypeNames';
import { SearchIcon } from '../components/icons';
import VersionHistoryModal from '../components/VersionHistoryModal';
import { useEntityVersions } from '../hooks/useEntityVersions';
import { relativeTime } from '../utils/relativeTime';

export default function ExamTypeNameMasterPage() {
  const { user } = useAuth();
  const canEdit = user?.role === 'ADMINISTRATOR';

  const [examTypeNames, setExamTypeNames] = useState<ExamTypeName[]>([]);
  const [editing, setEditing] = useState<ExamTypeName | null>(null);
  const [searchResults, setSearchResults] = useState<ExamTypeName[] | null>(null);
  const [historyItem, setHistoryItem] = useState<ExamTypeName | null>(null);

  const [name, setName] = useState('');

  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const { versions, refresh: refreshVersions } = useEntityVersions('Exam Type Name', canEdit);

  const loadExamTypeNames = async () => {
    setExamTypeNames(await listExamTypeNames());
  };

  useEffect(() => {
    loadExamTypeNames();
  }, []);

  const resetForm = () => {
    setEditing(null);
    setName('');
    setError(null);
    setSearchResults(null);
  };

  const startEdit = (item: ExamTypeName) => {
    setEditing(item);
    setName(item.name);
    setError(null);
  };

  const searchByName = () => {
    const query = name.trim().toLowerCase();
    if (!query) {
      setSearchResults([]);
      return;
    }
    setSearchResults(examTypeNames.filter((item) => item.name.toLowerCase().includes(query)));
  };

  const selectSearchResult = (item: ExamTypeName) => {
    startEdit(item);
    setSearchResults(null);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSubmitting(true);

    try {
      if (editing) {
        await updateExamTypeName(editing.examTypeNameId, { name });
      } else {
        await createExamTypeName({ name });
      }
      resetForm();
      await loadExamTypeNames();
      refreshVersions();
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not save exam type name';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  const editingVersion = editing ? versions[editing.examTypeNameId] : undefined;
  const listRows = searchResults ?? examTypeNames;

  return (
    <div className="group-master-page">
      {canEdit && (
        <div className="group-master-page__row">
          <form className="group-form" onSubmit={handleSubmit}>
            <div className="group-form__header">
              <h2>{editing ? 'Edit Exam Type Name' : 'New Exam Type Name'}</h2>
              {editingVersion && (
                <span className="group-form__version-badge">
                  v{editingVersion.version} · edited {relativeTime(editingVersion.lastChangedAt)}
                </span>
              )}
            </div>

            <label className="login-form__field">
              <span>Name</span>
              <div className="group-form__search-field">
                <input value={name} onChange={(e) => setName(e.target.value)} required />
                <button
                  type="button"
                  className="group-form__search-button"
                  onClick={searchByName}
                  aria-label="Search by name"
                >
                  <SearchIcon className="group-form__search-icon" />
                </button>
              </div>
            </label>

            {error && <p className="login-form__error">{error}</p>}

            <div className="group-form__actions">
              <button type="submit" className="login-form__submit" disabled={submitting}>
                {submitting ? 'Saving…' : editing ? 'Update' : 'Create'}
              </button>
              <button type="button" className="login-form__toggle-password" onClick={resetForm}>
                Reset
              </button>
            </div>

            {editing && editingVersion && editingVersion.history.length > 1 && (
              <button type="button" className="group-form__history-link" onClick={() => setHistoryItem(editing)}>
                View version history →
              </button>
            )}
          </form>

          <div className="group-search-results">
            <div className="group-search-results__header">
              <h2>{searchResults !== null ? 'Search results' : 'Exam Type Names'}</h2>
              <span className="group-search-results__count">
                {searchResults !== null
                  ? `${searchResults.length} match${searchResults.length === 1 ? '' : 'es'}`
                  : `${examTypeNames.length} exam type names · never deleted, only versioned`}
              </span>
            </div>
            {listRows.length === 0 ? (
              <p className="group-search-results__empty">No matching exam type names found.</p>
            ) : (
              <table className="group-table">
                <thead>
                  <tr>
                    <th>Name</th>
                    {canEdit && <th>Version</th>}
                    <th></th>
                  </tr>
                </thead>
                <tbody>
                  {listRows.map((item) => (
                    <tr
                      key={item.examTypeNameId}
                      className="group-table__row--clickable"
                      onClick={() => selectSearchResult(item)}
                    >
                      <td>{item.name}</td>
                      {canEdit && (
                        <td>
                          {versions[item.examTypeNameId] && (
                            <span className="version-pill">v{versions[item.examTypeNameId].version}</span>
                          )}
                        </td>
                      )}
                      <td>
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            selectSearchResult(item);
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
            <h2>Exam Type Names</h2>
            <span className="group-search-results__count">{examTypeNames.length} exam type names</span>
          </div>
          <table className="group-table">
            <thead>
              <tr>
                <th>Name</th>
              </tr>
            </thead>
            <tbody>
              {examTypeNames.map((item) => (
                <tr key={item.examTypeNameId}>
                  <td>{item.name}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {historyItem && versions[historyItem.examTypeNameId] && (
        <VersionHistoryModal
          title={`Version history — ${historyItem.name}`}
          history={versions[historyItem.examTypeNameId].history}
          onClose={() => setHistoryItem(null)}
        />
      )}
    </div>
  );
}
