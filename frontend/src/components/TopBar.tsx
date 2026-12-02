import { useAuth } from '../auth/AuthContext';
import { usePlatformAuth } from '../auth/PlatformAuthContext';
import ThemeToggle from './ThemeToggle';

export default function TopBar() {
  const { user, logout } = useAuth();
  const { admin, logout: platformLogout } = usePlatformAuth();

  const activeLogout = user ? logout : admin ? platformLogout : null;

  return (
    <header className="top-bar">
      <div className="top-bar__actions">
        <ThemeToggle />
        {activeLogout && (
          <button type="button" className="top-bar__logout" onClick={activeLogout}>
            Log out
          </button>
        )}
      </div>
    </header>
  );
}
