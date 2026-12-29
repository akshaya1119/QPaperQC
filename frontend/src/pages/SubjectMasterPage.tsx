import axios from 'axios';
import { useEffect, useMemo, useState, type FormEvent } from 'react';
import {
  createSubject,
  listSubjects,
  updateSubject,
  type SubjectMaster,
} from '../api/subjects';
import { useAuth } from '../auth/AuthContext';
import { SearchIcon } from '../components/icons';
import Pager from '../components/Pager';
import VersionHistoryModal from '../components/VersionHistoryModal';
import { useEntityVersions } from '../hooks/useEntityVersions';
import { relativeTime } from '../utils/relativeTime';
import './GroupMasterPage.css';

/** Subject catalog backing the Receiving Manuscript dropdown — Administrator-managed,
 * never deleted, only versioned. */
export default function SubjectMasterPage() {
  const { user } = useAuth();
  const canEdit = user?.role === 'ADMINISTRATOR';

  const [subjects, setSubjects] = useState<SubjectMaster[]>([]);
  const [editing, setEditing] = useState<SubjectMaster | null>(null);
  const [historySubject, setHistorySubject] = useState<SubjectMaster | null>(null);

  const [subjectName, setSubjectName] = useState('');

  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [filterText, setFilterText] = useState('');
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(10);

  const { versions, refresh: refreshVersions } = useEntityVersions('Subject', canEdit);

  const load = async () => {
    setSubjects((await listSubjects()).sort((a, b) => a.subjectName.localeCompare(b.subjectName)));
  };

  useEffect(() => {
    load();
  }, []);

  const resetForm = () => {
    setEditing(null);
    setSubjectName('');
    setError(null);
  };

  const startEdit = (subject: SubjectMaster) => {
    setEditing(subject);
    setSubjectName(subject.subjectName);
    setError(null);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);

    setSubmitting(true);
    try {
      const request = { subjectName };
      if (editing) {
        await updateSubject(editing.subjectId, request);
      } else {
        await createSubject(request);
      }
      resetForm();
      await load();
      refreshVersions();
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not save the subject';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  const editingVersion = editing ? versions[editing.subjectId] : undefined;

  const filteredRows = useMemo(() => {
    const query = filterText.trim().toLowerCase();
    if (!query) return subjects;
    return subjects.filter((s) => s.subjectName.toLowerCase().includes(query));
  }, [subjects, filterText]);

  const totalPages = Math.ceil(filteredRows.length / pageSize);
  const safePage = totalPages === 0 ? 0 : Math.min(page, totalPages - 1);
  const pagedRows = useMemo(
    () => filteredRows.slice(safePage * pageSize, safePage * pageSize + pageSize),
    [filteredRows, safePage, pageSize],
  );

  const handleFilterChange = (value: string) => {
    setFilterText(value);
    setPage(0);
  };

  const handlePageSizeChange = (size: number) => {
    setPageSize(size);
    setPage(0);
  };

  const isFiltered = filterText.trim() !== '';

  return (
    <div className="group-master-page">
      {canEdit && (
        <div className="group-master-page__row">
          <form className="group-form" onSubmit={handleSubmit}>
            <div className="group-form__header">
              <h2>{editing ? 'Edit Subject' : 'New Subject'}</h2>
              {editingVersion && (
                <span className="group-form__version-badge">
                  v{editingVersion.version} · edited {relativeTime(editingVersion.lastChangedAt)}
                </span>
              )}
            </div>

            <label className="login-form__field">
              <span>Name</span>
              <input value={subjectName} onChange={(e) => setSubjectName(e.target.value)} required />
            </label>

            {error && <p className="login-form__error">{error}</p>}

            <div className="group-form__actions">
              <button type="submit" className="login-form__submit" disabled={submitting}>
                {submitting ? 'Saving…' : editing ? 'Update Subject' : 'Create Subject'}
              </button>
              <button type="button" className="login-form__toggle-password" onClick={resetForm}>
                Reset
              </button>
            </div>

            {editing && editingVersion && editingVersion.history.length > 1 && (
              <button type="button" className="group-form__history-link" onClick={() => setHistorySubject(editing)}>
                View version history →
              </button>
            )}
          </form>

          <div className="group-search-results">
            <div className="group-search-results__header">
              <h2>{isFiltered ? 'Search results' : 'Subjects'}</h2>
              <span className="group-search-results__count">
                {isFiltered
                  ? `${filteredRows.length} match${filteredRows.length === 1 ? '' : 'es'}`
                  : `${subjects.length} subject${subjects.length === 1 ? '' : 's'} · never deleted, only versioned`}
              </span>
            </div>
            <div className="group-search-results__toolbar">
              <div className="group-search-results__filter-wrap">
                <SearchIcon className="group-search-results__filter-icon" />
                <input
                  type="search"
                  className="group-search-results__filter"
                  placeholder="Search…"
                  value={filterText}
                  onChange={(e) => handleFilterChange(e.target.value)}
                  aria-label="Filter subjects"
                />
              </div>
              {filterText && (
                <button
                  type="button"
                  className="login-form__toggle-password"
                  onClick={() => handleFilterChange('')}
                >
                  Clear
                </button>
              )}
            </div>
            {filteredRows.length === 0 ? (
              <p className="group-search-results__empty">
                {isFiltered ? 'No matching subjects found.' : 'No subjects defined yet.'}
              </p>
            ) : (
              <>
                <table className="group-table group-table--centered">
                  <thead>
                    <tr>
                      <th>SN.</th>
                      <th>Name</th>
                      {canEdit && <th>Version</th>}
                      <th>Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {pagedRows.map((subject, index) => (
                      <tr
                        key={subject.subjectId}
                        className="group-table__row--clickable"
                        onClick={() => startEdit(subject)}
                      >
                        <td>{safePage * pageSize + index + 1}</td>
                        <td>{subject.subjectName}</td>
                        {canEdit && (
                          <td>
                            {versions[subject.subjectId] && (
                              <span className="version-pill">v{versions[subject.subjectId].version}</span>
                            )}
                          </td>
                        )}
                        <td>
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              startEdit(subject);
                            }}
                          >
                            Edit
                          </button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
                <Pager
                  page={safePage}
                  pageSize={pageSize}
                  pageSizes={[10, 25, 50, 100]}
                  totalElements={filteredRows.length}
                  totalPages={totalPages}
                  shown={pagedRows.length}
                  onPageChange={setPage}
                  onPageSizeChange={handlePageSizeChange}
                />
              </>
            )}
          </div>
        </div>
      )}

      {!canEdit && (
        <div className="group-search-results">
          <div className="group-search-results__header">
            <h2>{isFiltered ? 'Search results' : 'Subjects'}</h2>
            <span className="group-search-results__count">
              {isFiltered
                ? `${filteredRows.length} match${filteredRows.length === 1 ? '' : 'es'}`
                : `${subjects.length} subjects`}
            </span>
          </div>
          <div className="group-search-results__toolbar">
            <div className="group-search-results__filter-wrap">
              <SearchIcon className="group-search-results__filter-icon" />
              <input
                type="search"
                className="group-search-results__filter"
                placeholder="Search…"
                value={filterText}
                onChange={(e) => handleFilterChange(e.target.value)}
                aria-label="Filter subjects"
              />
            </div>
            {filterText && (
              <button
                type="button"
                className="login-form__toggle-password"
                onClick={() => handleFilterChange('')}
              >
                Clear
              </button>
            )}
          </div>
          {filteredRows.length === 0 ? (
            <p className="group-search-results__empty">
              {isFiltered ? 'No matching subjects found.' : 'No subjects defined yet.'}
            </p>
          ) : (
            <>
              <table className="group-table group-table--centered">
                <thead>
                  <tr>
                    <th>SN.</th>
                    <th>Name</th>
                  </tr>
                </thead>
                <tbody>
                  {pagedRows.map((subject, index) => (
                    <tr key={subject.subjectId}>
                      <td>{safePage * pageSize + index + 1}</td>
                      <td>{subject.subjectName}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              <Pager
                page={safePage}
                pageSize={pageSize}
                pageSizes={[10, 25, 50, 100]}
                totalElements={filteredRows.length}
                totalPages={totalPages}
                shown={pagedRows.length}
                onPageChange={setPage}
                onPageSizeChange={handlePageSizeChange}
              />
            </>
          )}
        </div>
      )}

      {historySubject && versions[historySubject.subjectId] && (
        <VersionHistoryModal
          title={`Version history — ${historySubject.subjectName}`}
          history={versions[historySubject.subjectId].history}
          onClose={() => setHistorySubject(null)}
        />
      )}
    </div>
  );
}
