# Excel Generator — Structured Data → Downloadable .xlsx

> Scope: this document specifies the **second half** of the "PDF → Excel"
> feature — turning a list of extracted question rows (see
> `question-extractor.md` §9 for the exact input contract) into a formatted,
> equation-aware `.xlsx` workbook. This stage is intentionally decoupled from
> where the rows came from: it accepts the same `QuestionRow[]` shape whether
> those rows just came fresh off a Gemini extraction call, or were reloaded
> from the database for an already-persisted extraction (see §7 for exactly
> how to do that reload). Nothing in this spec talks to an LLM or a PDF.

---

## 1. Purpose & Input Contract

**Input:** `List<QuestionRow>` + a base name (used as the sheet name and the
download filename stem).

```
QuestionRow {
  questionNumber: string
  language: string | null   // "ENGLISH" | "HINDI" | null
  question: string           // may contain inline LaTeX math as $...$ or \(...\)
  options: string[]
  correctAnswer: string | null   // NOT written to the workbook — see §3
}
```

**Output:** raw `.xlsx` bytes (in-memory, streamed back as a file download —
no temp files on disk).

**Filename convention:** `<original-base-name>-questions.xlsx`, served as
`Content-Disposition: attachment`. MIME type:
`application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`. If the
filename contains any non-ASCII character, the `Content-Disposition` header
must declare `filename*=UTF-8''...` (RFC 5987 encoding) rather than a bare
`filename=...` — otherwise older HTTP client/header stacks fall back to a
legacy `=?UTF-8?Q?...?=` encoded-word form that some browsers mis-render.
Plain-ASCII filenames should use the simple `filename=...` form (no need for
the UTF-8 variant, and it's a strictly worse fallback if the tooling doesn't
need it).

---

## 2. Workbook Structure

### 2.1 Single-language vs. bilingual layout

- Detect whether the row set is bilingual by checking whether **both**
  `language == "ENGLISH"` rows and `language == "HINDI"` rows are present
  (case-insensitive compare). If only one language is present (or `language`
  is null throughout), use the single-language layout.
- **Single-language layout:** one row per question, one 3+N-column block:
  `Q. No. | Language | Question | Option 1 | Option 2 | ... | Option N`.
- **Bilingual layout:** the English and Hindi versions of the *same* question
  are written **side by side on one spreadsheet row**, as two back-to-back
  blocks of the same shape: `[English block][Hindi block]`. This means the
  sheet has `2 * (3 + N)` columns, and half the number of data rows compared
  to a naive one-row-per-QuestionRow dump.
- `N` (option column count) = the max number of options across all rows,
  with a floor of 4 (so a sparse/malformed extraction still gets 4 option
  columns rather than 0 or 1).
- There is **no "Correct Answer" column** in the output — `correctAnswer` is
  part of the data model but deliberately not surfaced in this workbook
  format (it exists for other consumers, e.g. answer-key tooling).

### 2.2 Bilingual pairing logic

Rows must be paired by question number, independent of formatting
differences like `"1"` vs `"01"`:

```
pairKey(questionNumber):
    digits = strip all non-digit characters from questionNumber
    return digits.isEmpty() ? questionNumber.trim() : String(parseInt(digits))
    # i.e. "1", "01", " 1 " all normalize to the same key "1";
    # a non-numeric label (rare) falls back to its trimmed literal form.
```

