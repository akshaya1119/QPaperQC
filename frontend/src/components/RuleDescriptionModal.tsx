import type { ErrorRuleMaster } from '../api/errorRuleMasters';

interface Props {
  rule: ErrorRuleMaster;
  onClose: () => void;
}

/** What a rule checks — opened from the ⓘ button on an Error Processing rule card (or by
 * double-clicking the card). "How this rule works" comes from the rule's code, so it stays accurate;
 * "Notes" is the description an Administrator entered in Error Rule Master. */
export default function RuleDescriptionModal({ rule, onClose }: Props) {
  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal__header">
          <h2>{rule.ruleName}</h2>
          <button type="button" className="modal__close" onClick={onClose} aria-label="Close">
            ×
          </button>
        </div>
        <div className="modal__section rule-description">
          <h3>How this rule works</h3>
          {rule.howItWorks ? (
            rule.howItWorks.split('\n').map((line, i) => <p key={i}>{line}</p>)
          ) : (
            <p>This rule has no automated check yet — it is recorded for manual review only.</p>
          )}
          {rule.description && (
            <>
              <h3>Notes</h3>
              <p>{rule.description}</p>
            </>
          )}
        </div>
      </div>
    </div>
  );
}
