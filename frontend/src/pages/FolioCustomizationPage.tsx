import { useEffect, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { getEligibleManuscripts, type EligibleManuscript } from '../api/manuscriptQc';
import { getLatestMasterContentBatch } from '../api/masterContent';
import FolioCustomizer, { type FolioDocumentOption } from '../components/FolioCustomizer';

/**
 * Dedicated screen for configuring page footers (folios) against a manuscript's complete designed
 * booklet (real front covers, content pages, rough-work pages, and back covers).
 */
export default function FolioCustomizationPage() {
  const [searchParams] = useSearchParams();
  const initialTransactionId = searchParams.get('transactionId') ?? undefined;
  const [manuscripts, setManuscripts] = useState<EligibleManuscript[]>([]);
  const [readyIds, setReadyIds] = useState<Set<string>>(() => new Set());
  const [readyChecked, setReadyChecked] = useState(false);

  useEffect(() => {
    let cancelled = false;
    getEligibleManuscripts()
      .then(async (list) => {
        if (cancelled) return;
        setManuscripts(list);
        const statuses = await Promise.all(
          list.map(async (m) => {
            try {
              const batch = await getLatestMasterContentBatch(m.transactionId);
              return batch ? m.transactionId : null;
            } catch {
              return null;
            }
          }),
        );
        if (cancelled) return;
        setReadyIds(new Set(statuses.filter((id): id is string => id !== null)));
        setReadyChecked(true);
      })
      .catch(() => {
        if (!cancelled) setReadyChecked(true);
      });
    return () => {
      cancelled = true;
    };
  }, []);

  const documents = useMemo<FolioDocumentOption[]>(() => {
    const mapped = manuscripts.map((m) => {
      const ready = readyIds.has(m.transactionId);
      return {
        transactionId: m.transactionId,
        label: m.manuscriptName,
        sublabel: [m.groupName, m.code, readyChecked && !ready ? 'Not transferred' : null]
          .filter(Boolean)
          .join(' · ') || undefined,
        subjectName: m.subjectName,
        code: m.code,
        ready,
      };
    });
    // Always sort transferred/ready manuscripts first so the first auto-selected booklet has real pages
    mapped.sort((a, b) => Number(Boolean(b.ready)) - Number(Boolean(a.ready)));
    return mapped;
  }, [manuscripts, readyIds, readyChecked]);

  return (
    <FolioCustomizer
      documents={documents}
      documentsReadyChecked={readyChecked}
      initialTransactionId={initialTransactionId}
    />
  );
}
