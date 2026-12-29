import axios from 'axios';
import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { useAuth } from '../auth/AuthContext';
import {
  createPinnedOption,
  listPinnedOptions,
  updatePinnedOption,
  type PinnedOptionMaster,
} from '../api/pinnedOptions';
import { SearchIcon } from '../components/icons';
import Pager from '../components/Pager';
import VersionHistoryModal from '../components/VersionHistoryModal';
import { useEntityVersions } from '../hooks/useEntityVersions';
import { relativeTime } from '../utils/relativeTime';
import './GroupMasterPage.css';

// Position dropdown — only one option today ("Last"); more may be added later (per the user's
// explicit note when this master was created), so this list is the one place to extend it.
const POSITION_OPTIONS: { value: string; label: string }[] = [{ value: 'LAST', label: 'Last' }];

// Single-language options only — matches Receiving Manuscript's Paper Language dropdown, minus
// the bilingual option (a pinned phrase is checked within one language's option list at a time).
const LANGUAGE_OPTIONS: { value: string; label: string }[] = [
  { value: 'ENGLISH', label: 'English' },
  { value: 'HINDI', label: 'Hindi' },
  { value: 'MARATHI', label: 'Marathi' },
  { value: 'GUJARATI', label: 'Gujarati' },
];

function positionLabel(value: string): string {
  return POSITION_OPTIONS.find((o) => o.value === value)?.label ?? value;
}

function languageLabel(value: string): string {
  return LANGUAGE_OPTIONS.find((o) => o.value === value)?.label ?? value;
}