- Walk the row list once, bucketing each row into an `english` map or a
  `hindi` map keyed by `pairKey(questionNumber)` (first-seen wins per key —
  `putIfAbsent` semantics, so a duplicate/malformed second row for the same
  number doesn't silently overwrite a good one), while recording key
  first-seen order in a separate ordered list (do this bucketing in a single
  pass over the original row order so the final sheet order matches the
  *first appearance* of each question number in the source, not an
  alphabetic/numeric re-sort).
- Emit one sheet row per key, in that first-seen order: `[english.get(key)]`
  block, then `[hindi.get(key)]` block.
- **If one side is missing** for a given key (e.g. no Hindi counterpart was
  extracted for question 7), leave that entire block's cells blank — do
  **not** skip the row or collapse the columns. This makes missing
  translations visually obvious to a human reviewer rather than silently
  disappearing.

### 2.3 Question-number formatting

Zero-pad purely numeric question numbers to 2 digits for display
(`"1" → "01"`, `"12" → "12"`); leave any non-numeric question-number label
completely untouched. This is a **display-only** transform applied when
writing the cell — the pairing key (§2.2) is computed from the *original*
unpadded value, so padding never affects pairing correctness.

### 2.4 Header row & column layout

Header cells, per block, left to right:
`Q. No. | Language | Question | Option 1 | Option 2 | ... | Option N`

Column widths (Excel width units = 1/256 of a character):
- `Q. No.`: ~8.5 chars
- `Language`: ~12.5 chars
- `Question`: 60 chars
- each `Option i`: 30 chars

Apply the same block-width pattern twice (once per side) for bilingual
sheets, at the appropriate starting column offset.

### 2.5 Sheet-level formatting

- **Header row style:** bold white font, solid dark-blue fill, centered
  horizontally and vertically, thin border on all four sides of every cell.
- **Body cell style:** wrap text on, top-vertical-align, thin border on all
  four sides.
- **Freeze pane:** freeze row 1 (the header) so it stays visible while
  scrolling.
- **Auto-filter:** applied over the full used range (`0,0` to
  `lastDataRow, totalCols-1`) — but only if there is at least one data row;
  guard against applying an auto-filter to a header-only sheet, and guard
  the total column count against Excel/POI's known quirks with very wide
  (255+) auto-filter ranges (not a concern at this schema's realistic column
  counts, but validate `totalCols > 0` defensively regardless).
- **Sheet name:** derived from the caller-supplied base name, sanitized for
  Excel's sheet-name rules — strip/replace any of `\ / ? * [ ] :` with a
  space, trim, and truncate to Excel's 31-character sheet-name limit. Fall
  back to a generic name (e.g. `"Questions"`) if the sanitized result is
  blank.

---

## 3. Equation Image Embedding

This is the most involved part of generation: cells containing inline LaTeX
math (delimited `$...$` or `\(...\)`, as emitted by the extraction stage —
see `question-extractor.md` §5.2/§6.1) are, where feasible, replaced with a
**rendered PNG image of the typeset formula** embedded directly in the cell,
rather than left as raw LaTeX source text. This step runs **after** the full
grid (all rows/columns/styles) has been written, because it needs the final
column widths to size images correctly.

### 3.1 Why images instead of raw LaTeX text

A grader/reviewer opening the spreadsheet should see `x² + 2x − 1` typeset
properly, not `$x^2 + 2x - 1$` as literal source text. Rendering locally
(no network call to a LaTeX-as-a-service provider) keeps this fast, offline,
and avoids per-request latency/rate limits.

### 3.2 Per-cell decision: image vs. plain text

For every non-empty body cell (skip header row), across all columns:

1. Split the cell's string value into ordered **segments**: alternating
   plain-text runs and math runs, using a regex that matches either
   `$(.+?)$` or `\((.+?)\)` (non-greedy, `DOTALL` so a formula can span
   embedded newlines) and captures the inner content of whichever delimiter
   matched.
2. If the cell has **no** math segment at all, leave it completely
   untouched — skip straight to the next cell.
3. If it has at least one math segment, decide whether to render the **whole
   cell** as a single combined image, by checking two things:
   - **Script support:** every plain-text segment must be renderable by the
     available font set. ASCII is always supported. Additional scripts (e.g.
     Devanagari/Hindi) require a bundled font registered with the math
     typesetting engine specifically for that Unicode block — if any
     character in a text segment falls outside what's registered, **bail out
     of image rendering for this cell entirely** (a script with no font
     renders as blank boxes, which is worse than leaving raw text).
   - **Surrounding-text length budget:** sum the trimmed length of all
     non-math text segments. Only render as an image if that sum is `<=`
     a configurable threshold (default **140** characters). This threshold is
     tuned to cover: a pure formula, a "formula + unit" cell (e.g. `5 $m/s^2$`),
     and a typical single-sentence question stem with one embedded formula —
     while excluding paragraph-length prose, because a long single-line LaTeX
     image scaled down to fit a normal cell width would render illegibly
     tiny.
4. **If both checks pass:** build one combined LaTeX expression for the whole
   cell (§3.3), render it to PNG (§3.4), and anchor it into the cell (§3.5).
   Clear the cell's text value (the image becomes the cell's *only* visible
   content) and attach the original raw text as a **hidden cell comment**
   (§3.6) so the source LaTeX is not lost for any downstream consumer that
   needs to round-trip the data (e.g. re-importing this workbook later, or
   merging it into another document format).
