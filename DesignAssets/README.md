# Handoff: Qpaper Enterprise UI (Administrator screens)

## Overview
High-fidelity mockups for Qpaper — a B2B application used by universities/exam boards to process handwritten manuscripts via LLM extraction, with QC, versioned masters, and audit logging. This package covers 5 core screens from the Administrator's perspective, in a new "Enterprise" visual direction (slate-teal, sharp-cornered, monospace-accented), shown across the app's three required theme modes: Day, Dusk, Night.

## About the Design Files
The bundled file (`Qpaper Mockups - Enterprise.dc.html`) is a **design reference built in HTML** — a prototype demonstrating layout, visual style, and mode-switching behavior. It is not production code to copy verbatim. The task is to **recreate this design inside the actual Qpaper frontend** (the React/Vite app in `frontend/`, using its existing routing, `AuthContext`, `ThemeContext`, and API layer) — matching this visual language rather than the app's current placeholder styling.

Reference the real frontend's existing structure while implementing:
- `frontend/src/components/AppShell.tsx` / `.css` — sidebar + header shell (nav items, idle timer, user menu) — restyle in place, don't rebuild the shell logic.
- `frontend/src/theme/ThemeContext.tsx` + `frontend/src/theme/theme.css` — the Day/Dusk/Night mechanism already exists (`data-theme` attribute on root); replace the token **values** in `theme.css` with the ones below, keep the mechanism.
- `frontend/src/pages/MastersPage.tsx`, `GroupMasterPage.tsx`, `UserMasterPage.tsx` — existing Masters tab structure and group CRUD form; restyle, keep behavior.
- `frontend/src/pages/DashboardPage.tsx` — currently a stub; build out per the Dashboard section below.
- `frontend/src/pages/LoginPage.tsx` / `.css` — restyle in place.
- Reports and Settings pages do not exist yet in the codebase — new pages/routes, following the same patterns as the Masters/Dashboard pages (page component + CSS file, wired into the router alongside the existing `/` and `/masters` routes).

## Fidelity
**High-fidelity.** Exact colors (as OKLCH), font stack, spacing, and radii are specified below. Recreate pixel-for-pixel using the codebase's existing CSS approach (plain CSS files per component, as the current pages already do) rather than introducing a new styling library.

## Screens / Views

### 1. Login
- **Purpose**: Authenticate. Matches existing `LoginPage.tsx` fields/flow (username, password with show/hide, forgot password, error state).
- **Layout**: Full-height, centered column. Logo (46×46px, 6px radius) + wordmark left-aligned in a row, 14px gap, above the card. Card: 400px max width, centered, 32px padding, 18px vertical gap between fields.
- **Components**:
  - Logo: `assets/qpaper-logo.jpg` (copy from `frontend/public/images/logo.jpg`), 46×46, `border-radius: 6px`, `box-shadow: var(--shadow)`.
  - Wordmark: "Qpaper" — `font-weight:700; font-size:22px`. Subtext "Manuscript Processing & Smart Audit" — 12px, `--text-muted`.
  - Card: `background: var(--surface); border: 1px solid var(--border); border-radius: 8px; box-shadow: var(--shadow); padding: 34px 32px;`
  - Heading "Welcome back" — 20px/700. Subtext "Sign in to your account." — 13px, muted.
  - Inputs: 40px height, `border-radius:6px`, `border:1px solid var(--border)`, `background:var(--surface-2)`, 14px text, 14px horizontal padding.
  - Password field: inline "Show/Hide" toggle button, 12px/600, `color:var(--accent)`.
  - Submit button: full width, 42px height, `border-radius:6px`, solid `var(--accent)` fill, text `var(--bg)`, 14px/700, heading font.
  - "Forgot password?" link, 12px, centered.
  - Footnote below card: "All manuscript data is encrypted in transit and at rest. Sessions end automatically after 15 minutes of inactivity." — 11px, muted, centered, max-width 360px.

