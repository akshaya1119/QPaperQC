/**
 * Phonetic typing for Indian scripts: English letters in, Devanagari / Gujarati out — "prashn" →
 * प्रश्न, "vidyaarthii" → विद्यार्थी / વિદ્યાર્થી. Rule-based and entirely in the browser (exam text is
 * never sent to an outside typing service), so the same letters always give the same result.
 *
 * The scheme is written once, against Devanagari; Gujarati shares Devanagari's character layout in
 * Unicode (same offsets from the start of its block), so it is a straight shift.
 */

export type Keyboard = 'ENGLISH' | 'HINDI' | 'MARATHI' | 'SANSKRIT' | 'GUJARATI';

export const KEYBOARDS: { value: Keyboard; label: string }[] = [
  { value: 'ENGLISH', label: 'English' },
  { value: 'HINDI', label: 'Hindi' },
  { value: 'MARATHI', label: 'Marathi' },
  { value: 'SANSKRIT', label: 'Sanskrit' },
  { value: 'GUJARATI', label: 'Gujarati' },
];

/** The keyboard for a question's language — English for anything this can't type (e.g. Urdu). */
export function keyboardFor(language: string | null | undefined): Keyboard {
  const match = KEYBOARDS.find((k) => k.value === (language ?? '').toUpperCase());
  return match ? match.value : 'ENGLISH';
}

const VIRAMA = '्';
const NUKTA = '़';

/** Consonants (and ready-made conjuncts), as they are written with the inherent "a". */
const CONSONANTS: Record<string, string> = {
  k: 'क', kh: 'ख', g: 'ग', gh: 'घ', NG: 'ङ',
  ch: 'च', chh: 'छ', Ch: 'छ', j: 'ज', jh: 'झ', NY: 'ञ',
  T: 'ट', Th: 'ठ', D: 'ड', Dh: 'ढ', N: 'ण',
  t: 'त', th: 'थ', d: 'द', dh: 'ध', n: 'न',
  p: 'प', ph: 'फ', b: 'ब', bh: 'भ', m: 'म',
  y: 'य', r: 'र', l: 'ल', L: 'ळ', v: 'व', w: 'व',
  sh: 'श', Sh: 'ष', s: 'स', h: 'ह',
  // With a nukta — R / Rh are the Hindi flapped ड़ / ढ़ (laRkii → लड़की, paRhaai → पढ़ाई).
  // Others take a Z after the letter (khZ → ख़, gZ → ग़); q, z, f are shortcuts for the common ones.
  R: 'ड' + NUKTA, Rh: 'ढ' + NUKTA, q: 'क' + NUKTA, z: 'ज' + NUKTA, f: 'फ' + NUKTA,
  // Shortcuts for common conjuncts (kSh and jNY also work, letter by letter).
  x: 'क' + VIRAMA + 'ष', GY: 'ज' + VIRAMA + 'ञ',
};

/** Vowel → [independent letter, sign after a consonant]. */
const VOWELS: Record<string, [string, string]> = {
  a: ['अ', ''], aa: ['आ', 'ा'], A: ['आ', 'ा'],
  i: ['इ', 'ि'], ii: ['ई', 'ी'], I: ['ई', 'ी'], ee: ['ई', 'ी'],
  u: ['उ', 'ु'], uu: ['ऊ', 'ू'], U: ['ऊ', 'ू'], oo: ['ऊ', 'ू'],
  e: ['ए', 'े'], ai: ['ऐ', 'ै'], o: ['ओ', 'ो'], au: ['औ', 'ौ'],
  O: ['ऑ', 'ॉ'], RR: ['ऋ', 'ृ'],
};

const SIGNS: Record<string, string> = {
  M: 'ं', // anusvara (bindu)
  MM: 'ँ', // chandrabindu
  H: 'ः', // visarga
  _: VIRAMA, // an explicit halant, e.g. at the end of a Sanskrit word
  '|': '।',
  '||': '॥',
};

/** The flapped ड़ / ढ़ never join the next consonant into a conjunct (लड़की, not लड़्की). */
const NON_JOINING = new Set(['R', 'Rh']);

const MAX_TOKEN = 3;

/** Letters this keyboard takes over while typing (everything else is typed as is). */
export function isSchemeKey(key: string): boolean {
  return /^[A-Za-z|_]$/.test(key);
}

/**
 * A capital at the start of a word is usually just sentence case (Kyon, Hai, Raam, Shaam) — read it
 * as the small letter wherever the capital's own letter can't start a word (ं ः ड़ ण ळ) or is
 * rarely meant there (आ ई ऊ, ष, छ). T, D, Th, Dh keep their meaning: टमाटर and डर start with them.
 */
function sentenceCase(roman: string): string {
  if (/^(Sh|Ch)/.test(roman)) return roman[0].toLowerCase() + roman.slice(1);
  if (/^G(?!Y)/.test(roman) || /^[KMHRNLAIU]/.test(roman)) return roman[0].toLowerCase() + roman.slice(1);
  return roman;
}

