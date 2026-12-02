import katex from 'katex';
import { useMemo } from 'react';

// Mirrors the backend's LatexSegmentParser (excel-generator.md §3.2 step 1) — $...$ or \(...\)
// delimited spans are math, everything else is plain text. Unlike the Excel path (which has to
// embed a rendered PNG because POI can't mix scripts in one cell), the browser can place a
// KaTeX-rendered span inline next to native Devanagari/Hindi text with no extra handling needed.
const MATH_PATTERN = /\$(.+?)\$|\\\((.+?)\\\)/gs;

interface Segment {
  text: string;
  isMath: boolean;
  underline: boolean;
}

// Underlining captured at extraction is marked <u>…</u> (e.g. "The boy wants <u>something</u>.") —
// shown as real underlining, never as literal tags.
const UNDERLINE_PATTERN = /<u>(.*?)<\/u>/gs;

function splitMath(value: string, underline: boolean): Segment[] {
  const segments: Segment[] = [];
  let lastEnd = 0;
  for (const match of value.matchAll(MATH_PATTERN)) {
    const start = match.index ?? 0;
    if (start > lastEnd) {
      segments.push({ text: value.slice(lastEnd, start), isMath: false, underline });
    }
    segments.push({ text: match[1] ?? match[2] ?? '', isMath: true, underline });
    lastEnd = start + match[0].length;
  }
  if (lastEnd < value.length) {
    segments.push({ text: value.slice(lastEnd), isMath: false, underline });
  }
  return segments;
}

function splitSegments(value: string): Segment[] {
  const segments: Segment[] = [];
  let lastEnd = 0;
  for (const match of value.matchAll(UNDERLINE_PATTERN)) {
    const start = match.index ?? 0;
    if (start > lastEnd) segments.push(...splitMath(value.slice(lastEnd, start), false));
    segments.push(...splitMath(match[1] ?? '', true));
    lastEnd = start + match[0].length;
  }
  if (lastEnd < value.length) segments.push(...splitMath(value.slice(lastEnd), false));
  return segments;
}

function renderMath(latex: string): string {
  try {
    return katex.renderToString(latex, { throwOnError: false, displayMode: false });
  } catch {
    // Falls back to the raw LaTeX source (no delimiters) rather than losing the content —
    // same "never lose the content outright" principle as the Excel export's fallback.
    return latex;
  }
}

/** Renders text containing inline $...$/\(...\) LaTeX as real typeset math, and <u>…</u> as
 * underlining; plain text passes through untouched. */
export default function MathText({ text }: { text: string | null | undefined }) {
  const segments = useMemo(() => splitSegments(text ?? ''), [text]);

  if (segments.length === 0) {
    return null;
  }

  return (
    <>
      {segments.map((segment, index) => {
        const content = segment.isMath ? (
          <span key={index} dangerouslySetInnerHTML={{ __html: renderMath(segment.text) }} />
        ) : (
          <span key={index}>{segment.text}</span>
        );
        return segment.underline ? <u key={index}>{content}</u> : content;
      })}
    </>
  );
}
