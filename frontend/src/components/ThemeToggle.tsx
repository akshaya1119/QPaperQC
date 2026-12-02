import { useTheme, type ThemeMode } from '../theme/ThemeContext';

const MODES: { mode: ThemeMode; label: string }[] = [
  { mode: 'DAY', label: 'Day' },
  { mode: 'DUSK', label: 'Dusk' },
  { mode: 'NIGHT', label: 'Night' },
];

export default function ThemeToggle() {
  const { theme, setTheme } = useTheme();

  return (
    <div className="theme-toggle" role="group" aria-label="Theme">
      {MODES.map(({ mode, label }) => (
        <button
          key={mode}
          type="button"
          className={mode === theme ? 'theme-toggle__button theme-toggle__button--active' : 'theme-toggle__button'}
          onClick={() => setTheme(mode)}
        >
          {label}
        </button>
      ))}
    </div>
  );
}
