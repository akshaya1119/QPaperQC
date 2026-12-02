/** Any Unicode decimal digit (Devanagari १, Gujarati ૧, …) as its ASCII digit. */
export function asciiDigits(text: string): string {
  return text.replace(/\p{Nd}/gu, (d) => {
    const cp = d.codePointAt(0)!;
    // Unicode lays each script's digits 0–9 out consecutively; find this one's zero.
    for (let zero = cp; zero > cp - 10; zero--) {
      if (!/\p{Nd}/u.test(String.fromCodePoint(zero - 1))) return String(cp - zero);
    }
    return d;
  });
}

/**
 * The key two question numbers are compared by — mirrors the backend's
 * ExtractionConsistencyCheck.numberKey. "१" = "1"; "Q5", "05." and "5" are the same number; a
 * number carrying a section label ("प्र.१ अ) 1" on a sectioned paper) keys as "label#number", so
 * questions only compare within their own section.
 */
export function numberKey(questionNumber: string): string {
  const value = asciiDigits(questionNumber).trim();
  const sectioned = /^(.*[^\d\s])\s*(\d{1,4})\s*[.)]?$/su.exec(value);
  if (sectioned && (/\d/.test(sectioned[1]) || /[()]/.test(sectioned[1]))) {
    return `${sectioned[1].replace(/\s+/g, '')}#${parseInt(sectioned[2], 10)}`;
  }
  const digits = value.replace(/\D/g, '');
  if (!digits) return value;
  const parsed = parseInt(digits, 10);
  return Number.isNaN(parsed) ? digits : String(parsed);
}
