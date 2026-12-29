import axios from 'axios';
import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { useAuth } from '../auth/AuthContext';
import {
  createPaperConfig,
  listPaperConfigs,
  updatePaperConfig,
  type PaperConfigMaster,
} from '../api/paperConfigs';
import { SearchIcon } from '../components/icons';
import Pager from '../components/Pager';
import VersionHistoryModal from '../components/VersionHistoryModal';
import { useEntityVersions } from '../hooks/useEntityVersions';
import { relativeTime } from '../utils/relativeTime';
import './GroupMasterPage.css';

// Closed set per the user's explicit spec — widen here (and the backend's PaperType enum + V25
// migration CHECK constraint) if more paper types are ever needed.
const PAPER_TYPE_OPTIONS: { value: string; label: string }[] = [
  { value: 'SINGLE', label: 'Single' },
  { value: 'BILINGUAL', label: 'Bilingual' },
  // Several languages (e.g. Hindi/English pairs plus Sanskrit and Urdu sections): Field1 lists all of them.
  { value: 'MIXED', label: 'Mixed (multiple languages)' },
];

function paperTypeLabel(value: string): string {
  return PAPER_TYPE_OPTIONS.find((o) => o.value === value)?.label ?? value;
}

export default function PaperConfigMasterPage() {
  const { user } = useAuth();
  const canEdit = user?.role === 'ADMINISTRATOR';

  const [configs, setConfigs] = useState<PaperConfigMaster[]>([]);
  const [editingConfig, setEditingConfig] = useState<PaperConfigMaster | null>(null);
  const [searchResults, setSearchResults] = useState<PaperConfigMaster[] | null>(null);
  const [historyConfig, setHistoryConfig] = useState<PaperConfigMaster | null>(null);

  const [code, setCode] = useState('');
  const [configName, setConfigName] = useState('');
  const [numberOfQuestions, setNumberOfQuestions] = useState('');
  const [numberOfOptions, setNumberOfOptions] = useState('');
  const [paperType, setPaperType] = useState(PAPER_TYPE_OPTIONS[0].value);
  const [field1, setField1] = useState('');
  const [field2, setField2] = useState('');

  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [filterText, setFilterText] = useState('');
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(10);

  const { versions, refresh: refreshVersions } = useEntityVersions('PaperConfig', canEdit);

  const loadConfigs = async () => {
    setConfigs(await listPaperConfigs());
  };

  useEffect(() => {
    loadConfigs();
  }, []);

  const resetForm = () => {
    setEditingConfig(null);
    setCode('');
    setConfigName('');
    setNumberOfQuestions('');
    setNumberOfOptions('');
    setPaperType(PAPER_TYPE_OPTIONS[0].value);
    setField1('');
    setField2('');
    setError(null);
    setSearchResults(null);
  };

  const startEdit = (config: PaperConfigMaster) => {
    setEditingConfig(config);
    setCode(config.code);
    setConfigName(config.configName);
    setNumberOfQuestions(String(config.numberOfQuestions));
    setNumberOfOptions(String(config.numberOfOptions));
    setPaperType(config.paperType);
    setField1(config.field1 ?? '');
    setField2(config.field2 ?? '');
    setError(null);
  };

  const searchByCode = () => {
    const query = code.trim().toLowerCase();
    if (!query) {
      setSearchResults([]);
      return;
    }
    setSearchResults(configs.filter((c) => c.code.toLowerCase().includes(query)));
  };

  const selectSearchResult = (config: PaperConfigMaster) => {
    startEdit(config);
    setSearchResults(null);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSubmitting(true);

    const request = {
      code,
      configName,
      numberOfQuestions: Number(numberOfQuestions),
      numberOfOptions: Number(numberOfOptions),
      paperType,
      field1: field1.trim() || null,
      field2: field2.trim() || null,
    };

    try {
      if (editingConfig) {
        await updatePaperConfig(editingConfig.paperConfigId, request);
      } else {
        await createPaperConfig(request);
      }
      resetForm();
      await loadConfigs();
      refreshVersions();
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not save paper config';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  const editingVersion = editingConfig ? versions[editingConfig.paperConfigId] : undefined;
  const listRows = searchResults ?? configs;

  const filteredRows = useMemo(() => {
    const query = filterText.trim().toLowerCase();
    if (!query) return listRows;
    return listRows.filter(
      (c) =>
        c.code.toLowerCase().includes(query) ||
        c.configName.toLowerCase().includes(query) ||
        String(c.numberOfQuestions).includes(query) ||
        String(c.numberOfOptions).includes(query) ||
        paperTypeLabel(c.paperType).toLowerCase().includes(query),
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
              <h2>{editingConfig ? 'Edit Paper Config' : 'New Paper Config'}</h2>
              {editingVersion && (
                <span className="group-form__version-badge">
                  v{editingVersion.version} · edited {relativeTime(editingVersion.lastChangedAt)}
                </span>
              )}
            </div>

            <label className="login-form__field">
              <span>Code</span>
              <div className="group-form__search-field">
                <input value={code} onChange={(e) => setCode(e.target.value)} required />
                <button
                  type="button"
                  className="group-form__search-button"
                  onClick={searchByCode}
                  aria-label="Search by code"
                >
                  <SearchIcon className="group-form__search-icon" />
                </button>
              </div>
            </label>

            <label className="login-form__field">
              <span>Config Name</span>
              <input value={configName} onChange={(e) => setConfigName(e.target.value)} required />
            </label>

            <label className="login-form__field">
              <span>Number of Questions</span>
              <input
                type="number"
                min={1}
                value={numberOfQuestions}
                onChange={(e) => setNumberOfQuestions(e.target.value)}
                required
              />
            </label>

            <label className="login-form__field">
              <span>Number of Options</span>
              <input
                type="number"
                min={1}
                value={numberOfOptions}
                onChange={(e) => setNumberOfOptions(e.target.value)}
                required
              />
            </label>

            <label className="login-form__field">
              <span>Paper Type</span>
              <select value={paperType} onChange={(e) => setPaperType(e.target.value)}>
                {PAPER_TYPE_OPTIONS.map((option) => (
                  <option key={option.value} value={option.value}>
                    {option.label}
                  </option>
                ))}
              </select>
            </label>

            <label className="login-form__field">
              <span>Field1 (Language — used by the "Paper Type" rule)</span>
              <input
                value={field1}
                onChange={(e) => setField1(e.target.value)}
                placeholder="e.g. ENGLISH · ENGLISH,HINDI for Bilingual · HINDI,ENGLISH,SANSKRIT,URDU for Mixed"
              />
            </label>

            <label className="login-form__field">
              <span>Field2</span>
              <input value={field2} onChange={(e) => setField2(e.target.value)} />
            </label>

            {error && <p className="login-form__error">{error}</p>}

            <div className="group-form__actions">
              <button type="submit" className="login-form__submit" disabled={submitting}>
                {submitting ? 'Saving…' : editingConfig ? 'Update Paper Config' : 'Create Paper Config'}
              </button>
              <button type="button" className="login-form__toggle-password" onClick={resetForm}>
                Reset
              </button>
            </div>

            {editingConfig && editingVersion && editingVersion.history.length > 1 && (
              <button
                type="button"
                className="group-form__history-link"
                onClick={() => setHistoryConfig(editingConfig)}
              >
                View version history →
              </button>
            )}
          </form>

          <div className="group-search-results">
            <div className="group-search-results__header">
              <h2>{isFiltered ? 'Search results' : 'Paper Configs'}</h2>
              <span className="group-search-results__count">
                {isFiltered
                  ? `${filteredRows.length} match${filteredRows.length === 1 ? '' : 'es'}`
                  : `${configs.length} paper configs · never deleted, only versioned`}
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
                  aria-label="Filter paper configs"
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
              <p className="group-search-results__empty">No matching paper configs found.</p>
            ) : (
              <>
                <table className="group-table group-table--centered">
                  <thead>
                    <tr>
                      <th>SN.</th>
                      <th>Code</th>
                      <th>Config Name</th>
                      <th># Questions</th>
                      <th># Options</th>
                      <th>Paper Type</th>
                      {canEdit && <th>Version</th>}
                      <th>Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {pagedRows.map((config, index) => (
                      <tr
                        key={config.paperConfigId}
                        className="group-table__row--clickable"
                        onClick={() => selectSearchResult(config)}
                      >
                        <td>{safePage * pageSize + index + 1}</td>
                        <td>{config.code}</td>
                        <td>{config.configName}</td>
                        <td>{config.numberOfQuestions}</td>
                        <td>{config.numberOfOptions}</td>
                        <td>{paperTypeLabel(config.paperType)}</td>
                        {canEdit && (
                          <td>
                            {versions[config.paperConfigId] && (
                              <span className="version-pill">v{versions[config.paperConfigId].version}</span>
                            )}
                          </td>
                        )}
                        <td>
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              selectSearchResult(config);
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
            <h2>{isFiltered ? 'Search results' : 'Paper Configs'}</h2>
            <span className="group-search-results__count">
              {isFiltered
                ? `${filteredRows.length} match${filteredRows.length === 1 ? '' : 'es'}`
                : `${configs.length} paper configs`}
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
                aria-label="Filter paper configs"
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
            <p className="group-search-results__empty">No matching paper configs found.</p>
          ) : (
            <>
              <table className="group-table group-table--centered">
                <thead>
                  <tr>
                    <th>SN.</th>
                    <th>Code</th>
                    <th>Config Name</th>
                    <th># Questions</th>
                    <th># Options</th>
                    <th>Paper Type</th>
                  </tr>
                </thead>
                <tbody>
                  {pagedRows.map((config, index) => (
                    <tr key={config.paperConfigId}>
                      <td>{safePage * pageSize + index + 1}</td>
                      <td>{config.code}</td>
                      <td>{config.configName}</td>
                      <td>{config.numberOfQuestions}</td>
                      <td>{config.numberOfOptions}</td>
                      <td>{paperTypeLabel(config.paperType)}</td>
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

      {historyConfig && versions[historyConfig.paperConfigId] && (
        <VersionHistoryModal
          title={`Version history — ${historyConfig.configName}`}
          history={versions[historyConfig.paperConfigId].history}
          onClose={() => setHistoryConfig(null)}
        />
      )}
    </div>
  );
}