### 2. Dashboard
- **Purpose**: Administrator's landing view — system health at a glance, quick access to Masters/Reports, and the admin-only "lock application" action.
- **Layout**: Vertical stack, 22px gap. Row 1: 4-column KPI grid (14px gap). Row 2: 2-column grid (2fr / 1fr, 18px gap) — activity table (left) and quick-actions + callout stack (right).
- **Components**:
  - KPI card: `background:var(--surface); border:1px solid var(--border); border-radius:8px; padding:16px 18px;` — kicker label (10.5px, uppercase, 600, muted), big value (27px/700, heading font), note (12px, muted). 4 cards: "Papers today" 1,240 / "Batches in QC" 12 / "Flags pending" 34 / "Active master versions" 18.
  - Activity table: heading "Recent activity" (15px/700) + subtext, then a table with columns User / Action / Detail / Timestamp. User and Timestamp columns use the monospace font. Header cells: 10.5px uppercase muted, bottom border. Row cells: 13px, bottom border `1px solid var(--border)`.
  - Quick actions card: 3 stacked buttons — "Manage masters", "View reports" (neutral style: `border:1px solid var(--border); background:var(--surface-2)`), and "Lock application" (danger style: `border:1px solid var(--danger); background:var(--danger-tint); color:var(--danger)`). This action must be gated to Administrator role.
  - Callout card: `background:var(--accent-tint-bg); color:var(--accent-tint-text)` — "Sole authority" heading + copy: "Only Administrators can authorize data export or change auto-fixing rules. 2 export requests are awaiting your sign-off."

### 3. Masters
- **Purpose**: Manage master data (Groups/Boards, Users, Session, Exam Type, Program, Extraction/Jumbling/Template Config, Subject, Template). Matches existing tab structure in `MastersPage.tsx`; this handoff details the "Groups" tab fully (`GroupMasterPage.tsx` equivalent), others follow the same table+form pattern.
- **Layout**: Tab row (pill/rect buttons, 4px gap, bottom border under the row). Below: 2-column grid, 340px / 1fr, 18px gap — edit form (left), list table (right).
- **Components**:
  - Tab buttons: `border:1px solid var(--border)` (active: `var(--accent)`), `border-radius:5px`, `padding:7px 13px`, 12.5px. Active tab: filled `var(--accent)` bg, `var(--bg)` text.
  - Edit form card: `border:1px solid var(--border); border-radius:8px; padding:20px`. Header row: "Edit group" (15px/700) + a version badge pill (`background:var(--accent-tint-bg); color:var(--accent); font-family:mono; font-size:11px; border-radius:4px; padding:3px 8px`) reading e.g. "v3 · edited 2d ago" — **this reflects the required masters-versioning behavior: every master edit creates a new version, nothing is deleted.**
  - Form fields: Group name, Group code (monospace), Contact — each a labeled text input, 36px height, `border-radius:6px`.
  - Actions: primary "Update group" button (filled accent, flex:1) + secondary "Reset" (outlined). Below: ghost link "View version history →" in accent color — should open a version-history view/modal listing prior versions with editor + timestamp per version (not detailed pixel-by-pixel here; follow the audit/versioning requirement in the project spec).
  - List table card: header row "Groups" + a count note "{n} groups · never deleted, only versioned". Table columns: Name, Code (monospace), Version (pill badge, `--accent2-tint-bg`/`--accent2-tint-text`), Edit action link.
  - Sample data used: Central Board of Secondary Education (CBSE, v3), Indian Certificate of Secondary Education (ICSE, v4), Maharashtra State Board (MSB, v2), Tamil Nadu State Board (TNSB, v1), Delhi Public Examination Council (DPEC, v5).

### 4. Reports
- **Purpose**: Management-facing dashboards/reports on processing and QC performance; export gated to Administrator authorization.
- **Layout**: Vertical stack, 18px gap. Filter bar (row) → 2-column chart row (1fr/1fr) → full-width batch table.
- **Components**:
  - Filter bar: `border:1px solid var(--border); border-radius:8px; padding:10px 16px`, flex row, 12px gap, showing current filter values ("Date range: Last 30 days", "Examination type: All") as static labels, with a 1px divider between groups, and an "Export report" primary button pushed right (`margin-left:auto`).
  - Bar chart card: "Papers processed / day" — 10 vertical bars, flex row, `align-items:flex-end`, 140px container height, 8px gap, bars `border-radius:2px 2px 0 0`, fill `var(--accent)` at varying opacity per value (sample heights as %: 40,55,48,70,62,80,58,90,74,66).
  - Donut card: "QC pass rate" — CSS conic-gradient circle, 88px diameter, `conic-gradient(var(--accent) 0% 92%, var(--border) 92% 100%)`, next to a 2-line legend ("Passed — 92%", "Flagged — 8%") with small 9px square swatches (`border-radius:2px`).
  - Batch table card: "Batch approval status" — columns Batch (monospace id), Reviewer, Papers (count), Status (colored pill: Approved → accent2 tint, In review → accent tint, QC pending → surface-2/muted, Flagged → danger tint).
  - Sample batches: #2291 (R. Iyer, 240, Approved), #2292 (N. Das, 180, In review), #2293 (—, 96, QC pending), #2288 (R. Iyer, 310, Approved), #2286 (P. Singh, 74, Flagged).

