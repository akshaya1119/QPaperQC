import axios from 'axios';
import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { useAuth } from '../auth/AuthContext';
import {
  createUser,
  listUsers,
  resetUserPassword,
  updateUser,
  type TenantUser,
  type UserRole,
} from '../api/users';
import { SearchIcon } from '../components/icons';
import Pager from '../components/Pager';
import VersionHistoryModal from '../components/VersionHistoryModal';
import { useEntityVersions } from '../hooks/useEntityVersions';
import { relativeTime } from '../utils/relativeTime';
import './UserMasterPage.css';

const ROLE_OPTIONS: UserRole[] = ['ADMINISTRATOR', 'OPERATOR', 'REVIEWER', 'MANAGEMENT'];

export default function UserMasterPage() {
  const { user } = useAuth();
  const canEdit = user?.role === 'ADMINISTRATOR';

  const [users, setUsers] = useState<TenantUser[]>([]);
  const [editingUser, setEditingUser] = useState<TenantUser | null>(null);
  const [searchResults, setSearchResults] = useState<TenantUser[] | null>(null);
  const [historyUser, setHistoryUser] = useState<TenantUser | null>(null);

  const [username, setUsername] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [role, setRole] = useState<UserRole>('OPERATOR');
  const [active, setActive] = useState(true);

  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const [resetTarget, setResetTarget] = useState<TenantUser | null>(null);
  const [filterText, setFilterText] = useState('');
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(10);

  const { versions, refresh: refreshVersions } = useEntityVersions('User', canEdit);

  const loadUsers = async () => {
    setUsers(await listUsers());
  };

  useEffect(() => {
    loadUsers();
  }, []);

  const resetForm = () => {
    setEditingUser(null);
    setUsername('');
    setEmail('');
    setPassword('');
    setRole('OPERATOR');
    setActive(true);
    setError(null);
    setSearchResults(null);
  };

  const startEdit = (target: TenantUser) => {
    setEditingUser(target);
    setUsername(target.username);
    setEmail(target.email);
    setPassword('');
    setRole(target.role);
    setActive(target.active);
    setError(null);
  };

  const searchByField = (field: 'username' | 'email') => {
    const query = (field === 'username' ? username : email).trim().toLowerCase();
    if (!query) {
      setSearchResults([]);
      return;
    }
    setSearchResults(users.filter((target) => target[field].toLowerCase().includes(query)));
  };

  const selectSearchResult = (target: TenantUser) => {
    startEdit(target);
    setSearchResults(null);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSubmitting(true);

    try {
      if (editingUser) {
        await updateUser(editingUser.userId, { username, email, role, active });
      } else {
        await createUser({ username, email, password, role });
      }
      resetForm();
      await loadUsers();
      refreshVersions();
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not save user';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  const editingVersion = editingUser ? versions[editingUser.userId] : undefined;
  const listRows = searchResults ?? users;

  const filteredRows = useMemo(() => {
    const query = filterText.trim().toLowerCase();
    if (!query) return listRows;
    return listRows.filter((target) => {
      const statusText = target.active ? 'active' : 'inactive';
      return (
        target.username.toLowerCase().includes(query) ||
        target.email.toLowerCase().includes(query) ||
        target.role.toLowerCase().includes(query) ||
        statusText.includes(query)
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
              <h2>{editingUser ? 'Edit User' : 'New User'}</h2>
              {editingVersion && (
                <span className="group-form__version-badge">
                  v{editingVersion.version} · edited {relativeTime(editingVersion.lastChangedAt)}
                </span>
              )}
            </div>

            <label className="login-form__field">
              <span>Username</span>
              <div className="group-form__search-field">
                <input value={username} onChange={(e) => setUsername(e.target.value)} required />
                <button
                  type="button"
                  className="group-form__search-button"
                  onClick={() => searchByField('username')}
                  aria-label="Search by username"
                >
                  <SearchIcon className="group-form__search-icon" />
                </button>
              </div>
            </label>

            <label className="login-form__field">
              <span>Email</span>
              <div className="group-form__search-field">
                <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required />
                <button
                  type="button"
                  className="group-form__search-button"
                  onClick={() => searchByField('email')}
                  aria-label="Search by email"
                >
                  <SearchIcon className="group-form__search-icon" />
                </button>
              </div>
            </label>

            {!editingUser && (
              <label className="login-form__field">
                <span>Password</span>
                <input
                  type="password"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  minLength={8}
                  required
                />
              </label>
            )}

            <label className="login-form__field">
              <span>Role</span>
              <select value={role} onChange={(e) => setRole(e.target.value as UserRole)}>
                {ROLE_OPTIONS.map((option) => (
                  <option key={option} value={option}>
                    {option}
                  </option>
                ))}
              </select>
            </label>

            {editingUser && (
              <label className="login-form__field login-form__field--checkbox">
                <input type="checkbox" checked={active} onChange={(e) => setActive(e.target.checked)} />
                <span>Active</span>
              </label>
            )}

            {error && <p className="login-form__error">{error}</p>}

            <div className="group-form__actions">
              <button type="submit" className="login-form__submit" disabled={submitting}>
                {submitting ? 'Saving…' : editingUser ? 'Update User' : 'Create User'}
              </button>
              <button type="button" className="login-form__toggle-password" onClick={resetForm}>
                Reset
              </button>
            </div>

            {editingUser && editingVersion && editingVersion.history.length > 1 && (
              <button type="button" className="group-form__history-link" onClick={() => setHistoryUser(editingUser)}>
                View version history →
              </button>
            )}
          </form>

          <div className="group-search-results">
            <div className="group-search-results__header">
              <h2>{isFiltered ? 'Search results' : 'Users'}</h2>
              <span className="group-search-results__count">
                {isFiltered
                  ? `${filteredRows.length} match${filteredRows.length === 1 ? '' : 'es'}`
                  : `${users.length} users · never deleted, only versioned`}
              </span>
            </div>
            <div className="user-search-toolbar">
              <div className="user-search-wrap">
                <SearchIcon className="user-search-icon" />
                <input
                  type="search"
                  className="user-search-input"
                  placeholder="Search…"
                  value={filterText}
                  onChange={(e) => handleFilterChange(e.target.value)}
                  aria-label="Filter users"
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
              <p className="group-search-results__empty">No matching users found.</p>
            ) : (
              <>
                <table className="group-table user-table--highlight">
                  <thead>
                    <tr>
                      <th>SN.</th>
                      <th>Username</th>
                      <th>Email</th>
                      <th>Role</th>
                      <th>Status</th>
                      {canEdit && <th>Version</th>}
                      <th>Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {pagedRows.map((target, index) => (
                      <tr
                        key={target.userId}
                        className="group-table__row--clickable"
                        onClick={() => selectSearchResult(target)}
                      >
                        <td>{safePage * pageSize + index + 1}</td>
                        <td>{target.username}</td>
                        <td>{target.email}</td>
                        <td>{target.role}</td>
                        <td>{target.active ? 'Active' : 'Inactive'}</td>
                        {canEdit && (
                          <td>
                            {versions[target.userId] && <span className="version-pill">v{versions[target.userId].version}</span>}
                          </td>
                        )}
                        <td>
                          <button
                            type="button"
                            onClick={(e) => {
                              e.stopPropagation();
                              setResetTarget(target);
                            }}
                          >
                            Reset Password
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
            <h2>{isFiltered ? 'Search results' : 'Users'}</h2>
            <span className="group-search-results__count">
              {isFiltered
                ? `${filteredRows.length} match${filteredRows.length === 1 ? '' : 'es'}`
                : `${users.length} users`}
            </span>
          </div>
          <div className="user-search-toolbar">
            <div className="user-search-wrap">
              <SearchIcon className="user-search-icon" />
              <input
                type="search"
                className="user-search-input"
                placeholder="Search…"
                value={filterText}
                onChange={(e) => handleFilterChange(e.target.value)}
                aria-label="Filter users"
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
            <p className="group-search-results__empty">No matching users found.</p>
          ) : (
            <>
              <table className="group-table user-table--highlight">
                <thead>
                  <tr>
                    <th>SN.</th>
                    <th>Username</th>
                    <th>Email</th>
                    <th>Role</th>
                    <th>Status</th>
                  </tr>
                </thead>
                <tbody>
                  {pagedRows.map((target, index) => (
                    <tr key={target.userId}>
                      <td>{safePage * pageSize + index + 1}</td>
                      <td>{target.username}</td>
                      <td>{target.email}</td>
                      <td>{target.role}</td>
                      <td>{target.active ? 'Active' : 'Inactive'}</td>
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

      {resetTarget && <ResetPasswordModal target={resetTarget} onClose={() => setResetTarget(null)} />}

      {historyUser && versions[historyUser.userId] && (
        <VersionHistoryModal
          title={`Version history — ${historyUser.username}`}
          history={versions[historyUser.userId].history}
          onClose={() => setHistoryUser(null)}
        />
      )}
    </div>
  );
}

function ResetPasswordModal({ target, onClose }: { target: TenantUser; onClose: () => void }) {
  const [defaultPassword, setDefaultPassword] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const handleReset = async () => {
    setError(null);
    setSubmitting(true);
    try {
      const value = await resetUserPassword(target.userId);
      setDefaultPassword(value);
    } catch {
      setError('Could not reset password');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal__header">
          <h2>Reset password</h2>
          <button type="button" className="modal__close" onClick={onClose} aria-label="Close">
            ×
          </button>
        </div>

        {defaultPassword ? (
          <div className="modal__section">
            <p className="modal__success">
              Password for <strong>{target.username}</strong> has been reset. Share this with the user:
            </p>
            <p>
              <code>{defaultPassword}</code>
            </p>
          </div>
        ) : (
          <div className="modal__section">
            <p>
              Reset <strong>{target.username}</strong>'s password to the default password? They will need to sign in
              with it and can then use Forgot Password to set their own.
            </p>
            {error && <p className="login-form__error">{error}</p>}
            <button type="button" className="login-form__submit" onClick={handleReset} disabled={submitting}>
              {submitting ? 'Resetting…' : 'Reset to default password'}
            </button>
          </div>
        )}
      </div>
    </div>
  );
}
