import { useRef, type KeyboardEvent } from 'react';
import { insideMath, isSchemeKey, nativeDigit, transliterate, type Keyboard } from '../utils/indicTransliterate';

interface Props {
  value: string;
  onChange: (value: string) => void;
  /** The script being typed; ENGLISH types as normal. */
  keyboard: Keyboard;
  /** Type digits as १२३ / ૧૨૩ (never inside $…$ maths). */
  nativeDigits: boolean;
  /** Ctrl+Space — switch between this keyboard and English. */
  onToggleEnglish: () => void;
  multiline?: boolean;
  rows?: number;
  ariaLabel?: string;
}

/** The word being typed: where it starts, the English letters typed so far, and what they became. */
interface Word {
  start: number;
  roman: string;
  out: string;
}

/**
 * A text box that types an Indian script phonetically (see indicTransliterate). Only the word at
 * the caret is converted, live, as it is typed — Backspace removes its last English letter, so
 * "prashn" ← back to "prash" behaves as expected. Moving the caret, a space or punctuation ends
 * the word; text elsewhere — and anything inside $…$ maths — is edited normally.
 */
export default function IndicTextField({
  value, onChange, keyboard, nativeDigits, onToggleEnglish, multiline, rows, ariaLabel,
}: Props) {
  const ref = useRef<HTMLInputElement & HTMLTextAreaElement>(null);
  const word = useRef<Word | null>(null);

  // Works on the box's live text, not the last rendered value: keys can arrive faster than React
  // re-renders, and a stale copy would drop the character typed just before.
  const replace = (el: HTMLInputElement | HTMLTextAreaElement, from: number, to: number, text: string) => {
    const next = el.value.slice(0, from) + text + el.value.slice(to);
    el.value = next;
    el.setSelectionRange(from + text.length, from + text.length);
    onChange(next);
  };

  const handleKeyDown = (e: KeyboardEvent<HTMLInputElement | HTMLTextAreaElement>) => {
    if (e.ctrlKey && (e.key === ' ' || e.code === 'Space')) {
      e.preventDefault();
      word.current = null;
      onToggleEnglish();
      return;
    }
    const el = ref.current;
    if (keyboard === 'ENGLISH' || !el || e.metaKey || e.ctrlKey || e.altKey || e.nativeEvent.isComposing) {
      word.current = null;
      return;
    }
    const text = el.value;
    const selStart = el.selectionStart ?? text.length;
    const selEnd = el.selectionEnd ?? selStart;
    // Inside $…$ maths everything is typed as is — the maths is written in English letters.
    if (insideMath(text.slice(0, selStart))) {
      word.current = null;
      return;
    }
    const current = word.current;
    const continuing = current !== null && selStart === selEnd && selStart === current.start + current.out.length
      && text.slice(current.start, selStart) === current.out;

    if (e.key === 'Backspace') {
      if (continuing && current.roman.length > 0) {
        e.preventDefault();
        const roman = current.roman.slice(0, -1);
        const out = transliterate(roman, keyboard);
        replace(el, current.start, selStart, out);
        word.current = roman ? { start: current.start, roman, out } : null;
      } else {
        word.current = null;
      }
      return;
    }

    if (isSchemeKey(e.key)) {
      e.preventDefault();
      // Capitals mean something here (d = द, D = ड), so a letter's case comes from Shift alone and
      // Caps Lock is ignored — Mac and Windows combine Caps Lock with Shift differently.
      const key = /^[A-Za-z]$/.test(e.key) ? (e.shiftKey ? e.key.toUpperCase() : e.key.toLowerCase()) : e.key;
      const start = continuing ? current.start : selStart;
      const roman = (continuing ? current.roman : '') + key;
      const out = transliterate(roman, keyboard);
      replace(el, start, continuing ? selStart : selEnd, out);
      word.current = { start, roman, out };
      return;
    }

    word.current = null;
    if (nativeDigits && /^[0-9]$/.test(e.key)) {
      e.preventDefault();
      replace(el, selStart, selEnd, nativeDigit(e.key, keyboard));
    }
  };

  const common = {
    ref,
    value,
    'aria-label': ariaLabel,
    onChange: (e: { target: { value: string } }) => {
      word.current = null;
      onChange(e.target.value);
    },
    onKeyDown: handleKeyDown,
    onMouseDown: () => {
      word.current = null;
    },
    onBlur: () => {
      word.current = null;
    },
    lang: keyboard === 'GUJARATI' ? 'gu' : keyboard === 'MARATHI' ? 'mr' : keyboard === 'SANSKRIT' ? 'sa' : keyboard === 'HINDI' ? 'hi' : 'en',
  };
  return multiline ? <textarea rows={rows ?? 3} {...common} /> : <input {...common} />;
}
