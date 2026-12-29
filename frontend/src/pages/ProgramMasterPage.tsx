import axios from 'axios';
import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { useAuth } from '../auth/AuthContext';
import { listExamTypes } from '../api/examTypes';
import { listGroups } from '../api/groups';
import { createProgram, listPrograms, updateProgram, type ProgramMaster } from '../api/programs';
import { listSessions } from '../api/sessions';
import { SearchIcon } from '../components/icons';
import Pager from '../components/Pager';
import SearchableSelect, { type SearchableSelectOption } from '../components/SearchableSelect';
import VersionHistoryModal from '../components/VersionHistoryModal';
import { useEntityVersions } from '../hooks/useEntityVersions';
import { relativeTime } from '../utils/relativeTime';
import './GroupMasterPage.css';

function toSortedOptions(items: { id: string; label: string }[]): SearchableSelectOption[] {
  return items
    .map(({ id, label }) => ({ value: id, label }))
    .sort((a, b) => a.label.localeCompare(b.label));
}

export default function ProgramMasterPage() {
  const { user } = useAuth();
  const canEdit = user?.role === 'ADMINISTRATOR';

  const [programs, setPrograms] = useState<ProgramMaster[]>([]);
  const [groupOptions, setGroupOptions] = useState<SearchableSelectOption[]>([]);
  const [sessionOptions, setSessionOptions] = useState<SearchableSelectOption[]>([]);
  const [examTypeOptions, setExamTypeOptions] = useState<SearchableSelectOption[]>([]);

  const [editingProgram, setEditingProgram] = useState<ProgramMaster | null>(null);
  const [searchResults, setSearchResults] = useState<ProgramMaster[] | null>(null);
  const [historyProgram, setHistoryProgram] = useState<ProgramMaster | null>(null);

  const [programCode, setProgramCode] = useState('');
  const [programName, setProgramName] = useState('');
  const [groupId, setGroupId] = useState('');
  const [sessionId, setSessionId] = useState('');
  const [examTypeId, setExamTypeId] = useState('');

  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [filterText, setFilterText] = useState('');
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(10);

  const { versions, refresh: refreshVersions } = useEntityVersions('Program', canEdit);

  const loadPrograms = async () => {
    setPrograms(await listPrograms());
  };

  useEffect(() => {
    loadPrograms();
    listGroups().then((groups) =>
      setGroupOptions(toSortedOptions(groups.map((g) => ({ id: g.groupId, label: g.groupName })))),
    );
    listSessions().then((sessions) =>
      setSessionOptions(toSortedOptions(sessions.map((s) => ({ id: s.sessionId, label: s.sessionName })))),
    );
    listExamTypes().then((examTypes) =>
      setExamTypeOptions(toSortedOptions(examTypes.map((e) => ({ id: e.examTypeId, label: e.examTypeName })))),
    );
  }, []);

  const resetForm = () => {
    setEditingProgram(null);
    setProgramCode('');
    setProgramName('');
    setGroupId('');
    setSessionId('');
    setExamTypeId('');
    setError(null);
    setSearchResults(null);
  };

  const startEdit = (program: ProgramMaster) => {
    setEditingProgram(program);
    setProgramCode(program.programCode);
    setProgramName(program.programName);
    setGroupId(program.groupId);
    setSessionId(program.sessionId);
    setExamTypeId(program.examTypeId);
    setError(null);
  };

  const searchByField = (field: 'programCode' | 'programName') => {
    const query = (field === 'programCode' ? programCode : programName).trim().toLowerCase();
    if (!query) {
      setSearchResults([]);
      return;
    }
    setSearchResults(programs.filter((program) => program[field].toLowerCase().includes(query)));
  };

  const selectSearchResult = (program: ProgramMaster) => {
    startEdit(program);
    setSearchResults(null);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSubmitting(true);

    const request = { programCode, programName, groupId, sessionId, examTypeId };

    try {
      if (editingProgram) {
        await updateProgram(editingProgram.programId, request);
      } else {
        await createProgram(request);
      }
      resetForm();
      await loadPrograms();
      refreshVersions();
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not save program';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  const editingVersion = editingProgram ? versions[editingProgram.programId] : undefined;
  const listRows = searchResults ?? programs;

  const filteredRows = useMemo(() => {
    const query = filterText.trim().toLowerCase();
    if (!query) return listRows;
    return listRows.filter(
      (program) =>
        program.programCode.toLowerCase().includes(query) ||
        program.programName.toLowerCase().includes(query) ||
        (program.groupName ?? '').toLowerCase().includes(query) ||
        (program.sessionName ?? '').toLowerCase().includes(query) ||
        (program.examTypeName ?? '').toLowerCase().includes(query),
    );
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
              <h2>{editingProgram ? 'Edit Program' : 'New Program'}</h2>
              {editingVersion && (
                <span className="group-form__version-badge">
                  v{editingVersion.version} · edited {relativeTime(editingVersion.lastChangedAt)}
                </span>
              )}
            </div>

            <label className="login-form__field">
              <span>Program Code</span>
              <div className="group-form__search-field">
                <input value={programCode} onChange={(e) => setProgramCode(e.target.value)} required />
                <button
                  type="button"
                  className="group-form__search-button"
                  onClick={() => searchByField('programCode')}
                  aria-label="Search by program code"
                >
                  <SearchIcon className="group-form__search-icon" />
                </button>
              </div>
            </label>

            <label className="login-form__field">
              <span>Program Name</span>
              <div className="group-form__search-field">
                <input value={programName} onChange={(e) => setProgramName(e.target.value)} required />
                <button
                  type="button"
                  className="group-form__search-button"
                  onClick={() => searchByField('programName')}
                  aria-label="Search by program name"
                >
                  <SearchIcon className="group-form__search-icon" />
                </button>
              </div>
            </label>

            <label className="login-form__field">
              <span>Group</span>
              <SearchableSelect
                options={groupOptions}
                value={groupId}
                onChange={setGroupId}
                placeholder="Search groups…"
                required
              />
            </label>

            <label className="login-form__field">
              <span>Session</span>
              <SearchableSelect
                options={sessionOptions}
                value={sessionId}
                onChange={setSessionId}
                placeholder="Search sessions…"
                required
              />
            </label>

            <label className="login-form__field">
              <span>Exam Type</span>
              <SearchableSelect
                options={examTypeOptions}
                value={examTypeId}
                onChange={setExamTypeId}
                placeholder="Search exam types…"
                required
              />
            </label>

            {error && <p className="login-form__error">{error}</p>}

            <div className="group-form__actions">
              <button type="submit" className="login-form__submit" disabled={submitting}>
                {submitting ? 'Saving…' : editingProgram ? 'Update Program' : 'Create Program'}
              </button>
              <button type="button" className="login-form__toggle-password" onClick={resetForm}>
                Reset
              </button>
            </div>

            {editingProgram && editingVersion && editingVersion.history.length > 1 && (
              <button
                type="button"
                className="group-form__history-link"
                onClick={() => setHistoryProgram(editingProgram)}
              >
                View version history →
              </button>
            )}
          </form>

          <div className="group-search-results">
            <div className="group-search-results__header">
              <h2>{isFiltered ? 'Search results' : 'Programs'}</h2>
              <span className="group-search-results__count">
                {isFiltered
                  ? `${filteredRows.length} match${filteredRows.length === 1 ? '' : 'es'}`
                  : `${programs.length} programs · never deleted, only versioned`}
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
                  aria-label="Filter programs"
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
              <p className="group-search-results__empty">No matching programs found.</p>
            ) : (
              <>
                <table className="group-table group-table--centered">
                  <thead>
                    <tr>
                      <th>SN.</th>
                      <th>Code</th>
                      <th>Name</th>
                      <th>Group</th>
                      <th>Session</th>
                      <th>Exam Type</th>
                      {canEdit && <th>Version</th>}
                      <th>Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {pagedRows.map((program, index) => (
                      <tr
                        key={program.programId}
                        className="group-table__row--clickable"
                        onClick={() => selectSearchResult(program)}
                      >
                        <td>{safePage * pageSize + index + 1}</td>
                        <td className="dashboard-page__mono">{program.programCode}</td>
                        <td>{program.programName}</td>
                        <td>{program.groupName ?? '—'}</td>
                        <td>{program.sessionName ?? '—'}</td>
                        <td>{program.examTypeName ?? '—'}</td>
                        {canEdit && (
                          <td>
                            {versions[program.programId] && (
                              <span className="version-pill">v{versions[program.programId].version}</span>
                            )}
                          </td>
                        )}
                        <td>
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              selectSearchResult(program);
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
            <h2>{isFiltered ? 'Search results' : 'Programs'}</h2>
            <span className="group-search-results__count">
              {isFiltered
                ? `${filteredRows.length} match${filteredRows.length === 1 ? '' : 'es'}`
                : `${programs.length} programs`}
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
                aria-label="Filter programs"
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
            <p className="group-search-results__empty">No matching programs found.</p>
          ) : (
            <>
              <table className="group-table group-table--centered">
                <thead>
                  <tr>
                    <th>SN.</th>
                    <th>Code</th>
                    <th>Name</th>
                    <th>Group</th>
                    <th>Session</th>
                    <th>Exam Type</th>
                  </tr>
                </thead>
                <tbody>
                  {pagedRows.map((program, index) => (
                    <tr key={program.programId}>
                      <td>{safePage * pageSize + index + 1}</td>
                      <td className="dashboard-page__mono">{program.programCode}</td>
                      <td>{program.programName}</td>
                      <td>{program.groupName ?? '—'}</td>
                      <td>{program.sessionName ?? '—'}</td>
                      <td>{program.examTypeName ?? '—'}</td>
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

      {historyProgram && versions[historyProgram.programId] && (
        <VersionHistoryModal
          title={`Version history — ${historyProgram.programName}`}
          history={versions[historyProgram.programId].history}
          onClose={() => setHistoryProgram(null)}
        />
      )}
    </div>
  );
}
