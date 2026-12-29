import axios from 'axios';
import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { useAuth } from '../auth/AuthContext';
import { createExamTypeName, listExamTypeNames, updateExamTypeName, type ExamTypeName } from '../api/examTypeNames';
import { SearchIcon } from '../components/icons';
import Pager from '../components/Pager';
import VersionHistoryModal from '../components/VersionHistoryModal';
import { useEntityVersions } from '../hooks/useEntityVersions';
import { relativeTime } from '../utils/relativeTime';
import './GroupMasterPage.css';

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
  const [filterText, setFilterText] = useState('');
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(10);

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

  const filteredRows = useMemo(() => {
    const query = filterText.trim().toLowerCase();
    if (!query) return listRows;
    return listRows.filter((item) => item.name.toLowerCase().includes(query));
  }, [listRows, filterText]);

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

  const isFiltered = searchResults !== null || filterText.trim() !== '';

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
              <h2>{isFiltered ? 'Search results' : 'Exam Type Names'}</h2>
              <span className="group-search-results__count">
                {isFiltered
                  ? `${filteredRows.length} match${filteredRows.length === 1 ? '' : 'es'}`
                  : `${examTypeNames.length} exam type names · never deleted, only versioned`}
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
                  aria-label="Filter exam type names"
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
              <p className="group-search-results__empty">No matching exam type names found.</p>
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
                    {pagedRows.map((item, index) => (
                      <tr
                        key={item.examTypeNameId}
                        className="group-table__row--clickable"
                        onClick={() => selectSearchResult(item)}
                      >
                        <td>{safePage * pageSize + index + 1}</td>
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
            <h2>{isFiltered ? 'Search results' : 'Exam Type Names'}</h2>
            <span className="group-search-results__count">
              {isFiltered
                ? `${filteredRows.length} match${filteredRows.length === 1 ? '' : 'es'}`
                : `${examTypeNames.length} exam type names`}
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
                aria-label="Filter exam type names"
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
            <p className="group-search-results__empty">No matching exam type names found.</p>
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
                  {pagedRows.map((item, index) => (
                    <tr key={item.examTypeNameId}>
                      <td>{safePage * pageSize + index + 1}</td>
                      <td>{item.name}</td>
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
