const DEFAULT_PAGE_SIZES = [25, 50, 100, 200];

interface Props {
  /** 0-based index of the page being shown. */
  page: number;
  pageSize: number;
  pageSizes?: number[];
  totalElements: number;
  totalPages: number;
  /** How many rows the current page holds (for the "1–50 of 187" text). */
  shown: number;
  disabled?: boolean;
  onPageChange: (page: number) => void;
  onPageSizeChange: (size: number) => void;
}

/** First / Previous / Next / Last buttons, "Page X of Y", and a rows-per-page choice. */
export default function Pager({
  page,
  pageSize,
  pageSizes = DEFAULT_PAGE_SIZES,
  totalElements,
  totalPages,
  shown,
  disabled = false,
  onPageChange,
  onPageSizeChange,
}: Props) {
  const first = totalElements === 0 ? 0 : page * pageSize + 1;
  const last = page * pageSize + shown;
  const atStart = page <= 0;
  const atEnd = page >= totalPages - 1;

  return (
    <div className="pager">
      <span className="pager__info">
        {first}–{last} of {totalElements.toLocaleString()}
      </span>
      <button type="button" className="login-form__toggle-password" onClick={() => onPageChange(0)} disabled={disabled || atStart}>
        « First
      </button>
      <button type="button" className="login-form__toggle-password" onClick={() => onPageChange(page - 1)} disabled={disabled || atStart}>
        ‹ Previous
      </button>
      <span className="pager__info">
        Page {totalPages === 0 ? 0 : page + 1} of {totalPages.toLocaleString()}
      </span>
      <button type="button" className="login-form__toggle-password" onClick={() => onPageChange(page + 1)} disabled={disabled || atEnd}>
        Next ›
      </button>
      <button
        type="button"
        className="login-form__toggle-password"
        onClick={() => onPageChange(totalPages - 1)}
        disabled={disabled || atEnd}
      >
        Last »
      </button>
      <label className="pager__size">
        <span>Rows per page</span>
        <select value={pageSize} onChange={(e) => onPageSizeChange(Number(e.target.value))} disabled={disabled}>
          {pageSizes.map((n) => (
            <option key={n} value={n}>
              {n}
            </option>
          ))}
        </select>
      </label>
    </div>
  );
}
