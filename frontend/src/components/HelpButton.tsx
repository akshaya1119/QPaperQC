import { useState } from 'react';
import { SCREEN_HELP } from '../help/screenHelp';
import './HelpButton.css';

/**
 * The ⓘ next to a screen's (or Masters tab's) title: opens a short explanation of what the screen
 * is for and how to use it. Renders nothing for a key without help text.
 */
export default function HelpButton({ topicKey }: { topicKey: string }) {
  const [open, setOpen] = useState(false);
  const topic = SCREEN_HELP[topicKey];
  if (!topic) return null;

  return (
    <>
      <button
        type="button"
        className="help-button"
        title={`What is "${topic.title}" for?`}
        aria-label={`About ${topic.title}`}
        onClick={() => setOpen(true)}
      >
        i
      </button>
      {open && (
        <div className="modal-backdrop" onClick={() => setOpen(false)}>
          <div className="modal" role="dialog" aria-label={topic.title} onClick={(e) => e.stopPropagation()}>
            <div className="modal__header">
              <h2>{topic.title}</h2>
              <button type="button" className="modal__close" onClick={() => setOpen(false)} aria-label="Close">
                ×
              </button>
            </div>
            <div className="modal__section help-content">
              <p>{topic.purpose}</p>
              {topic.steps && topic.steps.length > 0 && (
                <>
                  <h3>How to use it</h3>
                  <ol>
                    {topic.steps.map((step) => (
                      <li key={step}>{step}</li>
                    ))}
                  </ol>
                </>
              )}
              {topic.notes && topic.notes.length > 0 && (
                <>
                  <h3>Good to know</h3>
                  <ul>
                    {topic.notes.map((note) => (
                      <li key={note}>{note}</li>
                    ))}
                  </ul>
                </>
              )}
            </div>
          </div>
        </div>
      )}
    </>
  );
}
