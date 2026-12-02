import { useCallback, useEffect, useState } from 'react';
import { searchTransactionLogs, type TransactionLog } from '../api/transactionLogs';

export interface EntityVersionInfo {
  version: number;
  lastChangedAt: string;
  lastChangedBy: string;
  /** All transaction log entries for this record, newest first. */
  history: TransactionLog[];
}

export interface EntityVersions {
  versions: Record<string, EntityVersionInfo>;
  /** Re-fetches the version map — call after a create/update so a new version shows immediately. */
  refresh: () => void;
}

/**
 * Derives per-record version info (version number, last editor/time, full history)
 * from the transaction log rather than a dedicated masters-versioning schema — every
 * ADD/EDIT already recorded there is one version, so v1 = creation, v2 = first edit, etc.
 * The transaction-log endpoint is Administrator-only, so `enabled` should be gated on
 * that role; other roles simply see no version badges.
 */
export function useEntityVersions(entityType: string, enabled: boolean): EntityVersions {
  const [map, setMap] = useState<Record<string, EntityVersionInfo>>({});

  const load = useCallback(() => {
    if (!enabled) {
      setMap({});
      return;
    }

    searchTransactionLogs({ entityType })
      .then((logs) => {
        const grouped = new Map<string, TransactionLog[]>();
        for (const log of logs) {
          const list = grouped.get(log.recordId) ?? [];
          list.push(log);
          grouped.set(log.recordId, list);
        }

        const result: Record<string, EntityVersionInfo> = {};
        for (const [recordId, entries] of grouped) {
          const sorted = [...entries].sort(
            (a, b) => new Date(b.changedAt).getTime() - new Date(a.changedAt).getTime(),
          );
          result[recordId] = {
            version: sorted.length,
            lastChangedAt: sorted[0].changedAt,
            lastChangedBy: sorted[0].changedByUsername,
            history: sorted,
          };
        }
        setMap(result);
      })
      .catch(() => {
        setMap({});
      });
  }, [entityType, enabled]);

  useEffect(() => {
    load();
  }, [load]);

  return { versions: map, refresh: load };
}
