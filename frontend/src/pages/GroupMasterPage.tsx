import axios from 'axios';
import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import { useAuth } from '../auth/AuthContext';
import { createGroup, listGroups, updateGroup, type GroupMaster } from '../api/groups';
import AuthenticatedImage from '../components/AuthenticatedImage';
import Pager from '../components/Pager';
import VersionHistoryModal from '../components/VersionHistoryModal';
import { SearchIcon } from '../components/icons';
import { useEntityVersions } from '../hooks/useEntityVersions';
import { relativeTime } from '../utils/relativeTime';
import './GroupMasterPage.css';

export default function GroupMasterPage() {
  const { user } = useAuth();
  const canEdit = user?.role === 'ADMINISTRATOR';

  const [groups, setGroups] = useState<GroupMaster[]>([]);
  const [editingGroup, setEditingGroup] = useState<GroupMaster | null>(null);
  const [searchResults, setSearchResults] = useState<GroupMaster[] | null>(null);
  const [historyGroup, setHistoryGroup] = useState<GroupMaster | null>(null);

  const [groupName, setGroupName] = useState('');
  const [groupCode, setGroupCode] = useState('');
  const [contact, setContact] = useState('');
  const [address, setAddress] = useState('');
  const [logoFile, setLogoFile] = useState<File | null>(null);

  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [filterText, setFilterText] = useState('');
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(25);
  const fileInputRef = useRef<HTMLInputElement>(null);

  const { versions, refresh: refreshVersions } = useEntityVersions('Group', canEdit);

  const loadGroups = async () => {
    setGroups(await listGroups());
  };

  useEffect(() => {
    loadGroups();
  }, []);

  const resetForm = () => {
    setEditingGroup(null);
    setGroupName('');
    setGroupCode('');
    setContact('');
    setAddress('');
    setLogoFile(null);
    setError(null);
    setSearchResults(null);
    if (fileInputRef.current) fileInputRef.current.value = '';
  };

  const startEdit = (group: GroupMaster) => {
    setEditingGroup(group);
    setGroupName(group.groupName);
    setGroupCode(group.groupCode);
    setContact(group.contact ?? '');
    setAddress(group.address ?? '');
    setLogoFile(null);
    setError(null);
    if (fileInputRef.current) fileInputRef.current.value = '';
  };

  const searchByField = (field: 'groupName' | 'groupCode') => {
    const query = (field === 'groupName' ? groupName : groupCode).trim().toLowerCase();
    if (!query) {
      setSearchResults([]);
      return;
    }
    setSearchResults(
      groups.filter((group) =>
        (field === 'groupName' ? group.groupName : group.groupCode).toLowerCase().includes(query),
      ),
    );
  };

  const selectSearchResult = (group: GroupMaster) => {
    startEdit(group);
    setSearchResults(null);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSubmitting(true);

    const formData = new FormData();
    formData.append('groupName', groupName);
    formData.append('groupCode', groupCode);
    if (contact) formData.append('contact', contact);
    if (address) formData.append('address', address);
    if (logoFile) formData.append('logo', logoFile);

    try {
      if (editingGroup) {
        await updateGroup(editingGroup.groupId, formData);
      } else {
        await createGroup(formData);
      }
      resetForm();
      await loadGroups();
      refreshVersions();
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not save group';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  const editingVersion = editingGroup ? versions[editingGroup.groupId] : undefined;
  const listRows = searchResults ?? groups;

  const filteredRows = useMemo(() => {
    const query = filterText.trim().toLowerCase();
    if (!query) return listRows;
    return listRows.filter(
      (group) =>
        group.groupName.toLowerCase().includes(query) ||
        group.groupCode.toLowerCase().includes(query) ||
        (group.contact ?? '').toLowerCase().includes(query) ||
        (group.address ?? '').toLowerCase().includes(query),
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
              <h2>{editingGroup ? 'Edit Group' : 'New Group'}</h2>
              {editingVersion && (
                <span className="group-form__version-badge">
                  v{editingVersion.version} · edited {relativeTime(editingVersion.lastChangedAt)}
                </span>
              )}
            </div>

            <label className="login-form__field">
              <span>Group Name</span>
              <div className="group-form__search-field">
                <input value={groupName} onChange={(e) => setGroupName(e.target.value)} required />
                <button
                  type="button"
                  className="group-form__search-button"
                  onClick={() => searchByField('groupName')}
                  aria-label="Search by group name"
                >
                  <SearchIcon className="group-form__search-icon" />
                </button>
              </div>
            </label>

            <label className="login-form__field">
              <span>Group Code</span>
              <div className="group-form__search-field">
                <input value={groupCode} onChange={(e) => setGroupCode(e.target.value)} required />
                <button
                  type="button"
                  className="group-form__search-button"
                  onClick={() => searchByField('groupCode')}
                  aria-label="Search by group code"
                >
                  <SearchIcon className="group-form__search-icon" />
                </button>
              </div>
            </label>

            <label className="login-form__field">
              <span>Contact</span>
              <input value={contact} onChange={(e) => setContact(e.target.value)} />
            </label>

            <label className="login-form__field">
              <span>Address</span>
              <textarea value={address} onChange={(e) => setAddress(e.target.value)} rows={3} />
            </label>

            <label className="login-form__field">
              <span>Logo</span>
              <input
                ref={fileInputRef}
                type="file"
                accept="image/png,image/jpeg,image/gif,image/webp"
                onChange={(e) => setLogoFile(e.target.files?.[0] ?? null)}
              />
            </label>

            {editingGroup?.logoUrl && !logoFile && (
              <AuthenticatedImage src={editingGroup.logoUrl} alt="Current logo" className="group-form__logo-preview" />
            )}

            {error && <p className="login-form__error">{error}</p>}

            <div className="group-form__actions">
              <button type="submit" className="login-form__submit" disabled={submitting}>
                {submitting ? 'Saving…' : editingGroup ? 'Update Group' : 'Create Group'}
              </button>
              <button type="button" className="login-form__toggle-password" onClick={resetForm}>
                Reset
              </button>
            </div>

            {editingGroup && editingVersion && editingVersion.history.length > 1 && (
              <button type="button" className="group-form__history-link" onClick={() => setHistoryGroup(editingGroup)}>
                View version history →
              </button>
            )}
          </form>

          <div className="group-search-results">
            <div className="group-search-results__header">
              <h2>{isFiltered ? 'Search results' : 'Groups'}</h2>
              <span className="group-search-results__count">
                {isFiltered
                  ? `${filteredRows.length} match${filteredRows.length === 1 ? '' : 'es'}`
                  : `${groups.length} groups · never deleted, only versioned`}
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
                  aria-label="Filter groups"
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
              <p className="group-search-results__empty">No matching groups found.</p>
            ) : (
              <>
                <table className="group-table group-table--centered">
                  <thead>
                    <tr>
                      <th>SN.</th>
                      <th>Logo</th>
                      <th>Name</th>
                      <th>Code</th>
                      <th>Contact</th>
                      {canEdit && <th>Version</th>}
                      <th>Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {pagedRows.map((group, index) => (
                      <tr
                        key={group.groupId}
                        className="group-table__row--clickable"
                        onClick={() => selectSearchResult(group)}
                      >
                        <td>{safePage * pageSize + index + 1}</td>
                        <td>
                          {group.logoUrl && (
                            <AuthenticatedImage
                              src={group.logoUrl}
                              alt={`${group.groupName} logo`}
                              className="group-table__logo"
                            />
                          )}
                        </td>
                        <td>{group.groupName}</td>
                        <td>{group.groupCode}</td>
                        <td>{group.contact}</td>
                        {canEdit && (
                          <td>
                            {versions[group.groupId] && <span className="version-pill">v{versions[group.groupId].version}</span>}
                          </td>
                        )}
                        <td>
                          <button type="button" onClick={(e) => { e.stopPropagation(); selectSearchResult(group); }}>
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
            <h2>{isFiltered ? 'Search results' : 'Groups'}</h2>
            <span className="group-search-results__count">
              {isFiltered
                ? `${filteredRows.length} match${filteredRows.length === 1 ? '' : 'es'}`
                : `${groups.length} groups`}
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
                aria-label="Filter groups"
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
            <p className="group-search-results__empty">No matching groups found.</p>
          ) : (
            <>
              <table className="group-table group-table--centered">
                <thead>
                  <tr>
                    <th>SN.</th>
                    <th>Logo</th>
                    <th>Name</th>
                    <th>Code</th>
                    <th>Contact</th>
                  </tr>
                </thead>
                <tbody>
                  {pagedRows.map((group, index) => (
                    <tr key={group.groupId}>
                      <td>{safePage * pageSize + index + 1}</td>
                      <td>
                        {group.logoUrl && (
                          <AuthenticatedImage src={group.logoUrl} alt={`${group.groupName} logo`} className="group-table__logo" />
                        )}
                      </td>
                      <td>{group.groupName}</td>
                      <td>{group.groupCode}</td>
                      <td>{group.contact}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              <Pager
                page={safePage}
                pageSize={pageSize}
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

      {historyGroup && versions[historyGroup.groupId] && (
        <VersionHistoryModal
          title={`Version history — ${historyGroup.groupName}`}
          history={versions[historyGroup.groupId].history}
          onClose={() => setHistoryGroup(null)}
        />
      )}
    </div>
  );
}
