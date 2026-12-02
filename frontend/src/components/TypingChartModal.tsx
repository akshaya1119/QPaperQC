import { TYPING_CHART, transliterate, type Keyboard } from '../utils/indicTransliterate';
import './TypingChartModal.css';

const name = (keyboard: Keyboard) => keyboard.charAt(0) + keyboard.slice(1).toLowerCase();

/** What to type for each letter of a keyboard (Hindi, Marathi, Sanskrit, Gujarati) — opened from
 * the "Typing chart" link wherever questions are typed (Paper QC, Question QC). */
export default function TypingChartModal({ keyboard, onClose }: { keyboard: Keyboard; onClose: () => void }) {
  return (
    <div className="modal-backdrop" role="presentation" onClick={onClose}>
      <div className="modal modal--wide" role="dialog" aria-label="Typing chart" onClick={(e) => e.stopPropagation()}>
        <div className="modal__header">
          <h2>Typing chart — {name(keyboard)}</h2>
          <button type="button" className="modal__close" onClick={onClose} aria-label="Close">×</button>
        </div>
        <p className="modal__hint">
          Type in English letters; each word turns into {name(keyboard)} as you type. Capitals matter (t / T, sh / Sh).
          Two consonants with no vowel between them join (pr → प्र). Ctrl+Space switches to English and back.
        </p>
        {TYPING_CHART.map((section) => (
          <div key={section.group} className="typing-chart">
            <span className="typing-chart__group">{section.group}</span>
            <table>
              <tbody>
                {section.rows.map(([typed, example]) => (
                  <tr key={typed}>
                    <td className="typing-chart__keys">{typed}</td>
                    <td lang="hi">{example.split(' ').map((w) => transliterate(w, keyboard)).join('   ')}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ))}
      </div>
    </div>
  );
}
