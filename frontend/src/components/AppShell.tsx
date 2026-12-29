import { type ComponentType, type ReactNode, useEffect, useState } from 'react';
import { NavLink, useLocation } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { IDLE_NOTICE_STORAGE_KEY, IDLE_TIMEOUT_SECONDS, useIdleTimer } from '../hooks/useIdleTimer';
import ChangePasswordModal from './ChangePasswordModal';
import ThemeToggle from './ThemeToggle';
import {
  ChevronDownIcon,
  CompressIcon,
  DashboardIcon,
  FolioIcon,
  LockIcon,
  LogIcon,
  LogOutIcon,
  LogsIcon,
  ManuscriptIcon,
  MastersIcon,
  PreviewIcon,
  PriorityIcon,
  QcIcon,
  ReportsIcon,
  SearchIcon,
  SettingsIcon,
  ToolsIcon,
  TypingIcon,
  UploadIcon,
} from './icons';
import HelpButton from './HelpButton';
import './AppShell.css';

interface Props {
  title: string;
  subtitle?: string;
  /** A thin header (title on one line, no subtitle, smaller controls) and tighter page margins — for
   * screens that need every bit of height, e.g. Question QC. The subtitle is still the title's tooltip. */
  compact?: boolean;
  /** The left menu can be hidden (Paper QC / Question QC) to give the screen width. It stays hidden
   * while moving between these screens and comes back on any other screen — e.g. "← Manuscript QC". */
  hideableMenu?: boolean;
  children: ReactNode;
}

interface NavLeaf {
  to: string;
  label: string;
  icon: ComponentType<{ className?: string }>;
  end: boolean;
  adminOnly: boolean;
  excludeRoles: string[];
}

interface NavGroup {
  label: string;
  icon: ComponentType<{ className?: string }>;
  children: NavLeaf[];
}

type NavEntry = NavLeaf | NavGroup;

function isGroup(item: NavEntry): item is NavGroup {
  return 'children' in item;
}

