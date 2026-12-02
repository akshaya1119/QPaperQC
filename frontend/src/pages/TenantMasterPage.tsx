import axios from 'axios';
import { useEffect, useState, type FormEvent } from 'react';
import { createTenantAdministrator, listTenants, updateTenant, type Tenant, type TenantStatus } from '../api/tenants';

const STATUS_OPTIONS: TenantStatus[] = ['ACTIVE', 'INACTIVE', 'SUSPENDED'];

export default function TenantMasterPage() {
  const [tenants, setTenants] = useState<Tenant[]>([]);
  const [editingTenant, setEditingTenant] = useState<Tenant | null>(null);

  const [tenantName, setTenantName] = useState('');
  const [startDate, setStartDate] = useState('');
  const [endDate, setEndDate] = useState('');
  const [status, setStatus] = useState<TenantStatus>('ACTIVE');

  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const [adminTarget, setAdminTarget] = useState<Tenant | null>(null);

  const loadTenants = async () => {
    setTenants(await listTenants());
  };

  useEffect(() => {
    loadTenants();
  }, []);

  const startEdit = (tenant: Tenant) => {
    setEditingTenant(tenant);
    setTenantName(tenant.tenantName);
    setStartDate(tenant.startDate ?? '');
    setEndDate(tenant.endDate ?? '');
    setStatus(tenant.status);
    setError(null);
  };

  const cancelEdit = () => {
    setEditingTenant(null);
    setError(null);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (!editingTenant) return;

    setError(null);
    setSubmitting(true);

    try {
      await updateTenant(editingTenant.tenantId, {
        tenantName,
        startDate: startDate || null,
        endDate: endDate || null,
        status,
      });
      setEditingTenant(null);
      await loadTenants();
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not save tenant';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="group-master-page">
      <h1>Tenant Master</h1>

      {editingTenant && (
        <form className="group-form" onSubmit={handleSubmit}>
          <h2>Edit Tenant</h2>

          <label className="login-form__field">
            <span>Name</span>
            <input value={tenantName} onChange={(e) => setTenantName(e.target.value)} required />
          </label>

          <label className="login-form__field">
            <span>Start Date</span>
            <input type="date" value={startDate} onChange={(e) => setStartDate(e.target.value)} />
          </label>

          <label className="login-form__field">
            <span>End Date</span>
            <input type="date" value={endDate} onChange={(e) => setEndDate(e.target.value)} />
          </label>

          <label className="login-form__field">
            <span>Status</span>
            <select value={status} onChange={(e) => setStatus(e.target.value as TenantStatus)}>
              {STATUS_OPTIONS.map((option) => (
                <option key={option} value={option}>
                  {option}
                </option>
              ))}
            </select>
          </label>

          {error && <p className="login-form__error">{error}</p>}

          <div className="group-form__actions">
            <button type="submit" className="login-form__submit" disabled={submitting}>
              {submitting ? 'Saving…' : 'Update Tenant'}
            </button>
            <button type="button" className="login-form__toggle-password" onClick={cancelEdit}>
              Cancel
            </button>
          </div>
        </form>
      )}

      <table className="group-table">
        <thead>
          <tr>
            <th>Name</th>
            <th>Start Date</th>
            <th>End Date</th>
            <th>Status</th>
            <th></th>
          </tr>
        </thead>
        <tbody>
          {tenants.map((tenant) => (
            <tr key={tenant.tenantId}>
              <td>{tenant.tenantName}</td>
              <td>{tenant.startDate ?? '—'}</td>
              <td>{tenant.endDate ?? '—'}</td>
              <td>{tenant.status}</td>
              <td>
                <button type="button" onClick={() => startEdit(tenant)}>
                  Edit
                </button>
                <button type="button" onClick={() => setAdminTarget(tenant)}>
                  Create Administrator
                </button>
              </td>
            </tr>
          ))}
        </tbody>
      </table>

      {adminTarget && <CreateAdministratorModal tenant={adminTarget} onClose={() => setAdminTarget(null)} />}
    </div>
  );
}

function CreateAdministratorModal({ tenant, onClose }: { tenant: Tenant; onClose: () => void }) {
  const [username, setUsername] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [created, setCreated] = useState(false);

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSubmitting(true);

    try {
      await createTenantAdministrator(tenant.tenantId, { username, email, password });
      setCreated(true);
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not create administrator';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal__header">
          <h2>Create Administrator</h2>
          <button type="button" className="modal__close" onClick={onClose} aria-label="Close">
            ×
          </button>
        </div>

        {created ? (
          <p className="modal__success">
            Administrator <strong>{username}</strong> created for <strong>{tenant.tenantName}</strong>.
          </p>
        ) : (
          <form onSubmit={handleSubmit} className="modal__section">
            <p className="modal__hint">Creates the first ADMINISTRATOR user for {tenant.tenantName}.</p>

            <label className="login-form__field">
              <span>Username</span>
              <input value={username} onChange={(e) => setUsername(e.target.value)} required />
            </label>

            <label className="login-form__field">
              <span>Email</span>
              <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required />
            </label>

            <label className="login-form__field">
              <span>Password</span>
              <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} minLength={8} required />
            </label>

            {error && <p className="login-form__error">{error}</p>}

            <button type="submit" className="login-form__submit" disabled={submitting}>
              {submitting ? 'Creating…' : 'Create Administrator'}
            </button>
          </form>
        )}
      </div>
    </div>
  );
}
