import { useEffect, useState } from 'react';
import { getAiUsageReport, type AiUsage, type AiUsageReport } from '../api/aiUsage';
import './AiUsageReportPage.css';

/** Midnight at the start of the day `offset` days from today, as a date-and-time box holds it (YYYY-MM-DDTHH:mm). */
function midnight(offset = 0): string {
  const d = new Date();
  d.setDate(d.getDate() + offset);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}T00:00`;
}

const tokens = (n: number) => n.toLocaleString('en-IN');
const usd = (n: number) => `$${n.toLocaleString('en-US', { minimumFractionDigits: 4, maximumFractionDigits: 4 })}`;
const showDay = (iso: string) =>
  new Date(`${iso}T00:00:00`).toLocaleDateString('en-IN', { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric' });

/** The usage columns every table shares. */
function UsageCells({ u }: { u: AiUsage }) {
  return (
    <>
      <td className="ai-usage__num">{tokens(u.calls)}</td>
      <td className="ai-usage__num">{tokens(u.promptTokens)}</td>
      <td className="ai-usage__num">{tokens(u.cachedTokens)}</td>
      <td className="ai-usage__num">{tokens(u.outputTokens)}</td>
      <td className="ai-usage__num">{tokens(u.thinkingTokens)}</td>
      <td className="ai-usage__num">{tokens(u.totalTokens)}</td>
      <td className="ai-usage__num ai-usage__cost">{usd(u.costUsd)}</td>
    </>
  );
}

function UsageHead({ first }: { first: string }) {
  return (
    <thead>
      <tr>
        <th>{first}</th>
        <th className="ai-usage__num">Calls</th>
        <th className="ai-usage__num">Input tokens</th>
        <th className="ai-usage__num">of which cached</th>
        <th className="ai-usage__num">Output tokens</th>
        <th className="ai-usage__num">Thinking tokens</th>
        <th className="ai-usage__num">Total tokens</th>
        <th className="ai-usage__num">Cost (USD)</th>
      </tr>
    </thead>
  );
}

/**
 * Reports → AI Usage: what the AI calls used and cost, in US dollars at list price, to compare
 * with the AI service's own billing. Recording started when this screen was added.
 */
export default function AiUsageReportPage() {
  // The whole of today by default: from midnight to the next midnight (To is not included).
  const [fromDate, setFromDate] = useState(() => midnight(0));
  const [toDate, setToDate] = useState(() => midnight(1));
  const [report, setReport] = useState<AiUsageReport | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (!fromDate || !toDate) return;
    if (toDate <= fromDate) {
      setError('The To time must be after the From time.');
      return;
    }
    let cancelled = false;
    setError(null);
    setLoading(true);
    getAiUsageReport(fromDate, toDate)
      .then((r) => !cancelled && setReport(r))
      .catch(() => !cancelled && setError('Could not load AI usage for these dates.'))
      .finally(() => !cancelled && setLoading(false));
    return () => {
      cancelled = true;
    };
  }, [fromDate, toDate]);

  const total = report?.total;

  return (
    <div className="ai-usage">
      <div className="ai-usage__filters">
        <label className="login-form__field">
          <span>From</span>
          <input type="datetime-local" value={fromDate} onChange={(e) => setFromDate(e.target.value)} />
        </label>
        <label className="login-form__field">
          <span>To (not included)</span>
          <input type="datetime-local" value={toDate} onChange={(e) => setToDate(e.target.value)} />
        </label>
        <div className="ai-usage__quick">
          <button type="button" className="ai-usage__quick-btn" onClick={() => { setFromDate(midnight(0)); setToDate(midnight(1)); }}>
            Today
          </button>
          <button type="button" className="ai-usage__quick-btn" onClick={() => { setFromDate(midnight(-1)); setToDate(midnight(0)); }}>
            Yesterday
          </button>
        </div>
        <span className="ai-usage__hint">
          India time. 10:00 to 11:00 covers exactly one hour.{loading ? ' Loading…' : ''}
        </span>
      </div>

      {error && <p className="login-form__error">{error}</p>}

      {total && (
        <div className="ai-usage__kpis">
          <div className="ai-usage__kpi">
            <span className="ai-usage__kpi-kicker">Cost (USD, list price)</span>
            <span className="ai-usage__kpi-value">{usd(total.costUsd)}</span>
            <span className="ai-usage__hint">before tax</span>
          </div>
          <div className="ai-usage__kpi">
            <span className="ai-usage__kpi-kicker">AI calls</span>
            <span className="ai-usage__kpi-value">{tokens(total.calls)}</span>
          </div>
          <div className="ai-usage__kpi">
            <span className="ai-usage__kpi-kicker">Input tokens</span>
            <span className="ai-usage__kpi-value">{tokens(total.promptTokens)}</span>
            <span className="ai-usage__hint">{tokens(total.cachedTokens)} cached</span>
          </div>
          <div className="ai-usage__kpi">
            <span className="ai-usage__kpi-kicker">Output + thinking tokens</span>
            <span className="ai-usage__kpi-value">{tokens(total.outputTokens + total.thinkingTokens)}</span>
            <span className="ai-usage__hint">{tokens(total.thinkingTokens)} thinking</span>
          </div>
        </div>
      )}

      {report && (
        <>
          <section className="ai-usage__card">
            <h3>Prices applied</h3>
            {report.models.length === 0 ? (
              <p className="group-search-results__empty">No AI calls recorded in these dates.</p>
            ) : (
              <ul className="ai-usage__prices">
                {report.models.map((m) => (
                  <li key={m.model}>
                    <strong>{m.model}</strong>{' '}
                    {m.price
                      ? `— per million tokens: input $${m.price.input}, cached input $${m.price.cachedInput}, output and thinking $${m.price.output}`
                      : '— no price known for this model; its cost shows as $0'}
                  </li>
                ))}
              </ul>
            )}
            <p className="ai-usage__hint">
              Token counts are the ones the AI service sends back with each answer (what it bills on). Not included: tax,
              and calls cut off part-way (a timed-out answer that was retried). Recording started when this report was added.
            </p>
          </section>

          {report.days.length > 0 && (
            <section className="ai-usage__card">
              <h3>By day</h3>
              <div className="ai-usage__scroll">
                <table className="group-table">
                  <UsageHead first="Day" />
                  <tbody>
                    {report.days.map((d) => (
                      <tr key={d.day}>
                        <td>{showDay(d.day)}</td>
                        <UsageCells u={d.usage} />
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </section>
          )}

          {report.purposes.length > 0 && (
            <section className="ai-usage__card">
              <h3>By purpose</h3>
              <div className="ai-usage__scroll">
                <table className="group-table">
                  <UsageHead first="Purpose" />
                  <tbody>
                    {report.purposes.map((p) => (
                      <tr key={p.purpose}>
                        <td>{p.purpose}</td>
                        <UsageCells u={p.usage} />
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </section>
          )}

          {report.manuscripts.length > 0 && (
            <section className="ai-usage__card">
              <h3>By manuscript</h3>
              <div className="ai-usage__scroll">
                <table className="group-table">
                  <UsageHead first="Manuscript" />
                  <tbody>
                    {report.manuscripts.map((m) => (
                      <tr key={m.transactionId ?? 'none'}>
                        <td>
                          {m.manuscriptName ?? (m.transactionId ? 'Deleted manuscript' : 'Not linked to a manuscript')}
                          {m.transactionId && <div className="ai-usage__hint">{m.transactionId}</div>}
                        </td>
                        <UsageCells u={m.usage} />
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </section>
          )}
        </>
      )}
    </div>
  );
}