5. **If either check fails, or rendering throws** (invalid/unparseable LaTeX
   — treat as a data error, not a system error): fall back to writing the
   cell as **plain text with the `$...$`/`\(...\)` delimiters stripped**
   (keep the inner content, drop only the delimiter characters) — never leave
   raw, un-rendered `$...$` markup visible to the end user, and never lose
   the content outright.

### 3.3 Building the combined LaTeX expression for a cell

```
combinedLatex(segments):
    result = ""
    for each segment:
        if segment.isMath:
            result += " " + segment.text + " "     # inserted verbatim
        elif segment.text is not blank:
            result += "\text{" + escapeForTextMode(segment.text) + "}"
    return result.trim()
```

`escapeForTextMode` must escape LaTeX-special characters that would otherwise
break or be misinterpreted inside a `\text{...}` group:
`\` → `\textbackslash{}`, `~` → `\textasciitilde{}`,
`^` → `\textasciicircum{}`, and `& % $ # _ { }` → backslash-prefixed
(`\&`, `\%`, `\$`, `\#`, `\_`, `\{`, `\}`).

This produces one self-contained LaTeX string per cell (mixed prose +
formula) that renders as a single coherent image, rather than one image per
formula-fragment scattered across the cell.

### 3.4 Rendering LaTeX → PNG

- Use a local, in-process, pure-code LaTeX math typesetting library (no
  external LaTeX install, no network call) — math-mode subset only (fractions,
  limits, sums, super/subscripts, Greek letters, etc.; not full
  document/text-mode LaTeX).
- Render at a fixed point size tuned for cell-embedding legibility (16pt in
  the reference implementation — larger than a plain document's inline math
  size, since the image will typically be scaled back down to fit the
  column).
- Render on a **white**, opaque background for spreadsheet cells (as opposed
  to a transparent-background render mode, which is only needed for
  compositing onto an already-colored/patterned background elsewhere in the
  system — not applicable here).
- Add a small fixed pixel padding (a few px) around the glyphs on all sides
  so nothing is clipped at the image edge.
- Register any additional non-Latin fonts needed (e.g. a Devanagari TTF
  bundled as a resource) with the typesetting engine **once per process
  lifetime** (a static, thread-safe, double-checked-locking guard) — do not
  re-register on every render call.
- On a parse failure (malformed LaTeX the engine can't typeset), throw a
  distinguishable "invalid LaTeX" error type so the caller (§3.2 step 5) can
  catch specifically that and fall back to text, rather than treating it as a
  fatal error for the whole workbook build.

### 3.5 Anchoring the image into the cell

1. Decode the rendered PNG to read its natural pixel width/height.
2. Compute the target column's width in pixels (minus a small fixed
   horizontal padding, e.g. 4px per side) as the available width.
3. **Scale down only, never up:** if the image is wider than the available
   column width, compute `scale = availableWidthPx / imageWidthPx` and shrink
   proportionally; if it already fits, leave `scale = 1.0` (do not stretch a
   small formula to fill the column).
4. Compute the scaled draw height in pixels, convert to points
   (`heightPx * 0.75` at 96 DPI is the standard px→pt conversion), add a
   small fixed margin, and if that exceeds the row's *current* height, grow
   the row height to fit (never shrink a row that's already taller for other
   reasons — take the max).
5. Add the image as a picture on the sheet's drawing layer, anchored to
   `(column, row)` with a small pixel offset from the cell's top-left corner
   (so it doesn't sit flush against the gridline), using an anchor mode that
   **keeps the image's own size fixed** if the user later resizes rows/columns
   (i.e. "move but don't resize with cell" anchoring) — an equation image
   should never get stretched/distorted by an unrelated column-width change
   made after the fact.
6. Apply the same `scale` factor computed in step 3 to the inserted picture
   object itself.

### 3.6 Preserving the source LaTeX as a hidden comment

After clearing a cell's visible text (because it's now represented by an
image), attach the **original, un-rendered cell value** (the text that still
contains the `$...$` delimiters) as a cell comment:

- Anchor the comment box to roughly the cell's own position (extend 2 rows/
  columns for a reasonable default comment popup size).
