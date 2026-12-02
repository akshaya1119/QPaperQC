import { useMemo, useState } from 'react';
import type { PaperConfigMaster } from '../api/paperConfigs';

interface Props {
  configs: PaperConfigMaster[];
  selectedId: string | null;
  onSelect: (config: PaperConfigMaster) => void;
  onClose: () => void;
}

function paperTypeLabel(value: string): string {
  return value === 'SINGLE'
    ? 'Single'
    : value === 'BILINGUAL'
      ? 'Bilingual'
      : value === 'MIXED'
        ? 'Mixed (multiple languages)'
        : value;
}

/**
 * Error Processing screen's Paper Config selector — a popup rather than an inline panel per the
 * user's explicit spec. Filters are exact-match on the two numeric fields (not a range), and the
 * list is always sorted by code ascending — matches the user's literal wording ("sorted on the
 * basis of code and filter options based on number of response and number of questions").
 * Selecting a row both fires `onSelect` and closes the modal in one click, so the caller doesn't
 * need a separate confirm step.
 */
export default function PaperConfigPickerModal({ configs, selectedId, onSelect, onClose }: Props) {
  const [questionsFilter, setQuestionsFilter] = useState('');
  const [optionsFilter, setOptionsFilter] = useState('');

  const rows = useMemo(() => {
    const questions = questionsFilter.trim() === '' ? null : Number(questionsFilter);
    const options = optionsFilter.trim() === '' ? null : Number(optionsFilter);
    return [...configs]
      .filter((c) => (questions === null ? true : c.numberOfQuestions === questions))
      .filter((c) => (options === null ? true : c.numberOfOptions === options))
      .sort((a, b) => a.code.localeCompare(b.code));
  }, [configs, questionsFilter, optionsFilter]);

  const handleSelect = (config: PaperConfigMaster) => {
    onSelect(config);
    onClose();
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal modal--wide paper-config-picker-modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal__header">
          <h2>Select Paper Config</h2>
          <button type="button" className="modal__close" onClick={onClose} aria-label="Close">
            ×
          </button>
        </div>

        <div className="modal__section">
          <div className="paper-config-picker-modal__filters">
            <label className="login-form__field">
              <span>Number of Questions</span>
              <input
                type="number"
                min={1}
                value={questionsFilter}
                onChange={(e) => setQuestionsFilter(e.target.value)}
                placeholder="Any"
              />
            </label>
            <label className="login-form__field">
              <span>Number of Options</span>
              <input
                type="number"
                min={1}
                value={optionsFilter}
                onChange={(e) => setOptionsFilter(e.target.value)}
                placeholder="Any"
              />
            </label>
          </div>

          {rows.length === 0 ? (
            <p className="group-search-results__empty">No matching paper configs found.</p>
          ) : (
            <div className="paper-config-picker-modal__table-scroll">
              <table className="group-table">
                <thead>
                  <tr>
                    <th>Code</th>
                    <th>Config Name</th>
                    <th># Questions</th>
                    <th># Options</th>
                    <th>Paper Type</th>
                    <th>Field1</th>
                    <th>Field2</th>
                  </tr>
                </thead>
                <tbody>
                  {rows.map((config) => (
                    <tr
                      key={config.paperConfigId}
                      className={
                        'group-table__row--clickable' +
                        (config.paperConfigId === selectedId ? ' paper-config-picker-modal__row--selected' : '')
                      }
                      onClick={() => handleSelect(config)}
                    >
                      <td>{config.code}</td>
                      <td>{config.configName}</td>
                      <td>{config.numberOfQuestions}</td>
                      <td>{config.numberOfOptions}</td>
                      <td>{paperTypeLabel(config.paperType)}</td>
                      <td>{config.field1 ?? '—'}</td>
                      <td>{config.field2 ?? '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