const NAV_ITEMS: NavEntry[] = [
  { to: '/', label: 'Dashboard', icon: DashboardIcon, end: true, adminOnly: false, excludeRoles: [] },
  { to: '/masters', label: 'Masters', icon: MastersIcon, end: false, adminOnly: false, excludeRoles: [] },
  {
    label: 'Manuscript',
    icon: ManuscriptIcon,
    children: [
      {
        to: '/receiving-manuscript',
        label: 'Receiving Manuscript',
        icon: UploadIcon,
        end: false,
        adminOnly: false,
        // Step 1 of 4 — confirmed Operator role (+ Administrator, who can do everything Operator
        // can); Reviewer no longer has a role in this specific action under the new three-step split.
        excludeRoles: ['MANAGEMENT', 'REVIEWER'],
      },
      {
        to: '/preview-manuscript',
        label: 'Preview Manuscript',
        icon: PreviewIcon,
        end: false,
        adminOnly: false,
        // Between receiving and typing: check every page is upright and turn the wrong ones —
        // Operator + Administrator, like the steps either side of it.
        excludeRoles: ['MANAGEMENT', 'REVIEWER'],
      },
      {
        to: '/defining-priority',
        label: 'Defining Priority',
        icon: PriorityIcon,
        end: false,
        // Step 3 of 4 — confirmed Administrator-only (the user explicitly rejected a separate
        // Supervisor role: "Supervisor is same as Administrator role").
        adminOnly: true,
        excludeRoles: [],
      },
      {
        to: '/digital-typing',
        label: 'Digital Typing',
        icon: TypingIcon,
        end: false,
        adminOnly: false,
        // Step 4 of 4 — same role shape as step 1 (Operator + Administrator only).
        excludeRoles: ['MANAGEMENT', 'REVIEWER'],
      },
      {
        to: '/error-processing',
        label: 'Error Processing',
        icon: ReportsIcon,
        end: false,
        adminOnly: false,
        // Error Rule Master plan's activation screen — same Administrator + Operator shape as
        // Digital Typing (the write path: pick a manuscript, pick rules, run the check).
        excludeRoles: ['MANAGEMENT', 'REVIEWER'],
      },
      {
        to: '/manuscript-qc',
        label: 'Manuscript QC',
        icon: QcIcon,
        end: false,
        adminOnly: false,
        // Matches design spec §3's "Perform Manual QC Overrides" row: Administrator/Operator/Reviewer
        // all have some form of access, Management has none.
        excludeRoles: ['MANAGEMENT'],
      },
      {
        to: '/master-content-transfer',
        label: 'Transfer to Master Content',
        icon: ReportsIcon,
        end: false,
        adminOnly: false,
        // First slice of the InDesign/Jumbling pipeline (bridge table plan) — same write-path
        // shape as Error Processing/Digital Typing.
        excludeRoles: ['MANAGEMENT', 'REVIEWER'],
      },
      {
        to: '/export-idml',
        label: 'Export to IDML',
        icon: ReportsIcon,
        end: false,
        adminOnly: false,
        // Reads an already-transferred Master Content batch and generates a real IDML file —
        // same write-path shape as Transfer to Master Content.
        excludeRoles: ['MANAGEMENT', 'REVIEWER'],
      },
      {
        to: '/folio-customization',
        label: 'Folio & Footer',
        icon: FolioIcon,
        end: false,
        adminOnly: false,
        // Advanced Folio & Footer Customization — pairs with Export to IDML / booklet layout.
        excludeRoles: ['MANAGEMENT', 'REVIEWER'],
      },
      {
        to: '/import-idml',
        label: 'Import IDML',
        icon: ReportsIcon,
        end: false,
        adminOnly: false,
        // Reverse of Export to IDML — reads back a human-corrected file's real page count,
        // per-question heights, and placed images. Same write-path shape as the rest.
        excludeRoles: ['MANAGEMENT', 'REVIEWER'],
      },
      {
        to: '/jumbling',
        label: 'Question Jumbling',
        icon: ReportsIcon,
        end: false,
        adminOnly: false,
        // Generates reordered page/question-number sets against an imported corrected IDML.
        // Same write-path shape as the rest of this pipeline.
        excludeRoles: ['MANAGEMENT', 'REVIEWER'],
      },
    ],
  },
  {
    label: 'Log',
    icon: LogsIcon,
    children: [
      {
        to: '/manuscript-log',
        label: 'Manuscript Log',
        icon: SearchIcon,
        end: false,
        adminOnly: false,
        // Matches design spec §3's audit-log RBAC row: Administrator/Operator/Reviewer see it
        // (each scoped server-side), Management has no access.
        excludeRoles: ['MANAGEMENT'],
      },
      {
        to: '/transaction-log',
        label: 'Transaction Log',
        icon: LogIcon,
        end: false,
        adminOnly: true,
        excludeRoles: [],
      },
    ],
  },
  {
    label: 'Reports',
    icon: ReportsIcon,
    children: [
      {
        to: '/reports/manuscript-status',
        label: 'Manuscript Status',
        icon: SearchIcon,
        end: false,
        adminOnly: false,
        // design spec §3's "View System Dashboards & Analytics" row — Management gets Full
        // Access here (unlike the stricter audit-log row the Manuscript Log screen uses).
        excludeRoles: [],
      },
      {
        to: '/reports/error-report',
        label: 'Error Report',
        icon: ReportsIcon,
        end: false,
        // Administrator-only per explicit decision — unlike Manuscript Status, this isn't
        // scoped down for other roles, it's simply not shown to them.
        adminOnly: true,
        excludeRoles: [],
      },
      {
        to: '/reports/ai-usage',
        label: 'AI Usage',
        icon: ReportsIcon,
        end: false,
        adminOnly: true,
        excludeRoles: [],
      },
    ],
  },
  {
    label: 'Utility',
    icon: ToolsIcon,
    children: [
      {
        to: '/utility/compress-pdf',
        label: 'Compress PDF',
        icon: CompressIcon,
        end: false,
        adminOnly: false,
        // Same people who receive manuscripts — it exists to get a large scan under the upload limit.
        excludeRoles: ['MANAGEMENT', 'REVIEWER'],
      },
    ],
  },
  { to: '/settings', label: 'Settings', icon: SettingsIcon, end: false, adminOnly: false, excludeRoles: [] },
];

