# Question Extractor — PDF → Structured Data → Database

> Scope: this document specifies the **first half** of the "PDF → Excel" feature —
> reading a question-paper PDF, extracting every question + its options via
> Gemini, and persisting the result to the database. The **second half**
> (turning stored/extracted rows into a downloadable `.xlsx`) is a separate
> concern, specified in `excel-generator.md`. The two are deliberately
> independent: this stage's only output contract is a list of question rows
> (see "Output Data Model" below) plus a saved DB record — nothing here knows
> about spreadsheets.

---

## 1. Purpose

Given a question-paper PDF (which may be **flattened, scanned, or otherwise
non-editable** — i.e. it may contain no extractable text layer at all), produce
a structured list of every question, its answer options, and (if visibly
marked) its correct answer — in the exact order the questions appear in the
document. Persist that structured result to the database so it is queryable
later without re-running extraction.

Key design goals baked into the logic below:

- **Works on scanned PDFs.** The whole PDF is sent to the LLM as an inline
  binary attachment (not OCR'd/text-stripped first) and read *visually*,
  page-by-page, like a human would.
- **Never silently drops questions on large papers.** A single LLM call has a
  finite output-token budget; a paper with many questions can produce a JSON
  response too large to fit, and the response gets cut off mid-object. This
  system detects that condition and automatically re-splits and retries rather
  than returning a truncated/partial result.
- **Persistence is best-effort and never blocks the primary output.** If the
  extraction succeeds but the DB write fails for any reason, the caller must
  still get their extracted data back; only the persistence step is allowed to
  fail silently (with logging).

---

## 2. End-to-End Flow

```
1. Caller supplies: raw PDF bytes, original file name, paper language
   (ENGLISH | HINDI | BILINGUAL), plus optional free-form metadata fields.
2. Validate the upload (see §3).
3. Split the PDF into page-range chunks (see §4) so each Gemini call's
   response comfortably fits under the model's output-token ceiling.
4. For each chunk (processed with bounded concurrency, results reassembled in
   original page order):
     a. Build the extraction prompt for the configured language (see §5).
     b. Call Gemini with the chunk's PDF bytes attached inline + a JSON
        response schema enforced at the API level (see §5.3).
     c. Parse the JSON response into QuestionRow objects (see §6).
     d. If the response was truncated (hit the token ceiling, or the JSON
        tail is malformed/incomplete), recursively halve the chunk's pages
        and retry each half (see §7) instead of accepting a partial result.
5. Concatenate all chunks' rows, in chunk order, into one flat list.
6. If the list is empty, treat as a failure ("no questions could be
   extracted") rather than persisting/returning nothing silently.
7. Persist the full result to the database (see §8) — failures here are
   caught, logged, and swallowed; they do not affect step 5's return value.
8. Return the row list (and the saved record's id, if persistence succeeded)
   to the caller.
```

---

## 3. Input Validation

Applied before any Gemini call is made:

| Rule | Value |
|---|---|
| File required | reject if missing/empty |
| Max file size | 40 MB |
| Must be a PDF | check `Content-Type == application/pdf` OR filename ends with `.pdf` |
| Paper language | one of `ENGLISH` (default), `HINDI`, `BILINGUAL`; unrecognized/blank values fall back to `ENGLISH` rather than erroring |

---

## 4. PDF Chunking / Batching Strategy (configurable)

### 4.1 Why chunk at all

The extraction prompt asks the model to return **every** question as one JSON
object. For a paper with e.g. 150 questions, the serialized JSON can exceed
the model's max-output-token ceiling, and the API cuts the response off
mid-stream — losing every question after the cut point. Chunking keeps each
individual Gemini call's expected output small enough that this essentially
never happens, and when it does happen anyway (a single chunk is unusually
dense), a separate recovery mechanism (§7) kicks in.

### 4.2 How chunking works

- The PDF is split **on page boundaries** into groups of N pages each
  (`extraction-pages-per-chunk`, configurable, default **10**). Splitting on
  page boundaries is safe because a single question and *all* of its options
  are guaranteed to be printed on one page — so no chunk boundary can ever cut
  a question in half. This means chunk results can simply be **concatenated**
  in order; no de-duplication or stitching logic is needed.
- If the PDF has fewer total pages than the configured chunk size, it is sent
  as a single chunk (no splitting overhead for small papers).
- Splitting is implemented by loading the PDF once, then using a page-range
  splitter to produce N independent, fully valid standalone PDF byte arrays
  (each is a complete PDF file in its own right — this matters because each
  chunk is sent to the LLM as its own inline PDF attachment).

### 4.3 Concurrency (configurable)

- Chunks are extracted **concurrently**, bounded by `extraction-concurrency`
  (configurable, default **3**). Higher = faster wall-clock time for large
  papers, but raises the chance of tripping the LLM provider's per-minute rate
  limit (HTTP 429); the per-call retry logic (§5.4) absorbs occasional
  throttling, so this is a tunable tradeoff, not a correctness concern.
- Regardless of concurrency, **results are reassembled in original chunk
  order** — i.e. use an order-preserving concurrent map/flatMap (not a
  first-finished-first-appended pattern), so question order in the final list
  always matches document order even though the underlying calls raced.
- Each chunk's blocking HTTP call should run on a dedicated worker/elastic
  thread pool, not the request-handling thread, so N concurrent calls don't
  require N request threads.

### 4.4 Config reference

| Property | Default | Meaning |
|---|---|---|
| `gemini.api.extraction-pages-per-chunk` | `10` | Max pages per Gemini call during extraction. Lower if you still see truncation on dense papers; raise to reduce total API calls (and cost) on sparse papers. |
| `gemini.api.extraction-concurrency` | `3` | Max chunk-extraction calls in flight at once. Raise for speed, lower if you hit HTTP 429 rate limiting. |
| `gemini.api.max-output-tokens` | `32768` | Hard ceiling per Gemini call. Applies to every call type (extraction, audits), not just extraction. |

---

## 5. Gemini Extraction Call

### 5.1 Model input shape

Each call sends **the raw PDF bytes** (of that chunk) as an inline base64
attachment alongside a text instruction — *not* pre-extracted/OCR'd text. This
is what makes scanned/flattened PDFs work: the model reads the PDF pages as
images.

Request body (Gemini `generateContent` REST shape):

```json
{
  "system_instruction": { "parts": [ { "text": "<EXTRACTION SYSTEM PROMPT — see 5.2>" } ] },
  "contents": [
    {
      "role": "user",
      "parts": [
        { "text": "Extract every question and its options from the attached PDF." },
        { "inline_data": { "mime_type": "application/pdf", "data": "<base64 PDF bytes>" } }
      ]
    }
  ],
  "generationConfig": {
    "temperature": 0.0,
    "responseMimeType": "application/json",
    "responseSchema": { "...": "see 5.3" },
    "maxOutputTokens": 32768
  }
}
```

Call endpoint: `POST {gemini.api.url}/{gemini.api.model}:generateContent?key={apiKey}`
(e.g. `https://generativelanguage.googleapis.com/v1beta/models/<model>:generateContent?key=...`).

`temperature` is fixed at **0.0** for extraction — this is a transcription
task, not a creative one; determinism matters more than variety.

### 5.2 System prompt — VERBATIM

The base prompt is identical for all languages except one paragraph
(`%LANGUAGE_INSTRUCTION%`) that changes per `paperLanguage`. Reproduce this
exactly (including the OUTPUT / RULES sections — the strictness there is load
bearing: without it, models tend to prepend "Here is the JSON you requested:"
or wrap output in ` ```json ` fences, both of which break naive JSON parsing).

```
You are a precise exam-paper extraction engine. You receive a PDF of an
exam question paper. The PDF may be FLATTENED, SCANNED, or otherwise
non-editable — read it VISUALLY as needed (treat each page as an image).

TASK
----
Extract EVERY question together with ALL of its answer options, in the
exact order they appear in the document.

%LANGUAGE_INSTRUCTION%

OUTPUT — STRICT
---------------
Output ONLY the raw JSON object. NO prose, NO "Here is the JSON", NO
markdown code fences. Your entire response must be exactly one JSON
object and nothing else.

Schema:
{
  "questions": [
    {
      "questionNumber": "<number as printed, e.g. '1'>",
      "language": "ENGLISH" | "HINDI" | null,
      "question": "<full question text on a single line>",
      "options": ["<option 1>", "<option 2>", "<option 3>", "<option 4>"],
      "correctAnswer": "<correct option text or letter if clearly marked, else null>"
    }
  ]
}

RULES
-----
- Preserve the printed order of questions and options.
- Include ALL options for each question (typically 4).
- Transcribe text as printed; do NOT summarise, translate, or invent.
- MATH: transcribe every mathematical or scientific expression as LaTeX
  wrapped in single dollar signs, e.g. "$\frac{1}{2}$",
  "$x^2 + 2x - 1$", "$\lim_{n \to \infty}\frac{1}{n}$". Use $...$
  ONLY for the math itself; keep ordinary words as plain text and do
  NOT wrap whole sentences in $...$. If an option is purely a formula,
  the whole option value should be a single "$...$" expression.
- BLANKS: a fill-in-the-blank line (a run of underscores or a blank gap
  printed in the question) is NOT math — transcribe it as plain
  underscores, e.g. "______", with NO "$...$" delimiters around it.
  Only use "$...$" for genuine mathematical or scientific notation.
- EXPONENTS/SUBSCRIPTS ON NON-MATH WORDS: never emit a "$...$" span
  containing only a bare exponent or subscript with no base, e.g.
  "$^3$" or "$_2$" — this is not valid on its own. If a word (in any
  language) has a printed superscript/subscript digit attached
  (e.g. "side³"), use the actual Unicode superscript/subscript
  character directly in plain text (³ ² ¹ ₂ etc.), never $...$, since
  the base word cannot go inside a LaTeX math span.
- If a field cannot be determined, use null (or an empty list for options).
- If the PDF contains no questions, output exactly: {"questions":[]}
```

`%LANGUAGE_INSTRUCTION%` substitution, by `paperLanguage`:

- **BILINGUAL**:
  ```
  The paper is BILINGUAL: each question appears in English (usually the
  left column) and Hindi (usually the right column). Output TWO entries
  for every question — one with "language":"ENGLISH" containing the
  English text and options, and one with "language":"HINDI" containing
  the Hindi text and options. Both entries share the same questionNumber.
  ```
- **HINDI**: `The paper is HINDI only. Set "language":"HINDI" on every entry.`
- **ENGLISH** (default): `The paper is ENGLISH only. Set "language":"ENGLISH" on every entry.`

User-turn text sent alongside the PDF attachment (constant, not templated):
`"Extract every question and its options from the attached PDF."`

### 5.3 Native structured-output schema (enforced by the API, not just prompted)

In addition to the prompt's own "Schema:" section (belt-and-suspenders — keeps
the model on-format even on providers/fallback paths that ignore
`responseSchema`), pass the schema natively via `generationConfig.responseSchema`
so the provider enforces the JSON shape at the decoding level. This measurably
reduces prose leakage and keeps output compact (more questions fit under the
token budget). **Important:** this constrains *shape*, not *size* — it does
NOT raise the token ceiling, so chunking (§4) remains the actual mechanism
that prevents truncation on large papers.

```json
{
  "type": "OBJECT",
  "properties": {
    "questions": {
      "type": "ARRAY",
      "items": {
        "type": "OBJECT",
        "properties": {
          "questionNumber": { "type": "STRING" },
          "language": { "type": "STRING", "nullable": true },
          "question": { "type": "STRING" },
          "options": { "type": "ARRAY", "items": { "type": "STRING" } },
          "correctAnswer": { "type": "STRING", "nullable": true }
        },
        "propertyOrdering": ["questionNumber", "language", "question", "options", "correctAnswer"],
        "required": ["questionNumber", "question", "options"]
      }
    }
  },
  "required": ["questions"]
}
```

### 5.4 Timeout / retry / backoff

| Property | Default | Meaning |
|---|---|---|
| `gemini.api.timeout-seconds` | `180` | Reactive (per-attempt) timeout for the whole extraction call. |
| `gemini.api.http-timeout-seconds` | `200` | Hard TCP/HTTP-level connect+read+write timeout. **Must be greater than** `timeout-seconds`, or the underlying connection can be torn down before the reactive layer gets a chance to time out cleanly and retry. |
| `gemini.api.max-retries` | `2` | Retries after a retryable failure. |
| connect timeout | `30s` (fixed) | TCP connect timeout, not separately configurable. |

Backoff: exponential, starting at 3s, doubling, capped at 20s between
attempts (i.e. `min(3s * 2^attempt, 20s)`).

Retryable conditions (retry; anything else fails immediately):
- Request timeout (reactive `Mono.timeout`, Netty read/write timeout, generic
  `TimeoutException`)
- Any `IOException` (connection reset, etc.)
- HTTP status `408, 429, 500, 502, 503, 504`

If all retries are exhausted, the call resolves to "no response" and the
caller raises an explicit error (`"Gemini timed out extracting questions
after N retries (waited Xms)."`) rather than silently returning an empty
result — a hard failure here should be visible, unlike a persistence failure.

Buffer sizing note: the HTTP client's in-memory buffer must be large enough
to hold a base64-encoded 40 MB PDF (~54 MB) plus prompt/response — configure
at least ~96 MB max-in-memory-size on the HTTP client, or large PDFs will
fail to serialize.

---

## 6. Response Parsing

1. Parse the raw HTTP response as JSON. If it contains a top-level `"error"`
   key, raise immediately with the provider's error message — don't attempt
   to salvage anything.
2. Read `candidates[0].finishReason`. If it equals `"MAX_TOKENS"`, mark the
   response as **truncated** (see §7) — but still attempt to parse whatever
   text came back, since a prefix of complete questions is still usable.
3. Read the actual text out of `candidates[0].content.parts[0].text`.
4. **Strip wrapper noise defensively** even though the prompt forbids it and
   the schema constrains it — models are not 100% compliant. Use a
   brace/bracket-balanced scanner (not a naive `indexOf("{")`/`lastIndexOf("}")`,
   which breaks the moment a string value itself contains `{` or `}`):
   - Strip any ` ```json ` / ` ``` ` code-fence markers first.
   - Scan forward to the first `{` or `[`.
   - Walk the string tracking nesting depth, while correctly skipping over
     characters inside JSON string literals (respecting `\"` escapes so a
     literal quote inside a string doesn't prematurely end string-tracking).
   - Depth returns to 0 → that's the matching close brace/bracket; slice
     `[start, end]` as the clean JSON payload. If depth never returns to 0
     (the response was cut off mid-structure), return everything from `start`
     onward and let the truncation-recovery step (§7) handle it.
5. Parse the cleaned JSON into the `{"questions": [...]}` shape. If this
   parse fails outright (the tail is malformed because the response was cut
   off mid-object), that also counts as truncated — proceed to recovery
   rather than raising an error, since a partial list of complete questions
   is more useful than nothing.
6. Map each JSON question object → a `QuestionRow` (see §9), applying:
   - `null`/empty-string coercion: blank strings become `null` on scalar
     fields (so downstream consumers can distinguish "not present" cleanly).
   - **Spurious blank-fill math unwrap** (see §6.2) on `question`,
     `correctAnswer`, and every option string, applied *before* the
     auto-delimiting safety net below (see why in §6.2).
   - **LaTeX auto-delimiting safety net** on `question` and every option
     string (see §6.1) — applied even though the prompt asks the model to
     always wrap math in `$...$`, because compliance isn't 100%.

### 6.1 LaTeX auto-delimiting safety net

Models occasionally emit bare LaTeX without the requested `$...$` wrapper
(e.g. `सीमा \lim_{x \to a} \frac{f(x)}{g(x)} तभी ...` — LaTeX with no dollar
signs). Left unwrapped, downstream equation-image rendering (excel-generator.md
§5) treats the whole string as plain text and no equation image is produced.

Apply a heuristic, whitespace-token-based normalizer to every extracted
`question` and `option` string:

- If the string already contains `$` or `\(` anywhere, leave it completely
  untouched (already delimited — this makes the normalizer idempotent and
  safe to re-apply).
- Otherwise, split on spaces and classify each token as:
  - **TEXT** — contains any non-ASCII character (e.g. Devanagari), OR
    contains 2+ Latin letters (a plain word), OR contains any punctuation
    outside `+-*/=<>|,.;:!()` (unrecognized symbol ⇒ treat conservatively as
    text).
  - **MATH** — contains a LaTeX control character (`\ ^ _ { }`), OR is purely
    a digit run, OR contains parentheses, OR is a single Latin letter (a
    bare variable like `x`, `f`, `n`).
  - **WEAK** — pure operator/punctuation token (e.g. a stray `=` or `,`) with
    no letters — ambiguous on its own, resolved by its neighbors (below).
- Grow a contiguous run of MATH/WEAK tokens. Only wrap the run in `$...$` if
  it contains at least one **strong signal** token (one with `\`, `^`, `_`,
  `{`, or `}` — i.e. only wrap when there's real LaTeX *structure* present,
  not just a bare number or single variable, to avoid over-wrapping ordinary
  prose like "in 3 tries").
  - Leading WEAK tokens in the run are emitted outside the wrap (not folded
    in), and trailing WEAK tokens are held out and emitted after the closing
    `$`, so stray punctuation doesn't end up incorrectly inside the math
    delimiters.
- Rejoin all tokens (wrapped runs + untouched tokens) with single spaces.

### 6.2 Spurious blank-fill math unwrap

Despite the prompt's BLANKS rule (§5.2), models occasionally still wrap a
fill-in-the-blank marker in `$...$` as if it were math, e.g. a printed blank
line becomes `"...तत्कालीन गृहमंत्री $______$ यांनी..."`. A bare run of
underscores is not valid math — handed to equation-image rendering
(excel-generator.md §3), it either fails to parse (falls back to plain text
with the delimiters stripped, leaving the underscores) or, worse, gets
interpreted by the LaTeX engine as a chain of empty subscripts.

Before the auto-delimiting safety net (§6.1) runs — since that normalizer is
a no-op once `$` is already present in the string — strip any `$...$` span
whose entire inner content is underscores/whitespace back to plain
underscores: `\$([_\s]+)\$` → `$1`. This must run *first* because §6.1's
`normalize()` short-circuits on seeing a `$`, so it would never get a chance
to fix a mis-delimited (rather than missing) wrapper.

A related case: the model sometimes splits a printed superscript/subscript
digit away from its base word into its own `$...$` span when the base isn't
expressible as LaTeX (e.g. Devanagari "बाजू³" becomes text `"बाजू"` + a
separate math span `"$^3$"`) — despite the prompt's EXPONENTS/SUBSCRIPTS
rule (§5.2). A bare `^3`/`_2` with no base is not valid standalone LaTeX.
Also applied before §6.1, for the same short-circuit reason: convert any
`$...$` span matching `^\{?N}?$` or `_\{?N}?$` (just a caret/underscore plus
digits, optionally braced) to the equivalent Unicode superscript/subscript
digit character(s) in plain text — `$^3$` → `³`, `$_2$` → `₂` — rather than
leaving a bare, ungrounded caret visible or handing invalid LaTeX to the
equation renderer.

---

## 7. Truncation Detection & Recursive Resplitting

This is the mechanism that guarantees a chunk's output is either **complete**
or **explicitly still incomplete and further subdivided** — never silently
partial-and-accepted, except as a last-resort bound (see depth cap below).

**Definition of "truncated"** (either condition triggers recovery):
1. `finishReason == "MAX_TOKENS"` on the Gemini response, OR
2. The JSON payload fails to parse (the tail was cut off mid-object/mid-string).

**Algorithm** (`extractChunkResplitting(pdfBytes, depth)`):

```
result = extractOneChunk(pdfBytes)          # one Gemini call, §5
if not result.truncated:
    return result.rows

pageCount = countPages(pdfBytes)
if pageCount <= 1 or depth >= MAX_RESPLIT_DEPTH (=4):
    # Can't subdivide a single page further, or we've recursed enough times.
    # Accept whatever complete rows were recovered; log that some questions
    # may be missing so the condition is observable, but do not fail the
    # whole request over it.
    return result.rows

half = ceil(pageCount / 2)
subChunkA, subChunkB = splitByPages(pdfBytes, half)   # page-boundary split, §4.2
return extractChunkResplitting(subChunkA, depth+1)
     + extractChunkResplitting(subChunkB, depth+1)
```

Starting from a 10-page chunk, four halvings reach 10 → 5 → 3 → 2 → 1 page,
so `MAX_RESPLIT_DEPTH = 4` comfortably reaches single-page granularity for the
default chunk size. This bound exists purely to guarantee termination (and
cap worst-case API-call fan-out) if a pathological single page still produces
a truncated response.

**Partial-JSON recovery** (used when condition 2 above triggers — the JSON
itself is malformed, not just flagged `MAX_TOKENS`): walk the raw text
character by character tracking brace depth, again respecting string/escape
boundaries, and remember the index of the **last `}` seen while at depth 1**
(i.e. the last fully-closed object directly inside the `"questions"` array).
Whatever comes after that index is a partial, unparseable object-in-progress
— discard it. Truncate the string at that index, append `]}` to close the
array/object, and re-parse. If no complete object was ever found at all,
treat the chunk as having recovered zero rows (an empty array) rather than
erroring — the caller only sees "this chunk/sub-chunk yielded 0 questions",
which is exactly correct.

This same brace-depth-tracking recovery function is shared with the
audit/validation Gemini calls elsewhere in the system (not in scope here) —
it is not extraction-specific.

---

## 8. Persistence (Database)

### 8.1 When it runs, and its failure contract

Persistence runs **once, after all chunks have been extracted and
concatenated** — i.e. once per uploaded PDF, not once per chunk. It is wrapped
in a try/catch that logs and returns `null` on any failure (bad connection,
constraint violation, etc.) **without rethrowing** — the caller's ability to
return the extracted rows to the user must never depend on the DB write
succeeding. If the row list is empty, skip persistence entirely (nothing
useful to store).

### 8.2 Schema (two tables + one collection table)

**`extraction_records`** — one row per extraction run (i.e. per uploaded PDF):

| Column | Type | Notes |
|---|---|---|
| `id` | PK, identity | |
| `file_name` | varchar(512) | original uploaded filename |
| `language` | varchar(64) | display name of the paper language, e.g. `"English Only"`, `"English + Hindi"` — NOT the raw enum name |
| `question_count` | int | `rows.size()` at save time — a denormalized count for cheap listing/reporting without joining the child table |
| `created_by` | varchar(50), nullable | authenticated username, or null if run anonymously |
| `created_at` | timestamp, not null | set on insert (`@PrePersist`), not caller-supplied |
| `field1`..`field6` | varchar(1024) each, nullable | six free-form caller-supplied metadata values (e.g. exam/booklet identifiers) whose concrete meaning is left to the integrating application — treat as opaque strings |

**`extracted_questions`** — one row per extracted question, FK to its parent
`extraction_records` row (`extraction_record_id`), cascade-delete with the
parent (`orphanRemoval`, `CascadeType.ALL` — deleting an extraction record
deletes all of its questions):

| Column | Type | Notes |
|---|---|---|
| `id` | PK, identity | |
| `extraction_record_id` | FK, not null | |
| `question_number` | varchar(32) | as printed, unpadded (padding is an Excel-export-time concern only, see excel-generator.md) |
| `language` | varchar(16), nullable | `"ENGLISH"` / `"HINDI"` / null |
| `question` | varchar(4000) | full question text, LaTeX-delimited per §6.1 |
| `correct_answer` | varchar(1000), nullable | |

**`extracted_question_options`** — child collection table of
`extracted_questions` (`@ElementCollection`, not a separate entity — options
have no independent identity):

| Column | Type | Notes |
|---|---|---|
| `question_id` | FK, not null | |
| `option_index` | int | preserves original printed order (`@OrderColumn`) |
| `option_text` | varchar(2000) | |

### 8.3 Save procedure

```
1. If rows is empty → return null immediately, do not touch the DB.
2. Build ExtractionRecord: fileName, language.displayName, questionCount = rows.size(),
   createdBy = current authenticated username (or null), field1..field6 from caller.
3. For each QuestionRow → build a child ExtractedQuestionRecord (copy questionNumber,
   language, question, options as a fresh mutable list, correctAnswer) and attach it
   to the parent via an addQuestion() helper that also sets the back-reference FK.
4. Save the parent (cascades to children and their options in one transaction).
5. Return the saved record (with generated id) on success; catch+log+return null
   on any exception.
```

Run the whole save inside a single transaction so partial extraction records
(record saved, questions not) can never occur.

---

## 9. Output Data Model (the contract handed to the next stage)

This is the **only** shape the excel-generator (or any other consumer) needs
to know about — it is deliberately decoupled from the persistence entities
above, so an excel-generation step can be fed either freshly extracted rows
*or* rows reloaded from the database, interchangeably:

```
QuestionRow {
  questionNumber: string          // as printed, e.g. "1" — NOT zero-padded here
  language: string | null         // "ENGLISH" | "HINDI" | null
  question: string                // LaTeX math wrapped in $...$
  options: string[]               // in printed order; typically 4 entries
  correctAnswer: string | null    // option text or letter, if visibly marked; else null
}
```

If reconstructing this list from the database instead of from a live
extraction (e.g. a "regenerate Excel for a past extraction" feature), map
each `ExtractedQuestionRecord` row 1:1 into a `QuestionRow`, preserving the
original persisted order (`id` ascending, or an explicit order column if you
add one) — do **not** re-sort by `questionNumber` numerically, since bilingual
papers rely on English/Hindi rows for the same number being adjacent-ish in
source order for correct pairing downstream.

---

## 10. Full Config Reference

| Property | Default | Purpose |
|---|---|---|
| `gemini.api.key` | — | API key. **Must** come from an env var / secret store in any real deployment — never hardcode. |
| `gemini.api.url` | provider endpoint base | e.g. `https://generativelanguage.googleapis.com/v1beta/models` |
| `gemini.api.model` | — | model id, e.g. `gemini-3.5-flash` |
| `gemini.api.timeout-seconds` | `180` | reactive per-call timeout |
| `gemini.api.http-timeout-seconds` | `200` | hard HTTP-level timeout; must exceed the above |
| `gemini.api.max-retries` | `2` | retries on timeout/5xx/429 |
| `gemini.api.max-output-tokens` | `32768` | per-call output cap (shared across all Gemini call types in the system, not extraction-only) |
| `gemini.api.extraction-pages-per-chunk` | `10` | pages per chunk, extraction path only |
| `gemini.api.extraction-concurrency` | `3` | max concurrent chunk calls, extraction path only |
| max upload size | `40MB` | enforced before any processing begins |

---

*This document is a from-scratch technical specification of extraction
behavior, written for implementation in a new application. It intentionally
excludes any implementation-specific class/package names — see the
originating codebase's `GeminiService`, `PdfSplitterService`,
`ExtractionPersistenceService`, and `LatexAutoDelimiter` if cross-referencing
against a concrete implementation is useful.*