- Set the comment's rich text to the original raw value.
- Mark the comment **not visible by default** (hidden until hovered/clicked)
  — it must not visually clutter the sheet.

This step exists specifically so that **this workbook remains a valid input
to any downstream process that consumes the same `QuestionRow`-shaped LaTeX
text** (e.g. re-importing the workbook to regenerate rows, or feeding it into
a different output format entirely) — without it, converting a cell to an
image would be a lossy, one-way operation.

---

## 4. Config Reference

| Setting | Default | Purpose |
|---|---|---|
| render equations (on/off) | `true` | global kill-switch; when `false`, skip §3 entirely and leave all cell text exactly as extracted (including raw `$...$` markup) — useful for debugging/comparison, not intended for normal end-user output |
| equation-max-surrounding-chars | `140` | the per-cell text-length budget from §3.2 step 3; raise it to allow longer question stems to still become single images (at the cost of a smaller/denser resulting image), lower it to be more conservative about what gets image-ified |
| equation render point size | `16pt` | fixed, not currently exposed as a runtime config — a code constant |
| cell horizontal padding | `4px` | fixed, code constant, used both in width-fit computation (§3.5 step 2) and image anchor offset (§3.5 step 5) |

---

## 5. Error Handling & Edge Cases

- **Empty row list:** produce a workbook containing only the header row(s) —
  do not error. (In the reference flow, an empty extraction result is
  actually rejected one layer up, before generation is even attempted — but
  the generator itself should be defensive and not assume a non-empty list.)
- **Rows with `null`/missing options:** pad with blank cells up to the
  computed max-option-column-count; never let a short options list shift
  subsequent columns.
- **Rows with more options than any other row:** they define `N` (the max);
  every other row's trailing option columns for that block are simply blank.
- **Cell content that looks like math but fails to parse:** never throws out
  of the workbook-build call — caught per-cell (§3.2 step 5) and downgraded
  to plain text.
- **Sheet name collisions/invalid characters:** always sanitize (§2.5) —
  never pass a caller-supplied filename straight through to the sheet-name
  API, which throws on invalid characters or names over 31 characters.

---

## 6. Output Assembly Summary (order of operations)

```
1. Create workbook + one sheet (sanitized name).
2. Determine maxOptions (>=4) and bilingual-vs-single layout.
3. Write header row(s) with header style.
4. Write data rows with body style:
     - bilingual: pair by normalized question number, one row per pair,
       missing side left blank.
     - single-language: one row per QuestionRow, in original order.
5. Apply column widths, freeze header row, apply auto-filter over the used range.
6. Walk every body cell and run the equation-image pass (§3) — this is
   strictly the last step, since it depends on final column widths for
   sizing and must not be undone by any later formatting pass.
7. Serialize the workbook to bytes and return.
```

---

## 7. Sourcing Rows From the Database Instead of a Live Extraction

Because this stage's only dependency is the `QuestionRow[]` contract (§1),
regenerating an `.xlsx` for an **already-persisted** extraction (rather than
one that just ran) requires nothing more than mapping the persisted entity
graph back into that same shape:

```
loadRowsForRegeneration(extractionRecordId):
    record = load ExtractionRecord by id (with its questions eager-fetched,
             ordered by their original persisted order — see
             question-extractor.md §9's ordering note: id ascending, NOT
             re-sorted by questionNumber, so bilingual pairing continues to
             see English/Hindi rows for the same number close together in
             source order)
    return record.questions.map(q -> QuestionRow(
        questionNumber = q.questionNumber,
        language        = q.language,
        question        = q.question,
        options         = copy of q.options (already order-preserved via
                           the persisted option-index column),
        correctAnswer   = q.correctAnswer,
    ))
```

Feed that list straight into §6's assembly procedure — it is indistinguishable
from a freshly-extracted list at that point. This is the seam to use if the
target application wants a "re-download Excel for a past run" feature, or
wants to let a reviewer edit persisted question rows in the database before
(re-)generating the spreadsheet — i.e. this is the natural extension point
for "better data controlling" over the extracted data prior to export.

---

*This document is a from-scratch technical specification of Excel-generation
behavior, written for implementation in a new application. It intentionally
excludes any implementation-specific class/package names — see the
originating codebase's `ExcelExportService` and `LatexRenderService` if
cross-referencing against a concrete implementation is useful.*
