interface IconProps {
  className?: string;
}

const base = {
  viewBox: '0 0 24 24',
  fill: 'none',
  stroke: 'currentColor',
  strokeWidth: 1.8,
  strokeLinecap: 'round' as const,
  strokeLinejoin: 'round' as const,
};

export function DashboardIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <rect x="3" y="3" width="7.5" height="7.5" rx="1.5" />
      <rect x="13.5" y="3" width="7.5" height="7.5" rx="1.5" />
      <rect x="3" y="13.5" width="7.5" height="7.5" rx="1.5" />
      <rect x="13.5" y="13.5" width="7.5" height="7.5" rx="1.5" />
    </svg>
  );
}

export function GroupsIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <path d="M4 21V6.5a1 1 0 0 1 1-1h6a1 1 0 0 1 1 1V21" />
      <path d="M14 21V10.5a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1V21" />
      <path d="M8 9h1M8 12.5h1M8 16h1" />
      <path d="M2.5 21h19" />
    </svg>
  );
}

export function UsersIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <path d="M19.5 21v-1.8a3.7 3.7 0 0 0-3.7-3.7H8.2a3.7 3.7 0 0 0-3.7 3.7V21" />
      <circle cx="12" cy="7.2" r="3.7" />
    </svg>
  );
}

export function LayersIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <polygon points="12 2.5 2.5 7.5 12 12.5 21.5 7.5 12 2.5" />
      <polyline points="2.5 12 12 17 21.5 12" />
      <polyline points="2.5 16.5 12 21.5 21.5 16.5" />
    </svg>
  );
}

export function SearchIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <circle cx="10.5" cy="10.5" r="6.5" />
      <line x1="20" y1="20" x2="15.3" y2="15.3" />
    </svg>
  );
}

export function MastersIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <rect x="3" y="4" width="18" height="4" rx="1" />
      <rect x="3" y="10" width="18" height="4" rx="1" />
      <rect x="3" y="16" width="18" height="4" rx="1" />
    </svg>
  );
}

export function ReportsIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <line x1="5" y1="20" x2="5" y2="10" />
      <line x1="12" y1="20" x2="12" y2="4" />
      <line x1="19" y1="20" x2="19" y2="14" />
    </svg>
  );
}

export function SettingsIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <circle cx="12" cy="12" r="3.2" />
      <circle cx="12" cy="12" r="8.5" />
    </svg>
  );
}

export function UploadIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <path d="M12 15V4" />
      <path d="M7 8.5 12 3.5 17 8.5" />
      <path d="M4.5 15v3.5a2 2 0 0 0 2 2h11a2 2 0 0 0 2-2V15" />
    </svg>
  );
}

export function LogIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <rect x="4" y="3" width="16" height="18" rx="2" />
      <path d="M8 8h8M8 12h8M8 16h5" />
    </svg>
  );
}

export function LockIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <rect x="4.5" y="10.5" width="15" height="10" rx="2" />
      <path d="M7.5 10.5V7a4.5 4.5 0 0 1 9 0v3.5" />
    </svg>
  );
}

export function ChevronDownIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <polyline points="6 9 12 15 18 9" />
    </svg>
  );
}

export function LogOutIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <path d="M9.5 21H5.8a1.8 1.8 0 0 1-1.8-1.8V4.8A1.8 1.8 0 0 1 5.8 3H9.5" />
      <polyline points="16 17 21 12 16 7" />
      <path d="M21 12H9.5" />
    </svg>
  );
}

export function ExpandIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <polyline points="8 3 3 3 3 8" />
      <polyline points="16 3 21 3 21 8" />
      <polyline points="3 16 3 21 8 21" />
      <polyline points="21 16 21 21 16 21" />
    </svg>
  );
}

export function CollapseIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <polyline points="3 8 8 8 8 3" />
      <polyline points="21 8 16 8 16 3" />
      <polyline points="8 21 8 16 3 16" />
      <polyline points="16 16 16 21 21 21" />
    </svg>
  );
}

export function QcIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <path d="M12 3 4.5 6v6c0 4.6 3.2 7.8 7.5 9 4.3-1.2 7.5-4.4 7.5-9V6L12 3Z" />
      <polyline points="8.5 12 11 14.5 15.5 9.5" />
    </svg>
  );
}

export function PriorityIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <line x1="4" y1="6" x2="20" y2="6" />
      <line x1="4" y1="12" x2="15" y2="12" />
      <line x1="4" y1="18" x2="10" y2="18" />
    </svg>
  );
}

export function TypingIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <rect x="2.5" y="6" width="19" height="13" rx="2" />
      <path d="M6.5 10h.01M10 10h.01M13.5 10h.01M17 10h.01" />
      <path d="M6.5 14h11" />
    </svg>
  );
}

export function PreviewIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <path d="M6 2.5h9L19 6.5v15H6z" />
      <path d="M15 2.5V6.5h4" />
      <path d="M15.5 14.5a3.5 3.5 0 1 1-1-2.5" />
      <path d="M14.8 9.8v2.4h-2.4" />
    </svg>
  );
}

export function ManuscriptIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <path d="M6 2.5h9L19 6.5v15H6z" />
      <path d="M15 2.5V6.5h4" />
      <path d="M9 12h6M9 15.5h6M9 8.5h3" />
    </svg>
  );
}

export function LogsIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <rect x="3.5" y="4" width="17" height="5" rx="1.3" />
      <rect x="3.5" y="10.5" width="17" height="5" rx="1.3" />
      <rect x="3.5" y="17" width="17" height="3" rx="1" />
    </svg>
  );
}

export function ToolsIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <path d="M14.7 6.3a4 4 0 0 0-5.4 5.2L3.5 17.3a1.8 1.8 0 0 0 2.6 2.6l5.8-5.8a4 4 0 0 0 5.2-5.4l-2.6 2.6-2.4-.6-.6-2.4 2.6-2.6Z" />
    </svg>
  );
}

export function CompressIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <path d="M4 14h6v6" />
      <path d="M20 10h-6V4" />
      <path d="M14 10l7-7" />
      <path d="M3 21l7-7" />
    </svg>
  );
}

export function FolioIcon({ className }: IconProps) {
  return (
    <svg {...base} className={className}>
      <rect x="4" y="3" width="16" height="18" rx="2" />
      <line x1="7.5" y1="8" x2="16.5" y2="8" />
      <line x1="7.5" y1="12" x2="14" y2="12" />
      <line x1="7" y1="16.5" x2="17" y2="16.5" strokeDasharray="1.5 1.5" />
      <line x1="7.5" y1="18.5" x2="10.5" y2="18.5" />
      <line x1="13.5" y1="18.5" x2="16.5" y2="18.5" />
    </svg>
  );
}