export default function PinnedOptionMasterPage() {
  const { user } = useAuth();
  const canEdit = user?.role === 'ADMINISTRATOR';

  const [pinnedOptions, setPinnedOptions] = useState<PinnedOptionMaster[]>([]);
  const [editingOption, setEditingOption] = useState<PinnedOptionMaster | null>(null);
  const [searchResults, setSearchResults] = useState<PinnedOptionMaster[] | null>(null);
  const [historyOption, setHistoryOption] = useState<PinnedOptionMaster | null>(null);

  const [optionText, setOptionText] = useState('');
  const [position, setPosition] = useState(POSITION_OPTIONS[0].value);
  const [language, setLanguage] = useState(LANGUAGE_OPTIONS[0].value);

  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [filterText, setFilterText] = useState('');
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(10);

  const { versions, refresh: refreshVersions } = useEntityVersions('PinnedOption', canEdit);

  const loadPinnedOptions = async () => {
    setPinnedOptions(await listPinnedOptions());
  };

  useEffect(() => {
    loadPinnedOptions();
  }, []);

  const resetForm = () => {
    setEditingOption(null);
    setOptionText('');
    setPosition(POSITION_OPTIONS[0].value);
    setLanguage(LANGUAGE_OPTIONS[0].value);
    setError(null);
    setSearchResults(null);
  };

  const startEdit = (pinnedOption: PinnedOptionMaster) => {
    setEditingOption(pinnedOption);
    setOptionText(pinnedOption.optionText);
    setPosition(pinnedOption.position);
    setLanguage(pinnedOption.language);
    setError(null);
  };

  const searchByText = () => {
    const query = optionText.trim().toLowerCase();
    if (!query) {
      setSearchResults([]);
      return;
    }
    setSearchResults(pinnedOptions.filter((o) => o.optionText.toLowerCase().includes(query)));
  };

  const selectSearchResult = (pinnedOption: PinnedOptionMaster) => {
    startEdit(pinnedOption);
    setSearchResults(null);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSubmitting(true);

    try {
      if (editingOption) {
        await updatePinnedOption(editingOption.pinnedOptionId, { optionText, position, language });
      } else {
        await createPinnedOption({ optionText, position, language });
      }
      resetForm();
      await loadPinnedOptions();
      refreshVersions();
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error
          ? err.response.data.error
          : 'Could not save pinned option';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  const editingVersion = editingOption ? versions[editingOption.pinnedOptionId] : undefined;
  const listRows = searchResults ?? pinnedOptions;

  const filteredRows = useMemo(() => {
    const query = filterText.trim().toLowerCase();
    if (!query) return listRows;
    return listRows.filter(
      (o) =>
        o.optionText.toLowerCase().includes(query) ||
        positionLabel(o.position).toLowerCase().includes(query) ||
        languageLabel(o.language).toLowerCase().includes(query),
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
              <h2>{editingOption ? 'Edit Pinned Option' : 'New Pinned Option'}</h2>
              {editingVersion && (
                <span className="group-form__version-badge">
                  v{editingVersion.version} · edited {relativeTime(editingVersion.lastChangedAt)}
                </span>
              )}
            </div>

            <label className="login-form__field">
              <span>Text</span>
              <div className="group-form__search-field">
                <input value={optionText} onChange={(e) => setOptionText(e.target.value)} required />
                <button
                  type="button"
                  className="group-form__search-button"
                  onClick={searchByText}
                  aria-label="Search by option text"
                >
                  <SearchIcon className="group-form__search-icon" />
                </button>
              </div>
            </label>

            <label className="login-form__field">
              <span>Position</span>
              <select value={position} onChange={(e) => setPosition(e.target.value)}>
                {POSITION_OPTIONS.map((option) => (
                  <option key={option.value} value={option.value}>
                    {option.label}
                  </option>
                ))}
              </select>
            </label>

            <label className="login-form__field">
              <span>Language</span>
              <select value={language} onChange={(e) => setLanguage(e.target.value)}>
                {LANGUAGE_OPTIONS.map((option) => (
                  <option key={option.value} value={option.value}>
                    {option.label}
                  </option>
                ))}
              </select>
            </label>

            {error && <p className="login-form__error">{error}</p>}

            <div className="group-form__actions">
              <button type="submit" className="login-form__submit" disabled={submitting}>
                {submitting ? 'Saving…' : editingOption ? 'Update Pinned Option' : 'Create Pinned Option'}
              </button>
              <button type="button" className="login-form__toggle-password" onClick={resetForm}>
                Reset
              </button>
            </div>

            {editingOption && editingVersion && editingVersion.history.length > 1 && (
              <button
                type="button"
                className="group-form__history-link"
                onClick={() => setHistoryOption(editingOption)}
              >
                View version history →
              </button>
            )}
          </form>

          <div className="group-search-results">
            <div className="group-search-results__header">
              <h2>{isFiltered ? 'Search results' : 'Pinned Options'}</h2>
              <span className="group-search-results__count">
                {isFiltered
                  ? `${filteredRows.length} match${filteredRows.length === 1 ? '' : 'es'}`
                  : `${pinnedOptions.length} pinned options · never deleted, only versioned`}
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
                  aria-label="Filter pinned options"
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
              <p className="group-search-results__empty">No matching pinned options found.</p>
            ) : (
              <>
                <table className="group-table group-table--centered">
                  <thead>
                    <tr>
                      <th>SN.</th>
                      <th>Text</th>
                      <th>Position</th>
                      <th>Language</th>
                      {canEdit && <th>Version</th>}
                      <th>Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {pagedRows.map((pinnedOption, index) => (
                      <tr
                        key={pinnedOption.pinnedOptionId}
                        className="group-table__row--clickable"
                        onClick={() => selectSearchResult(pinnedOption)}
                      >
                        <td>{safePage * pageSize + index + 1}</td>
                        <td>{pinnedOption.optionText}</td>
                        <td>{positionLabel(pinnedOption.position)}</td>
                        <td>{languageLabel(pinnedOption.language)}</td>
                        {canEdit && (
                          <td>
                            {versions[pinnedOption.pinnedOptionId] && (
                              <span className="version-pill">v{versions[pinnedOption.pinnedOptionId].version}</span>
                            )}
                          </td>
                        )}
                        <td>
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              selectSearchResult(pinnedOption);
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
            <h2>{isFiltered ? 'Search results' : 'Pinned Options'}</h2>
            <span className="group-search-results__count">
              {isFiltered
                ? `${filteredRows.length} match${filteredRows.length === 1 ? '' : 'es'}`
                : `${pinnedOptions.length} pinned options`}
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
                aria-label="Filter pinned options"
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
            <p className="group-search-results__empty">No matching pinned options found.</p>
          ) : (
            <>
              <table className="group-table group-table--centered">
                <thead>
                  <tr>
                    <th>SN.</th>
                    <th>Text</th>
                    <th>Position</th>
                    <th>Language</th>
                  </tr>
                </thead>
                <tbody>
                  {pagedRows.map((pinnedOption, index) => (
                    <tr key={pinnedOption.pinnedOptionId}>
                      <td>{safePage * pageSize + index + 1}</td>
                      <td>{pinnedOption.optionText}</td>
                      <td>{positionLabel(pinnedOption.position)}</td>
                      <td>{languageLabel(pinnedOption.language)}</td>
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

      {historyOption && versions[historyOption.pinnedOptionId] && (
        <VersionHistoryModal
          title={`Version history — ${historyOption.optionText}`}
          history={versions[historyOption.pinnedOptionId].history}
          onClose={() => setHistoryOption(null)}
        />
      )}
    </div>
  );
}
