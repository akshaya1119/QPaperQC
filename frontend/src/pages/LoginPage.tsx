import { useEffect, useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import axios from 'axios';
import { useAuth, type OtpChallenge } from '../auth/AuthContext';
import ForgotPasswordModal from '../components/ForgotPasswordModal';
import { IDLE_NOTICE_STORAGE_KEY } from '../hooks/useIdleTimer';
import './LoginPage.css';

export default function LoginPage() {
  const { login, verifyOtp, resendOtp } = useAuth();
  const navigate = useNavigate();
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    const stored = sessionStorage.getItem(IDLE_NOTICE_STORAGE_KEY);
    if (stored) {
      setNotice(stored);
      sessionStorage.removeItem(IDLE_NOTICE_STORAGE_KEY);
    }
  }, []);

  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [showForgotPassword, setShowForgotPassword] = useState(false);
  const [challenge, setChallenge] = useState<OtpChallenge | null>(null);
  const [code, setCode] = useState('');
  const [info, setInfo] = useState<string | null>(null);

  const apiError = (err: unknown, fallback: string) =>
    (axios.isAxiosError(err) && err.response?.data?.error) || fallback;

  const handleVerify = async (event: FormEvent) => {
    event.preventDefault();
    if (!challenge) return;
    setError(null);
    setSubmitting(true);
    try {
      await verifyOtp(username, challenge.challengeId, code);
      navigate('/');
    } catch (err) {
      setError(apiError(err, 'Invalid or expired code'));
    } finally {
      setSubmitting(false);
    }
  };

  const handleResend = async () => {
    if (!challenge) return;
    setError(null);
    setInfo(null);
    try {
      setChallenge(await resendOtp(challenge.challengeId));
      setCode('');
      setInfo('A new code has been sent.');
    } catch (err) {
      setError(apiError(err, 'Could not send a new code'));
    }
  };

  const backToPassword = () => {
    setChallenge(null);
    setCode('');
    setError(null);
    setInfo(null);
    setPassword('');
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSubmitting(true);

    try {
      const pending = await login(username, password);
      if (pending) {
        setChallenge(pending);
        setCode('');
      } else {
        navigate('/');
      }
    } catch (err) {
      const status = axios.isAxiosError(err) ? err.response?.status : undefined;
      setError(status === 401 || status === undefined
        ? 'Invalid username or password'
        : apiError(err, 'Could not sign in. Please try again.'));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <>
      <div className="ent-login">
        <div className="ent-login__brand">
          <img className="ent-login__logo" src="/images/logo.jpg" alt="QPaperQC" />
          <div>
            <div className="ent-login__wordmark">QPaperQC</div>
            <div className="ent-login__tagline">Manuscript Processing &amp; Smart Audit</div>
          </div>
        </div>

        {notice && <p className="ent-login__notice">{notice}</p>}

        {challenge ? (
          <div className="ent-login__card">
            <div>
              <h2 className="ent-login__heading">Enter your login code</h2>
              <p className="ent-login__subtext">
                We emailed a 6-digit code to {challenge.maskedEmail}. It expires in 10 minutes.
              </p>
            </div>

            <form className="ent-login__form" onSubmit={handleVerify}>
              <label className="ent-login__field">
                <span>Login code</span>
                <input
                  type="text"
                  inputMode="numeric"
                  pattern="[0-9]{6}"
                  maxLength={6}
                  value={code}
                  onChange={(e) => setCode(e.target.value.replace(/\D/g, ''))}
                  autoComplete="one-time-code"
                  autoFocus
                  required
                />
              </label>

              {info && <p className="ent-login__notice">{info}</p>}
              {error && <p className="ent-login__error">{error}</p>}

              <button type="submit" className="ent-login__submit" disabled={submitting || code.length !== 6}>
                {submitting ? 'Verifying…' : 'Verify and sign in'}
              </button>

              <button type="button" className="ent-login__forgot" onClick={handleResend}>
                Send a new code
              </button>
              <button type="button" className="ent-login__forgot" onClick={backToPassword}>
                Back to sign in
              </button>
            </form>
          </div>
        ) : (
        <div className="ent-login__card">
          <div>
            <h2 className="ent-login__heading">Welcome back</h2>
            <p className="ent-login__subtext">Sign in to your account.</p>
          </div>

          <form className="ent-login__form" onSubmit={handleSubmit}>
            <label className="ent-login__field">
              <span>Username</span>
              <input
                type="text"
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                autoComplete="username"
                required
              />
            </label>

            <label className="ent-login__field">
              <span>Password</span>
              <div className="ent-login__password">
                <input
                  type={showPassword ? 'text' : 'password'}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  autoComplete="current-password"
                  required
                />
                <button
                  type="button"
                  className="ent-login__toggle-password"
                  onClick={() => setShowPassword((v) => !v)}
                  aria-label={showPassword ? 'Hide password' : 'Show password'}
                >
                  {showPassword ? 'Hide' : 'Show'}
                </button>
              </div>
            </label>

            {error && <p className="ent-login__error">{error}</p>}

            <button type="submit" className="ent-login__submit" disabled={submitting}>
              {submitting ? 'Signing in…' : 'Sign in'}
            </button>

            <button type="button" className="ent-login__forgot" onClick={() => setShowForgotPassword(true)}>
              Forgot password?
            </button>
          </form>
        </div>
        )}

        <p className="ent-login__footnote">
          All manuscript data is encrypted in transit and at rest. Sessions end automatically after 15 minutes of
          inactivity.
        </p>
      </div>

      {showForgotPassword && <ForgotPasswordModal onClose={() => setShowForgotPassword(false)} />}
    </>
  );
}