function formatIdleDuration(totalSeconds: number): string {
  if (totalSeconds >= 60 && totalSeconds % 60 === 0) {
    const minutes = totalSeconds / 60;
    return `${minutes} minute${minutes === 1 ? '' : 's'}`;
  }
  return `${totalSeconds} second${totalSeconds === 1 ? '' : 's'}`;
}

function formatCountdown(totalSeconds: number): string {
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;
  return `${minutes}:${seconds.toString().padStart(2, '0')}`;
}

function isVisible(item: NavLeaf, role: string | undefined): boolean {
  return (!item.adminOnly || role === 'ADMINISTRATOR') && !item.excludeRoles.includes(role ?? '');
}

export default function AppShell({ title, subtitle, compact = false, hideableMenu = false, children }: Props) {
  const { user, logout } = useAuth();
  const location = useLocation();
  const [menuOpen, setMenuOpen] = useState(false);
  const [sideMenuHidden, setSideMenuHidden] = useState(() => hideableMenu && readMenuHidden());

  // Leaving the Paper QC / Question QC screens brings the menu back.
  useEffect(() => {
    if (!hideableMenu) writeMenuHidden(false);
  }, [hideableMenu]);

  const hideSideMenu = (hidden: boolean) => {
    setSideMenuHidden(hidden);
    writeMenuHidden(hidden);
  };
  const [showChangePassword, setShowChangePassword] = useState(false);

  // Groups start expanded only if the page you're already on lives inside them — otherwise
  // navigating straight to e.g. /digital-typing would leave the sidebar with no indication of
  // where you are.
  const [expandedGroups, setExpandedGroups] = useState<Set<string>>(() => {
    const initial = new Set<string>();
    for (const item of NAV_ITEMS) {
      if (isGroup(item) && item.children.some((child) => child.to === location.pathname)) {
        initial.add(item.label);
      }
    }
    return initial;
  });

  const toggleGroup = (label: string) => {
    setExpandedGroups((prev) => {
      const next = new Set(prev);
      if (next.has(label)) next.delete(label);
      else next.add(label);
      return next;
    });
  };

  const secondsRemaining = useIdleTimer(IDLE_TIMEOUT_SECONDS, () => {
    sessionStorage.setItem(
      IDLE_NOTICE_STORAGE_KEY,
      `Logging you out because of inactivity for more than ${formatIdleDuration(IDLE_TIMEOUT_SECONDS)}.`,
    );
    logout();
  });

  const initials = user?.username ? user.username.slice(0, 2).toUpperCase() : '?';

  return (
    <div className="shell">
      <div className="shell__body">
        {!(hideableMenu && sideMenuHidden) && (
          <aside className="shell__sidebar">
            <div className="shell__brand">
              <img src="/images/logo.jpg" alt="QPaperQC" className="shell__brand-logo" />
              <span className="shell__brand-name">QPaperQC</span>
            </div>
            {hideableMenu && (
              <button type="button" className="shell__hide-menu" onClick={() => hideSideMenu(true)} title="Hide the menu to give this screen more width">
                « Hide menu
              </button>
            )}

            <nav className="shell__nav">
              {NAV_ITEMS.map((item) => {
                if (isGroup(item)) {
                  const visibleChildren = item.children.filter((child) => isVisible(child, user?.role));
                  if (visibleChildren.length === 0) return null;

                  const isExpanded = expandedGroups.has(item.label);
                  const hasActiveChild = visibleChildren.some((child) => location.pathname === child.to);
                  const GroupIcon = item.icon;

                  return (
                    <div key={item.label} className="shell__nav-group">
                      <button
                        type="button"
                        className={
                          hasActiveChild
                            ? 'shell__nav-link shell__nav-group-toggle shell__nav-link--active'
                            : 'shell__nav-link shell__nav-group-toggle'
                        }
                        onClick={() => toggleGroup(item.label)}
                        aria-expanded={isExpanded}
                      >
                        <GroupIcon className="shell__nav-icon" />
                        <span>{item.label}</span>
                        <ChevronDownIcon
                          className={
                            isExpanded
                              ? 'shell__nav-group-chevron shell__nav-group-chevron--open'
                              : 'shell__nav-group-chevron'
                          }
                        />
                      </button>

                      {isExpanded && (
                        <div className="shell__nav-group-children">
                          {visibleChildren.map(({ to, label, icon: Icon, end }) => (
                            <NavLink
                              key={to}
                              to={to}
                              end={end}
                              className={({ isActive }) =>
                                isActive
                                  ? 'shell__nav-link shell__nav-sublink shell__nav-link--active'
                                  : 'shell__nav-link shell__nav-sublink'
                              }
                            >
                              <Icon className="shell__nav-icon" />
                              <span>{label}</span>
                            </NavLink>
                          ))}
                        </div>
                      )}
                    </div>
                  );
                }

                if (!isVisible(item, user?.role)) return null;
                const { to, label, icon: Icon, end } = item;
                return (
                  <NavLink
                    key={to}
                    to={to}
                    end={end}
                    className={({ isActive }) => (isActive ? 'shell__nav-link shell__nav-link--active' : 'shell__nav-link')}
                  >
                    <Icon className="shell__nav-icon" />
                    <span>{label}</span>
                  </NavLink>
                );
              })}
            </nav>

            <div className="shell__sidebar-footer">QPaperQC · Enterprise</div>
          </aside>
        )}

        <div className={compact ? 'shell__main shell__main--compact' : 'shell__main'}>
          <header className="shell__header">
            <div className="shell__title-block">
              {hideableMenu && sideMenuHidden && (
                <button type="button" className="shell__show-menu" onClick={() => hideSideMenu(false)} title="Show the menu">
                  ☰ Menu
                </button>
              )}
              <div>
                <h1 className="shell__title" title={compact ? subtitle : undefined}>
                  {title}
                  <HelpButton topicKey={location.pathname} />
                </h1>
                {subtitle && !compact && <p className="shell__subtitle">{subtitle}</p>}
              </div>
            </div>

            <div className="shell__header-actions">
              <span className="shell__idle-timer" title="Time until automatic sign-out from inactivity">
                Auto sign-out in {formatCountdown(secondsRemaining)}
              </span>

              <ThemeToggle />

              <div className="shell__user">
                <button type="button" className="shell__user-button" onClick={() => setMenuOpen((v) => !v)}>
                  <span className="shell__user-avatar">{initials}</span>
                  <span className="shell__user-info">
                    <span className="shell__user-name">{user?.username}</span>
                    <span className="shell__user-role">{user?.role}</span>
                  </span>
                  <ChevronDownIcon className="shell__user-chevron" />
                </button>

                {menuOpen && (
                  <>
                    <div className="shell__user-backdrop" onClick={() => setMenuOpen(false)} />
                    <div className="shell__user-menu">
                      <button
                        type="button"
                        className="shell__user-menu-item"
                        onClick={() => {
                          setMenuOpen(false);
                          setShowChangePassword(true);
                        }}
                      >
                        <LockIcon className="shell__nav-icon" />
                        Change password
                      </button>
                      <button type="button" className="shell__user-menu-item" onClick={logout}>
                        <LogOutIcon className="shell__nav-icon" />
                        Log out
                      </button>
                    </div>
                  </>
                )}
              </div>
            </div>
          </header>

          <main className="shell__content">{children}</main>
        </div>
      </div>

      {showChangePassword && <ChangePasswordModal onClose={() => setShowChangePassword(false)} />}
    </div>
  );
}

const MENU_HIDDEN_KEY = 'qpaperqc-menu-hidden';

function readMenuHidden(): boolean {
  try {
    return sessionStorage.getItem(MENU_HIDDEN_KEY) === '1';
  } catch {
    return false;
  }
}

function writeMenuHidden(hidden: boolean): void {
  try {
    if (hidden) sessionStorage.setItem(MENU_HIDDEN_KEY, '1');
    else sessionStorage.removeItem(MENU_HIDDEN_KEY);
  } catch {
    // storage unavailable — the menu just shows on the next screen
  }
}
