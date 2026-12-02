# PDF → Excel Feature: Plain-Language Overview

> This is a non-technical companion to `question-extractor.md` and
> `excel-generator.md`. Read this first for the "what and why"; read the
> other two for the "exactly how" (they're written to be handed to an
> engineer to implement).

## What the feature does

A user uploads a PDF of an exam question paper — even a scanned or flattened
one that has no selectable text — and gets back an Excel file listing every
question and its answer options, neatly formatted, with any math typeset
properly (fractions, exponents, etc. shown as real symbols, not typed-out
LaTeX code). Along the way, the extracted questions are also saved to the
database, so the work isn't lost even after the file is downloaded.

## The two stages

**Stage 1 — Question Extractor (PDF → data → database).**
The PDF is handed to an AI model (Gemini) that *reads it like a person would*
— page by page, visually — and pulls out every question, its options, and
(if marked) the correct answer, in order. It then saves that list to the
database.

**Stage 2 — Excel Generator (data → downloadable file).**
The list of questions (whether just extracted, or pulled back out of the
database later) is turned into a formatted `.xlsx` file: headers, borders,
column widths, and — the fiddly part — any math notation gets rendered as a
small image instead of staying as raw code, so it actually looks like math
when someone opens the file.

These two stages are deliberately independent. Stage 2 doesn't care whether
its input just came from Stage 1 or was loaded back out of the database days
later — which is what makes a future "review and edit before download"
feature possible without rebuilding either stage.

## Why it's built this way (the non-obvious parts)

- **Large papers get split into batches ("chunks") before being sent to the
  AI.** The AI can only produce so much output text per request. A 150-question
  paper sent in one shot risks the response getting cut off partway through —
  silently losing the last several questions. So the PDF is split into groups
  of pages (10 pages per batch by default), each sent as its own request, and
  the results are stitched back together in order. This is safe because a
  single question and all of its options are always printed on one page —
  never split across two.
- **If a batch still comes back cut off, it's automatically split smaller and
  retried** — down to a single page if necessary — rather than accepting a
  partial answer and hoping nobody notices a missing question.
- **Saving to the database never breaks the download.** If the AI extraction
  works but the database save fails for some reason (network blip, whatever),
  the user still gets their Excel file. The database write is a "nice to
  have" layered on top of the main job, not a required step.
- **Math becomes an image, with the original formula kept hidden behind it.**
  Excel doesn't understand LaTeX math notation, so formulas are rendered to
  small pictures and dropped into the cell. But the original formula text is
  kept as a hidden comment on that cell — so if this spreadsheet is ever fed
  into another tool later, the real formula is still recoverable, not just a
  picture.
- **Bilingual papers (English + Hindi) get paired up side by side** on one
  row per question, matched by question number — even if one side prints
  numbers as "1" and the other as "01". If a question is missing its
  translation on one side, that half of the row is left blank rather than
  the whole question disappearing.

## Configuration knobs worth knowing about (all adjustable without code changes)

| Setting | What it controls |
|---|---|
| Pages per batch | How many PDF pages are sent to the AI per request. Lower = safer against cut-off responses on dense papers, but more requests (slower/pricier). |
| Batch concurrency | How many batches run at the same time. Higher = faster overall, but more likely to hit the AI provider's rate limit. |
| Equation image on/off | Whether formulas get turned into images at all — can be switched off to see raw formula text instead, e.g. for debugging. |
| Equation "surrounding text" limit | A formula embedded in a short phrase becomes one image; a formula buried in a long paragraph stays as text (a giant sentence squeezed into one tiny image would be unreadable). |

## Where this leaves room for "better data control"

Since the database already holds every extracted question independently of
the Excel file, a future version of this feature could let a reviewer:
- browse/search/edit extracted questions before generating the spreadsheet,
- re-generate the Excel file for a past extraction without re-uploading the
  PDF or re-running the AI call,
- track extraction history per user/exam rather than treating each upload as
  a one-off, disposable action.

None of that requires touching the AI-extraction logic or the Excel-formatting
logic — it's purely a matter of adding a screen/API in front of the database
records that already exist.

---

*See `question-extractor.md` and `excel-generator.md` in this same folder for
the full technical specification of each stage.*