/** Converts one typed word (English letters) to the keyboard's script. */
export function transliterate(word: string, keyboard: Keyboard): string {
  if (keyboard === 'ENGLISH') return word;
  const roman = sentenceCase(word);
  let out = '';
  let afterConsonant = false; // the next vowel is a sign on this consonant
  let joinable = false; // the next consonant joins this one into a conjunct
  let i = 0;
  while (i < roman.length) {
    let matched = false;
    for (let len = Math.min(MAX_TOKEN, roman.length - i); len > 0 && !matched; len--) {
      const token = roman.slice(i, i + len);
      if (token in CONSONANTS) {
        // Two consonants with no vowel between them join into a conjunct.
        out += (joinable ? VIRAMA : '') + CONSONANTS[token];
        afterConsonant = true;
        joinable = !NON_JOINING.has(token);
      } else if (token in VOWELS) {
        // As people type Hindi, a word ending in "a" or "i" ends in the long sign: ja → जा, raha → रहा,
        // dilli → दिल्ली, while inside a word "a" stays silent (kamal → कमल). A "_" straight after
        // keeps it short (ki_ → कि). Sanskrit keeps the strict reading (deva → देव).
        const rest = roman.slice(i + 1);
        const lengthens = afterConsonant && (token === 'a' || token === 'i') && keyboard !== 'SANSKRIT';
        const keepShort = lengthens && /^_\|*$/.test(rest);
        const long = lengthens && !keepShort && /^\|*$/.test(rest);
        out += afterConsonant ? (long ? (token === 'a' ? 'ा' : 'ी') : VOWELS[token][1]) : VOWELS[token][0];
        if (keepShort) {
          i += 1; // the "_" only marked the vowel short
        }
        afterConsonant = false;
        joinable = false;
      } else if (token === 'Z' && afterConsonant) {
        out += NUKTA; // the dot below the letter just typed: khZ → ख़
      } else if (token in SIGNS) {
        out += SIGNS[token];
        afterConsonant = false;
        joinable = false;
      } else {
        continue;
      }
      i += len;
      matched = true;
    }
    if (!matched) {
      // Caps Lock or an unused capital: read it as the small letter, else keep it as typed.
      const lower = roman[i].toLowerCase();
      if (lower !== roman[i] && (lower in CONSONANTS || lower in VOWELS)) {
        out += (joinable && lower in CONSONANTS ? VIRAMA : '') + transliterate(lower, 'HINDI');
        afterConsonant = lower in CONSONANTS;
        joinable = afterConsonant;
      } else {
        out += roman[i];
        afterConsonant = false;
        joinable = false;
      }
      i += 1;
    }
  }
  return keyboard === 'GUJARATI' ? toGujarati(out) : out;
}

/** The keyboard's own digit (१ / ૧) for an ASCII digit. */
export function nativeDigit(digit: string, keyboard: Keyboard): string {
  if (keyboard === 'ENGLISH' || !/^[0-9]$/.test(digit)) return digit;
  const zero = keyboard === 'GUJARATI' ? 0x0ae6 : 0x0966;
  return String.fromCodePoint(zero + Number(digit));
}

/** True when the caret is inside $…$ maths, where digits must stay 0–9 for the maths to render. */
export function insideMath(textBeforeCaret: string): boolean {
  return ((textBeforeCaret.match(/(?<!\\)\$/g) ?? []).length) % 2 === 1;
}

/** Gujarati's Unicode block mirrors Devanagari's, 0x180 further on; the danda is shared. */
function toGujarati(devanagari: string): string {
  let out = '';
  for (const ch of devanagari) {
    const cp = ch.codePointAt(0)!;
    out += cp >= 0x0900 && cp <= 0x097f && cp !== 0x0964 && cp !== 0x0965 ? String.fromCodePoint(cp + 0x180) : ch;
  }
  return out;
}

/** The typing chart: [what to type, an example word]. */
export const TYPING_CHART: { group: string; rows: [string, string][] }[] = [
  {
    group: 'Vowels',
    rows: [['a', 'a'], ['aa  or  A', 'aa'], ['i', 'i'], ['ii  or  I', 'ii'], ['u', 'u'], ['uu  or  U', 'uu'],
      ['e', 'e'], ['ai', 'ai'], ['o', 'o'], ['au', 'au'], ['O  (as in doctor)', 'O'], ['RR', 'RR']],
  },
  {
    group: 'Consonants',
    rows: [['k  kh  g  gh', 'k kh g gh'], ['ch  chh  j  jh', 'ch chh j jh'], ['T  Th  D  Dh  N', 'T Th D Dh N'],
      ['t  th  d  dh  n', 't th d dh n'], ['p  ph  b  bh  m', 'p ph b bh m'], ['y  r  l  v', 'y r l v'],
      ['sh  Sh  s  h', 'sh Sh s h'], ['L', 'L'], ['NG  NY', 'NG NY'], ['R  Rh', 'R Rh'],
      ['q  z  f', 'q z f'], ['khZ  gZ  (Z adds the dot)', 'khZ gZ'], ['x  GY', 'x GY']],
  },
  {
    group: 'Signs',
    rows: [['M  (bindu)', 'haM'], ['MM  (chandrabindu)', 'haaMM'], ['H  (visarga)', 'duHkh'], ['_  after a consonant (halant)', 'vaak_'],
      ['|   ||', '| ||']],
  },
  {
    group: 'Words',
    rows: [['ja  /  raha  (a word ending in "a" gets ा)', 'ja raha'], ['dilli  (ending in "i" gets ी)', 'dilli'],
      ['ki_  /  kavi_  ("_" keeps the ending short)', 'ki_ kavi_'], ['dar  /  Dar  (small d = द, capital D = ड)', 'dar Dar'],
      ['kamal', 'kamal'], ['Kyon / Hai  (a capital first letter is fine)', 'KyoM Hai'], ['prashn', 'prashn'], ['kyaa', 'kyaa'], ['vidyaarthii', 'vidyaarthii'], ['laRkii', 'laRkii'],
      ['kRRpayaa', 'kRRpayaa'], ['shikShak', 'shikShak']],
  },
];
