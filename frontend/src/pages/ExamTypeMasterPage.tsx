import axios from 'axios';
import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { useAuth } from '../auth/AuthContext';
import { createExamType, listExamTypes, updateExamType, type ExamType } from '../api/examTypes';
import { listExamTypeNames } from '../api/examTypeNames';
import { SearchIcon } from '../components/icons';
import Pager from '../components/Pager';
import VersionHistoryModal from '../components/VersionHistoryModal';
import { useEntityVersions } from '../hooks/useEntityVersions';
import { relativeTime } from '../utils/relativeTime';
import './GroupMasterPage.css';

export default function ExamTypeMasterPage() {
  const { user } = useAuth();
  const canEdit = user?.role === 'ADMINISTRATOR';

  const [examTypes, setExamTypes] = useState<ExamType[]>([]);
  const [examTypeNameOptions, setExamTypeNameOptions] = useState<string[]>([]);
  const [editingExamType, setEditingExamType] = useState<ExamType | null>(null);
  const [searchResults, setSearchResults] = useState<ExamType[] | null>(null);
  const [historyExamType, setHistoryExamType] = useState<ExamType | null>(null);

  const [examTypeName, setExamTypeName] = useState('');
  const [durationMinutes, setDurationMinutes] = useState('');
  const [markingScheme, setMarkingScheme] = useState('');
  const [negativeMarking, setNegativeMarking] = useState(false);

  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [filterText, setFilterText] = useState('');
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(10);

  const { versions, refresh: refreshVersions } = useEntityVersions('Examination Type', canEdit);

  const loadExamTypes = async () => {
    setExamTypes(await listExamTypes());
  };

  useEffect(() => {
    loadExamTypes();
    listExamTypeNames().then((names) => setExamTypeNameOptions(names.map((n) => n.name)));
  }, []);

  // Keeps a name typed/stored before the Exam Type Name Master existed (or since removed
  // from the option list) selectable in the dropdown instead of silently disappearing.
  const dropdownOptions =
    examTypeName && !examTypeNameOptions.includes(examTypeName)
      ? [...examTypeNameOptions, examTypeName]
      : examTypeNameOptions;

  const resetForm = () => {
    setEditingExamType(null);
    setExamTypeName('');
    setDurationMinutes('');
    setMarkingScheme('');
    setNegativeMarking(false);
    setError(null);
    setSearchResults(null);
  };

  const startEdit = (examType: ExamType) => {
    setEditingExamType(examType);
    setExamTypeName(examType.examTypeName);
    setDurationMinutes(String(examType.durationMinutes));
    setMarkingScheme(examType.markingScheme);
    setNegativeMarking(examType.negativeMarking === 'Y');
    setError(null);
  };

  const searchByName = () => {
    const query = examTypeName.trim().toLowerCase();
    if (!query) {
      setSearchResults([]);
      return;
    }
    setSearchResults(examTypes.filter((examType) => examType.examTypeName.toLowerCase().includes(query)));
  };

  const selectSearchResult = (examType: ExamType) => {
    startEdit(examType);
    setSearchResults(null);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSubmitting(true);

    const request = {
      examTypeName,
      durationMinutes: Number(durationMinutes),
      markingScheme,
      negativeMarking: (negativeMarking ? 'Y' : 'N') as 'Y' | 'N',
    };

    try {
      if (editingExamType) {
        await updateExamType(editingExamType.examTypeId, request);
      } else {
        await createExamType(request);
      }
      resetForm();
      await loadExamTypes();
      refreshVersions();
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not save exam type';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  const editingVersion = editingExamType ? versions[editingExamType.examTypeId] : undefined;
  const listRows = searchResults ?? examTypes;

  const filteredRows = useMemo(() => {
    const query = filterText.trim().toLowerCase();
    if (!query) return listRows;
    return listRows.filter((examType) => {
      const negativeText = examType.negativeMarking === 'Y' ? 'yes' : 'no';
      return (
        examType.examTypeName.toLowerCase().includes(query) ||
        `${examType.durationMinutes} min`.includes(query) ||
        examType.markingScheme.toLowerCase().includes(query) ||
        negativeText.includes(query)
      );
    });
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
              <h2>{editingExamType ? 'Edit Exam Type' : 'New Exam Type'}</h2>
              {editingVersion && (
                <span className="group-form__version-badge">
                  v{editingVersion.version} · edited {relativeTime(editingVersion.lastChangedAt)}
                </span>
              )}
            </div>

            <label className="login-form__field">
              <span>Exam Type Name</span>
              <div className="group-form__search-field">
                <select value={examTypeName} onChange={(e) => setExamTypeName(e.target.value)} required>
                  <option value="" disabled>
                    Select an exam type name…
                  </option>
                  {dropdownOptions.map((option) => (
                    <option key={option} value={option}>
                      {option}
                    </option>
                  ))}
                </select>
                <button
                  type="button"
                  className="group-form__search-button"
                  onClick={searchByName}
                  aria-label="Search by exam type name"
                >
                  <SearchIcon className="group-form__search-icon" />
                </button>
              </div>
            </label>

            <label className="login-form__field">
              <span>Duration (Minutes)</span>
              <input
                type="number"
                min={1}
                value={durationMinutes}
                onChange={(e) => setDurationMinutes(e.target.value)}
                required
              />
            </label>

            <label className="login-form__field">
              <span>Marking Scheme</span>
              <input value={markingScheme} onChange={(e) => setMarkingScheme(e.target.value)} required />
            </label>

            <label className="login-form__field login-form__field--checkbox">
              <input
                type="checkbox"
                checked={negativeMarking}
                onChange={(e) => setNegativeMarking(e.target.checked)}
              />
              <span>Negative Marking</span>
            </label>

            {error && <p className="login-form__error">{error}</p>}

            <div className="group-form__actions">
              <button type="submit" className="login-form__submit" disabled={submitting}>
                {submitting ? 'Saving…' : editingExamType ? 'Update Exam Type' : 'Create Exam Type'}
              </button>
              <button type="button" className="login-form__toggle-password" onClick={resetForm}>
                Reset
              </button>
            </div>

            {editingExamType && editingVersion && editingVersion.history.length > 1 && (
              <button
                type="button"
                className="group-form__history-link"
                onClick={() => setHistoryExamType(editingExamType)}
              >
                View version history →
              </button>
            )}
          </form>

          <div className="group-search-results">
            <div className="group-search-results__header">
              <h2>{isFiltered ? 'Search results' : 'Exam Types'}</h2>
              <span className="group-search-results__count">
                {isFiltered
                  ? `${filteredRows.length} match${filteredRows.length === 1 ? '' : 'es'}`
                  : `${examTypes.length} exam types · never deleted, only versioned`}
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
                  aria-label="Filter exam types"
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
              <p className="group-search-results__empty">No matching exam types found.</p>
            ) : (
              <>
                <table className="group-table group-table--centered">
                  <thead>
                    <tr>
                      <th>SN.</th>
                      <th>Name</th>
                      <th>Duration</th>
                      <th>Marking Scheme</th>
                      <th>Negative Marking</th>
                      {canEdit && <th>Version</th>}
                      <th>Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {pagedRows.map((examType, index) => (
                      <tr
                        key={examType.examTypeId}
                        className="group-table__row--clickable"
                        onClick={() => selectSearchResult(examType)}
                      >
                        <td>{safePage * pageSize + index + 1}</td>
                        <td>{examType.examTypeName}</td>
                        <td className="dashboard-page__mono">{examType.durationMinutes} min</td>
                        <td>{examType.markingScheme}</td>
                        <td>{examType.negativeMarking === 'Y' ? 'Yes' : 'No'}</td>
                        {canEdit && (
                          <td>
                            {versions[examType.examTypeId] && (
                              <span className="version-pill">v{versions[examType.examTypeId].version}</span>
                            )}
                          </td>
                        )}
                        <td>
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              selectSearchResult(examType);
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
            <h2>{isFiltered ? 'Search results' : 'Exam Types'}</h2>
            <span className="group-search-results__count">
              {isFiltered
                ? `${filteredRows.length} match${filteredRows.length === 1 ? '' : 'es'}`
                : `${examTypes.length} exam types`}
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
                aria-label="Filter exam types"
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
            <p className="group-search-results__empty">No matching exam types found.</p>
          ) : (
            <>
              <table className="group-table group-table--centered">
                <thead>
                  <tr>
                    <th>SN.</th>
                    <th>Name</th>
                    <th>Duration</th>
                    <th>Marking Scheme</th>
                    <th>Negative Marking</th>
                  </tr>
                </thead>
                <tbody>
                  {pagedRows.map((examType, index) => (
                    <tr key={examType.examTypeId}>
                      <td>{safePage * pageSize + index + 1}</td>
                      <td>{examType.examTypeName}</td>
                      <td className="dashboard-page__mono">{examType.durationMinutes} min</td>
                      <td>{examType.markingScheme}</td>
                      <td>{examType.negativeMarking === 'Y' ? 'Yes' : 'No'}</td>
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

      {historyExamType && versions[historyExamType.examTypeId] && (
        <VersionHistoryModal
          title={`Version history — ${historyExamType.examTypeName}`}
          history={versions[historyExamType.examTypeId].history}
          onClose={() => setHistoryExamType(null)}
        />
      )}
    </div>
  );
}