### 5. Settings
- **Purpose**: Per-user appearance preference (Day/Dusk/Night), account info, session policy display.
- **Layout**: Single column, max-width 640px, 18px gap between 3 cards.
- **Components**:
  - "Appearance" card: explanatory copy ("Choose Day, Dusk or Night. Your preference is saved to your account and applied on every login.") + 3 selectable mode cards in a row, each a button: `border-radius:6px`, `border:1px solid var(--border)` (active: `var(--accent)`), containing a color swatch bar (32px tall, `border-radius:4px`, showing the theme's actual background color) + label. **Selecting a card must persist the mode to the user's profile** (per spec: "per-user mode preference persists across logins") — wire this to the existing `ThemeContext`/user preference API, not just local state.
  - "Account" card: 2-column grid — Username (monospace) / Role (plain), read-only display, + a "Change password" button (reuses existing `ChangePasswordModal`).
  - "Session" card: single row showing "Automatic sign-out after inactivity" label with the value "15 min" (monospace) — this is a display of the existing idle-timeout policy (`useIdleTimer` in `AppShell.tsx`), not (yet) a user-editable control in this mock.

## Shared Chrome (all authenticated screens)

- **Sidebar** (232px wide, `background:var(--surface)`, `border-right:1px solid var(--border)`, 18px/12px padding): logo row (28px logo + "Qpaper" wordmark, 700 weight), then nav items (Dashboard, Masters, Reports, Settings) — each a full-width button, `border-radius:6px`, 9px/11px padding, 13px/500, active state: `background:var(--accent-tint-bg); color:var(--accent-tint-text)`, inactive: transparent/`var(--text)`. Icons are simple 16×16 line icons (2px stroke): 2×2 grid of squares (Dashboard), 3 stacked bars (Masters), 3 ascending vertical lines (Reports), concentric circles (Settings). Footer line pinned to bottom: "v4.2 · master set v18" in 10.5px monospace, muted, top-bordered.
- **Header** (20px/32px padding, bottom border): screen title (21px/700) + subtitle (13px, muted) on the left; on the right — an idle countdown chip ("Auto sign-out in 14:32", monospace, 11px, outlined pill), the Day/Dusk/Night segmented control (outlined, 6px radius, active segment filled `var(--accent)`), and a user chip (28px circular initials avatar filled `var(--accent)` + name/role stack, role in 10px monospace muted).

## Interactions & Behavior
- Theme switching (Day/Dusk/Night) is instant, global, and applies via a `data-theme` attribute on the app root (mirrors the existing `ThemeContext` mechanism) — swapping only CSS variable values, no layout change.
- Nav item click switches the active page/route; active state follows the current route.
- Masters tab click switches the visible sub-panel; only "Groups" and "Users" have full CRUD built today per the existing codebase — the rest are placeholders to build out.
- "Lock application" and "Export report" are Administrator-only actions (role-gate using the existing `useAuth()` role check pattern already used in `GroupMasterPage.tsx`/`UserMasterPage.tsx` via `canEdit`).
- Version badges and "View version history" are read-only indicators/links in this mock — implement the actual version-history view against the masters-versioning requirement (masters are never deleted, every edit is a new version).

## State Management
- Current screen/route (existing React Router setup).
- Current theme mode — should read/write the authenticated user's stored preference (existing `ThemeContext`), not just component state.
- Masters active tab (local component state, as in current `MastersPage.tsx`).
- Existing entities: users, groups — already modeled via `frontend/src/api/users.ts` / `frontend/src/api/groups.ts`; Reports data (KPIs, activity, batches, chart series) has no backend yet — new API endpoints will be needed.

## Design Tokens

Font stack: `--font-heading` / `--font-body`: "Public Sans" (400/500/600/700) — load from Google Fonts. `--font-mono`: "JetBrains Mono" (400/500/600) — used for all IDs, codes, timestamps, and version tags.

Radii: `--radius-sm: 4px; --radius-md: 6px; --radius-lg: 8px`. No pill shapes except circular avatars.

Theme tokens (OKLCH; hue 195 = slate-teal accent, hue 70 = amber secondary accent, hue 25 = red danger, hue 255 = cool neutral base):

**Day**
```
--bg: oklch(98% 0.004 195); --surface: oklch(100% 0 0); --surface-2: oklch(95.5% 0.006 195);
--text: oklch(23% 0.014 255); --text-muted: oklch(48% 0.014 255); --border: oklch(88% 0.008 195);
--accent: oklch(46% 0.09 195); --accent-strong: oklch(37% 0.09 195);
--accent-tint-bg: oklch(93% 0.03 195); --accent-tint-text: oklch(30% 0.08 195);
--accent2: oklch(55% 0.14 70); --accent2-tint-bg: oklch(93% 0.05 70); --accent2-tint-text: oklch(35% 0.12 70);
--danger: oklch(48% 0.16 25); --danger-tint: oklch(93% 0.04 25);
--shadow: 0 1px 2px oklch(20% 0 0 / 0.06), 0 2px 8px oklch(20% 0 0 / 0.05);
```

**Dusk**
```
--bg: oklch(27% 0.013 255); --surface: oklch(32% 0.014 255); --surface-2: oklch(37% 0.014 255);
--text: oklch(92% 0.006 195); --text-muted: oklch(62% 0.01 255); --border: oklch(40% 0.014 255);
--accent: oklch(68% 0.09 195); --accent-strong: oklch(76% 0.08 195);
--accent-tint-bg: oklch(35% 0.05 195); --accent-tint-text: oklch(84% 0.05 195);
--accent2: oklch(68% 0.12 70); --accent2-tint-bg: oklch(37% 0.08 70); --accent2-tint-text: oklch(84% 0.06 70);
--danger: oklch(66% 0.14 25); --danger-tint: oklch(37% 0.08 25);
--shadow: 0 3px 12px oklch(0% 0 0 / 0.35);
```

**Night**
```
--bg: oklch(19% 0.012 255); --surface: oklch(24% 0.014 255); --surface-2: oklch(29% 0.014 255);
--text: oklch(93% 0.006 195); --text-muted: oklch(65% 0.01 255); --border: oklch(33% 0.014 255);
--accent: oklch(72% 0.09 195); --accent-strong: oklch(80% 0.08 195);
--accent-tint-bg: oklch(30% 0.05 195); --accent-tint-text: oklch(85% 0.05 195);
--accent2: oklch(72% 0.12 70); --accent2-tint-bg: oklch(32% 0.08 70); --accent2-tint-text: oklch(85% 0.06 70);
--danger: oklch(70% 0.14 25); --danger-tint: oklch(32% 0.08 25);
--shadow: 0 4px 16px oklch(0% 0 0 / 0.5);
```

If the target browser/build doesn't support `oklch()` natively (check the project's browser support target), convert each value to hex/rgb at build time — the relative relationships (same hue per role, lightness/chroma steps between Day/Dusk/Night) must be preserved.

## Assets
- `assets/qpaper-logo.jpg` — copied from the existing `frontend/public/images/logo.jpg`. Reuse that existing asset; do not re-export a new one.
- Icons are simple inline SVG line icons (2px stroke, 16×16, `viewBox="0 0 24 24"`) — geometric shapes only (rects, lines, circles), no icon library dependency required, though swapping to the project's existing icon set (`frontend/src/components/icons.tsx`) is preferable if equivalents exist there.

## Files
- `Qpaper Mockups - Enterprise.dc.html` — the full interactive mockup (all 5 screens + live Day/Dusk/Night switching + a mockup-only top toolbar for navigating between screens, which is NOT part of the design — omit it from the real app).
- `screenshots/` — static reference captures: `01-login-day`, `02-dashboard-day`, `03-masters-day`, `04-reports-day`, `05-settings-day`, `06-settings-night`, `07-dashboard-night`.
