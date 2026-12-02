import { useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { usePlatformAuth } from '../auth/PlatformAuthContext';
import './PlatformLoginPage.css';

export default function PlatformLoginPage() {
  const { login } = usePlatformAuth();
  const navigate = useNavigate();

  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSubmitting(true);

    try {
      await login(username, password);
      navigate('/platform/tenants');
    } catch {
      setError('Invalid username or password');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="console-login">
      <div className="console-login__rail">
        <span className="console-login__rail-eyebrow">Platform console</span>
        <img className="console-login__logo" src="/images/logo.jpg" alt="QPaperQC" />
        <p className="console-login__rail-copy">Every request resolves to its own isolated tenant database.</p>

        <svg
          className="console-login__schematic"
          viewBox="0 0 260 200"
          role="presentation"
          aria-hidden="true"
          focusable="false"
        >
          <g className="console-login__lines">
            <path d="M40,40 L190,100" />
            <path d="M40,100 L190,100" />
            <path d="M40,160 L190,100" />
          </g>
          <circle className="console-login__node" cx="40" cy="40" r="7" />
          <circle className="console-login__node" cx="40" cy="100" r="7" />
          <circle className="console-login__node" cx="40" cy="160" r="7" />
          <circle className="console-login__node console-login__node--control" cx="190" cy="100" r="11" />
          <text x="54" y="30" className="console-login__label">
            TENANT
          </text>
          <text x="54" y="90" className="console-login__label">
            TENANT
          </text>
          <text x="54" y="150" className="console-login__label">
            TENANT
          </text>
          <text x="169" y="126" className="console-login__label console-login__label--control">
            CONTROL
          </text>
        </svg>
      </div>

      <div className="console-login__panel">
        <div className="console-login__form-wrap">
          <span className="console-login__eyebrow">Platform administration</span>
          <h2 className="console-login__heading">Sign in</h2>

          <form className="console-login__form" onSubmit={handleSubmit}>
            <label className="console-login__field">
              <span>Username</span>
              <input
                type="text"
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                autoComplete="username"
                required
              />
            </label>

            <label className="console-login__field">
              <span>Password</span>
              <div className="console-login__password">
                <input
                  type={showPassword ? 'text' : 'password'}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  autoComplete="current-password"
                  required
                />
                <button
                  type="button"
                  className="console-login__toggle-password"
                  onClick={() => setShowPassword((v) => !v)}
                  aria-label={showPassword ? 'Hide password' : 'Show password'}
                >
                  {showPassword ? 'Hide' : 'Show'}
                </button>
              </div>
            </label>

            {error && <p className="console-login__error">{error}</p>}

            <button type="submit" className="console-login__submit" disabled={submitting}>
              {submitting ? 'Signing in…' : 'Sign in'}
            </button>
          </form>
        </div>
      </div>
    </div>
  );
}
