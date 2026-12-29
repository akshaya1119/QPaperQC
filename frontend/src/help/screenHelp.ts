/**
 * What each screen and Masters tab is for, shown behind the ⓘ next to its title. Kept in one file
 * so it is easy to review and update as screens change. Keys: route paths for screens, and
 * "masters:<tab key>" for the Masters tabs.
 */
export interface HelpTopic {
  title: string;
  purpose: string;
  steps?: string[];
  notes?: string[];
}

export const SCREEN_HELP: Record<string, HelpTopic> = {
  '/': {
    title: 'Dashboard',
    purpose: 'Your starting page — a summary of your account and the latest activity.',
    notes: ['"Lock application" is not available yet; it is planned for a future release.'],
  },

  '/masters': {
    title: 'Masters',
    purpose:
      'The reference data the rest of the application relies on — groups, users, programs, subjects, error rules, paper configurations and more. Pick a tab; each tab has its own ⓘ explaining it.',
    notes: ['Every change is recorded in the Transaction Log.'],
  },

  '/receiving-manuscript': {
    title: 'Receiving Manuscript — step 1 of 4',
    purpose: 'Records a new manuscript and its file. Nothing is extracted yet — next, check its pages on Preview Manuscript.',
    steps: [
      'Choose the Program and Subject, enter the Code and the Date of Processing.',
      'Choose the Paper Language: a single language, or "Bilingual / mixed languages" for papers in English + Hindi — also for mixed papers with translated pairs plus single-language sections (Hindi, English, Sanskrit, Urdu…).',
      'Tick "Images for Questions" if questions contain diagrams, so they are cropped during extraction.',
      'Paper Layout: choose "Sectioned" for school-style papers split into sections (प्र.१ अ) / ब) …) where each section has its own instruction and numbers its questions from 1 again — the sections and their instructions are then captured, and questions are numbered with their section (प्र.१ अ) 1).',
      'Attach the manuscript (PDF or image, up to 40 MB) and receive it.',
    ],
    notes: [
      'For a paper covering several subjects, choose the Subject "Multiple" — Relevant Questions and jumbling are then not available for it.',
      'One paper per upload: if a PDF holds two papers (e.g. Social Science and Maths), upload them separately.',
      'File over 40 MB? Shrink it first with Utility → Compress PDF.',
    ],
  },

  '/preview-manuscript': {
    title: 'Preview Manuscript — step 2 of 4',
    purpose: 'Check that every page of a received manuscript is upright, and turn the pages scanned the wrong way before its questions are extracted.',
    steps: [
      'Open a manuscript from the list ("Not previewed" ones still need checking).',
      'The pages are checked automatically; pages that look turned are marked "Looks turned". Click the mark, or "Apply all suggestions", to turn them.',
      'Glance through every page yourself. Use ⟲ / ⟳ under a page to turn it 90° left or right, or click a page to see it large (← / → move between pages).',
      '"Turn all left / right" turns every page; "Undo turns" puts them back as received.',
      'Click "Save manuscript". The turned pages are saved and the manuscript goes on to Digital Typing.',
    ],
    notes: [
      'Digital Typing takes a manuscript only after its preview is saved — even if no page needed turning.',
      'The file as received is kept; extraction and every later screen use the turned pages.',
      'A manuscript can be previewed again until Digital Typing starts on it.',
      'The automatic check is only a suggestion: a page it could not judge (blank, diagram only) is left for you to look at.',
    ],
  },

  '/defining-priority': {
    title: 'Defining Priority — step 3 of 4',
    purpose: 'Ranks the manuscripts waiting in the queue, so Digital Typing picks them up in the right order.',
    steps: ['Set a priority for each waiting manuscript — the lowest number is processed first; equal priorities go in the order received.'],
  },

  '/digital-typing': {
    title: 'Digital Typing — step 4 of 4',
    purpose: 'Claims the next manuscript from the queue and extracts all its questions with AI.',
    steps: [
      'Click "Start Processing" on a manuscript — it is then yours; nobody else can claim it. A manuscript not yet previewed shows "Preview first" instead.',
      'Wait while it is read — the progress bar counts pages read and questions found.',
      'When it is done, check any "Please check" notes (missing questions, possible translation, underlining or bars to verify), review the Question groups, then View or Download the questions.',
    ],
    notes: [
      'Text is typed exactly as printed — never translated.',
      'Passages and shared figures are captured as groups (G1, G2…) so their questions stay together. Use "Edit groups" to fix a group the AI got wrong.',
      'If the AI service has a brief problem while reading (e.g. "the request timed out"), that batch of pages is retried automatically. If the extraction still fails, the manuscript appears under "Extraction failed" below the queue with the reason — click Retry extraction to run it again from the start.',
    ],
  },

  '/error-processing': {
    title: 'Error Processing',
    purpose: 'Runs error-check rules against a typed manuscript and lists every problem they find.',
    steps: [
      'Choose a manuscript, then select its Paper Config (needed by the count and paper-type rules).',
      'Tick the rules to run — click the ⓘ on any rule to see what it checks. Enter a parameter where a rule asks for one.',
      'Select all ticks every rule that applies to the manuscript (Clear all unticks them). Running only some rules replaces just those rules\' earlier results — the other rules\' errors stay as they were.',
      'Click "Run Error Check". Each rule shows its time and errors found as it finishes.',
      'Review the results; download them as Excel or PDF.',
    ],
    notes: ['A rule that does not apply to the manuscript (e.g. Relevant Questions when the Subject is "Multiple") is greyed out.'],
  },

  '/manuscript-qc': {
    title: 'Manuscript QC',
    purpose: 'Reviews a manuscript before it is approved — the whole paper first (Paper QC), then question by question (Question QC).',
    steps: [
      'Search for a manuscript. "Paper status" shows whether any question numbers look missing, "Numbering OK", or "QC Done" once Question QC is complete (every error Fixed or Not an error, and the count passes — the manuscript has gone to Master Content); "Working on it" shows who has it open in Paper QC or Question QC right now. After a search, "Working on it" and "QC Done" update every 30 seconds; Search again to refresh the whole table, including the question counts.',
      'Paper QC: check every question is there and type in any the extraction missed.',
      'Question QC: review each error the latest error check found, question by question.',
      'Corrected copy: download the questions as they stand now — with every Paper QC addition and Question QC correction — as Excel or PDF.',
    ],
    notes: [
      'The order is enforced: Error Processing (a first run puts the manuscript here) → Paper QC until "Numbering OK" → Error Processing again if Paper QC added or renumbered questions → Question QC. Until then the Question QC button is greyed out, with the reason under it.',
      'One person at a time: while someone has a manuscript open in Paper QC or Question QC, anyone else who opens it sees who has it and since when, and their changes are refused. It frees up when that person leaves the screen, or about a minute and a half after their window closes. An Administrator can "Take over" a manuscript someone left open — that person\'s unsaved changes are lost.',
    ],
  },

  '/paper-qc': {
    title: 'Paper QC',
    purpose: 'Checks the whole paper: is every question there? Shows the original manuscript beside the extracted questions, in their printed columns, page by page.',
    steps: [
      'Select the Paper Config — the question count is checked against it.',
      'Each "not found" marker shows where question numbers are missing. Click "+ Add … here" (or "+ Above" / "+ Below" on any question) and type the question and its options exactly as printed; the original jumps to that page.',
      'Click "Save & re-check count". The questions are saved and the "Number of Questions" rule is run; the result is shown straight away.',
      'On a bilingual paper each language is checked on its own: a missing Hindi (or English) copy shows as "only the Hindi copy is missing", and "+ Add" types just that copy.',
      '"Numbers to check" lists question numbers that look misread (e.g. ५०० for 40, or a number that does not match its translation) or out of order. Click "Change to …" or "Move into place" on the question — or the ✎ beside any question number to type a new one. The question then moves to its place, beside its translation.',
    ],
    notes: [
      'Click any question or page title to show that page of the original. Use "Hide" to give the questions the full width, and "Show original manuscript" to bring it back.',
      'Typing Hindi, Marathi, Sanskrit or Gujarati: choose the Keyboard and type in English letters — "prashn" becomes प्रश्न as you type. A word ending in "a" or "i" gets the long sign (ja → जा, dilli → दिल्ली; "ki_" keeps it short: कि). Small and capital letters differ (d = द, D = ड), but a capital first letter is read as small where that makes sense (Kyon → क्यों); Caps Lock is ignored. ख़ / ग़: add Z (khZ, gZ). Ctrl+Space switches to English and back; "Typing chart" lists the letters. Tick "Digits as १२३" to type numbers in the script (maths between $ signs stays as typed).',
      'A question added between two questions of the same passage or figure group joins that group.',
      '✎ Edit on a question rewrites its text and options completely — add or remove options as needed (at least two).',
      'Delete removes a question from the paper completely, with its error-check results. On a translated paper you choose: only this language\'s copy, or both copies. The deleted text is kept in the Transaction Log.',
      'After any change here, run Error Processing again before Question QC.',
      'Not possible after the manuscript is transferred to Master Content. Every change is recorded in the Transaction Log.',
    ],
  },

  '/question-qc': {
    title: 'Question QC',
    purpose: 'Reviews every error the latest error check found, inside the question itself — both languages as printed — beside the original manuscript.',
    steps: [
      'Pick a question on the left (the number in brackets is how many errors are still to fix), or open one from the Questions / Errors list at the bottom.',
      'Click a highlighted word to see its error on the right: what was found, the suggested correction and why.',
      'Edit the correction if needed, then set the status — Open, In review or Fixed. "Fixed & next error" moves straight on.',
      'A false alarm? Click "Not an error & next" — it is closed without changing the question.',
    ],
    notes: [
      'Typing in Hindi, Marathi, Sanskrit or Gujarati (a correction or ✎ Edit question): type in English letters and it turns into the script as you type. Click "Typing chart" beside the box to see what to type for each letter; Ctrl+Space switches to English and back.',
      'Opens only after Paper QC is complete and an error check has run since Paper QC last added or renumbered questions — otherwise it says what to do first.',
      'Filters: Reset (next to "Rule") clears every filter and the search. Click a rule\'s count (e.g. Grammatical Errors 204) to see its sub-categories — Spelling, Punctuation, Capitalisation… — tick the ones to show (or click one name) and only those errors are listed.',
      'Errors list: every error shown is ticked; untick any you don\'t want. "Accept suggestions for N selected" (top right of the list) marks the ticked Open / In review errors Fixed and writes their suggested corrections into the questions, after you confirm. Errors without a suggestion, or whose correction can no longer be written, stay open.',
      'With "Also change the question text when marked Fixed" ticked, Fixed writes the correction into the question (where the detected text appears word for word). It is not possible after transfer to Master Content.',
      'Filters (rule, language, status, severity) and the search narrow the questions and errors shown. "Hide" gives the questions more room; "Show original manuscript" brings the original back.',
      'Every change is listed under History and recorded in the Transaction Log.',
      'When every error is Fixed (or Not an error) and Paper QC\'s question count matches, the whole paper (questions with and without errors) is sent to Master Content automatically — the banner shows what is still to do. After that, questions can no longer be changed.',
    ],
  },

  '/master-content-transfer': {
    title: 'Transfer to Master Content',
    purpose: "Copies a manuscript's current questions (and their question groups) into Master Content — the copy typesetting and jumbling work from.",
    notes: ['After the transfer, question groups can no longer be edited for that manuscript — fix them first.'],
  },

  '/export-idml': {
    title: 'Export to IDML',
    purpose: "Generates an InDesign (IDML) file from a manuscript's Master Content, ready for typesetting and visual QC.",
    steps: [
      'Choose the manuscript (and the row format for a bilingual paper).',
      'Check layout shows how the questions fall on pages: each page takes as many questions as fit by their length — more than the Page Count Master\'s questions per page when they are short, fewer when long — and the spare pages up to Expected Pages become rough work.',
      'Font size can be 8 to 18 pt (12 pt is the standard). If the paper needs more pages than Expected Pages, choose a smaller size and Check layout again, as often as needed; a larger size works the same way when there is room to spare. You can still export over the target after confirming.',
      'Export to IDML. The font size used is remembered for this manuscript.',
    ],
    notes: [
      'A question and all its options always stay on one page. A question taller than a whole page at the chosen size must be fixed with a smaller font size before exporting.',
      'Superscripts and subscripts (O₂, x²) are set as InDesign superscript/subscript, so they show in any font.',
    ],
  },

  '/import-idml': {
    title: 'Import IDML',
    purpose: "Reads back the corrected IDML file after typesetting — its real page count, each question's height and its placed images — so jumbling can work from the final layout.",
    steps: ['Choose the manuscript, attach the corrected IDML file (and any linked image files), preview, then confirm.'],
    notes: [
      'Import the file InDesign exported after visual QC (File → Export → InDesign Markup (IDML)). The file exactly as QPaperQC exported it is refused as "not QCed" — opening it in InDesign is not enough; it must be exported again.',
      'A question and all its options must be on one page. A file where a question is split across pages is refused, naming the question.',
      'The preview shows how many questions are on each page. If the reviewer moved questions between pages, jumbling follows the pages as they are in this file.',
    ],
  },

  '/jumbling': {
    title: 'Question Jumbling',
    purpose: 'Generates the jumbled copies (sets) of a manuscript from its imported IDML.',
    steps: [
      'Choose a logic: reorder pages; reorder pages and the questions within each page; or reorder pages, questions and options.',
      'Enter the positions (e.g. pages 5,4,7) and the number of copies; generate, check the result, then accept and export.',
    ],
    notes: [
      'Not available for manuscripts whose Subject is "Multiple" until a logic for their alternative language sections is decided.',
      'The last content page stays last in every copy — so a short last page never ends up in the middle of the booklet — unless it is at least as full as the Jumbling Master\'s "Last page fill %" of the least-filled other page; the screen says which applies. Rough-work pages are never jumbled. The last page\'s questions can always be reordered within the page.',
      'Pages and their questions follow the IDML imported after visual QC — if the reviewer moved questions between pages, jumbling uses those pages.',
      'A rule may list as many positions as there are (pages that can move, questions on a page, options). Below the rules the screen shows how many different sets they give before the original order comes back, and warns if you ask for more copies than that.',
      'When options are reordered, a question with a pinned option (a phrase listed in Pinned Option Master, such as "All of the above" or "Both (A) and (B)") keeps its options exactly as they are — the question itself still moves. These questions are listed above the mapping.',
    ],
  },

  '/manuscript-log': {
    title: 'Manuscript Log',
    purpose: 'Searches the history of received and processed manuscripts — by who received or processed them, dates, file name and code.',
  },

  '/reports': {
    title: 'Reports',
    purpose: 'An overview of processing and QC performance.',
    notes: ['This page currently shows sample figures only — it is not yet connected to real data.'],
  },

  '/reports/manuscript-status': {
    title: 'Manuscript Status',
    purpose: 'Finds any manuscript by name, received date, processed date, or who received or processed it, and shows where it is in the process.',
  },

  '/reports/ai-usage': {
    title: 'AI Usage',
    purpose: 'Shows what the AI calls used — tokens, as the AI service counted them — and what they cost in US dollars at the list price, to compare with the AI service\'s own billing.',
    steps: [
      'Choose the From and To date and time (India time; the To time itself is not included, so 10:00 to 11:00 is exactly one hour). It starts at the whole of today; Today and Yesterday set whole days.',
      'The cards show the total cost and tokens; the tables split them by day, by purpose (Digital Typing, each error rule, Page orientation) and by manuscript.',
    ],
    notes: [
      'Cost is before tax and counts only answers that came back: an answer cut off part-way and retried is not included.',
      'Recording started when this report was added — earlier dates show nothing.',
    ],
  },

  '/reports/error-report': {
    title: 'Error Report',
    purpose: "Lists every error from each manuscript's latest error check — filter by program, subject, name and run date; choose the columns; export to Excel or PDF.",
  },

  '/transaction-log': {
    title: 'Transaction Log',
    purpose: 'The history of every change to records — who changed what, when, and the old and new values. Search by user, date, type or text.',
  },

  '/settings': {
    title: 'Settings',
    purpose: 'Your appearance (Day / Night / Dusk theme), account details, the automatic sign-out after inactivity, and Integration API Keys for external systems that send manuscripts in.',
  },

  '/utility/compress-pdf': {
    title: 'Compress PDF',
    purpose: 'Shrinks a large scanned PDF (up to 100 MB) so it fits the 40 MB manuscript limit.',
    steps: ['Choose the PDF, click Compress, then download the smaller copy and upload it on Receiving Manuscript.'],
    notes: [
      'Scanned page images are reduced to about 200 DPI; typed text is untouched. Nothing is stored on the server.',
      'If the file cannot be made smaller, the original is returned unchanged.',
    ],
  },

  // ---------------------------------------------------------------- Masters tabs

  'masters:groups': {
    title: 'Groups',
    purpose: 'The organisations (e.g. universities or boards) manuscripts belong to — name, code, contact, address and logo. Programs are attached to a group.',
  },
  'masters:users': {
    title: 'Users',
    purpose: 'Who can sign in, and with which role (Administrator, Operator, Reviewer, Management). Untick Active to stop a user signing in.',
  },
  'masters:session': {
    title: 'Session',
    purpose: 'Examination sessions (name, start and end date) that programs are run in.',
  },
  'masters:exam-type-name': {
    title: 'Exam Type Name',
    purpose: 'The list of names an Examination Type can have.',
  },
  'masters:exam-type': {
    title: 'Examination Type',
    purpose: 'Kinds of examination — name, duration in minutes, marking scheme and negative marking.',
  },
  'masters:program': {
    title: 'Program',
    purpose: 'An examination program — its code and name, the group it belongs to, its session and its exam type. Chosen when receiving a manuscript.',
  },
  'masters:error-rules': {
    title: 'Error Rules',
    purpose: 'The error-check rules offered on Error Processing — their name, severity, display order and your own description.',
    notes: [
      'A rule runs automatically only if its name matches one the application knows; renaming such a rule disconnects its automatic check.',
      'What each rule checks is shown behind its ⓘ on Error Processing.',
    ],
  },
  'masters:pinned-options': {
    title: 'Pinned Options',
    purpose: 'Option texts that must always come last in a question, per language — e.g. "All of the above", "इनमें से कोई नहीं". Used by the Pinned Option rule.',
    notes: ['Matched exactly (ignoring case and surrounding spaces) — add each wording you use as its own entry.'],
  },
  'masters:severity': {
    title: 'Severity',
    purpose: "Severity levels (name and rank) that can be given to error rules; every error a rule finds carries the rule's severity.",
  },
  'masters:paper-config': {
    title: 'Paper Config',
    purpose: 'Describes a paper format — number of questions, options per question, paper type and its languages. Selected when running error checks.',
    notes: [
      'Paper Type: Single (1 language), Bilingual (2), or Mixed (multiple languages) — for Mixed, list every language in Field1, e.g. "Hindi, English, Sanskrit, Urdu".',
      'When question numbers repeat across language options, enter the highest question number as the Number of Questions.',
    ],
  },
  'masters:page-count': {
    title: 'Page Count',
    purpose: 'Typesetting layout per paper format — expected pages, questions per page, and the IDML template files used by Export to IDML.',
    notes: ['Single and Bilingual papers only — there is no layout for mixed papers yet.'],
  },
  'masters:subject': {
    title: 'Subject',
    purpose: 'The subjects a manuscript can be received under. The Subject is what "Relevant Questions" checks questions against.',
    notes: ['A subject named "Multiple" marks a paper spanning several subjects — Relevant Questions and jumbling are then not available for it.'],
  },
  'masters:extraction-config': {
    title: 'Extraction Configuration',
    purpose: 'Coming soon — not available yet.',
  },
  'masters:jumbling-config': {
    title: 'Jumbling Master',
    purpose: 'Settings for Question Jumbling, for the whole organisation.',
    steps: [
      'Last page fill %: the last content page can be part of a page-jumbling rule only when its content is at least this percentage as tall as the least-filled of the other content pages (default 90). Otherwise it always stays last, so a short page never lands in the middle of a booklet.',
    ],
    notes: ['Only an Administrator can change it. Every change is recorded in the Transaction Log.',
      'Page fill is measured from the IDML exported from InDesign after visual QC; for older imports the last page always stays last.'],
  },
  'masters:template-config': {
    title: 'Template Configuration',
    purpose: 'Coming soon — not available yet.',
  },
  '/folio-customization': {
    title: 'Folio & Footer Customization',
    purpose:
      'Designs complete page footers (folios) with custom footer text, auto-incrementing page numbers, series values, automatic or custom catch numbers, and independent odd/even PTO indicators.',
    steps: [
      'Pick a document (or Global / Default Template) and optionally load a saved Folio Preset.',
      'Configure Footer Content, Page Number, Series, Catch Number, and PTO settings (including separate Odd Page PTO and Even Page PTO toggles).',
      'Disable "Same Settings for Odd & Even Pages" to customize Odd and Even layouts, footer text, positions, and alignments independently.',
      'Assign each element to Footer / Bottom Left, Bottom Centre, or Bottom Right and choose Left / Centre / Right alignment — multiple elements in one zone automatically avoid overlap.',
      'Review the live A4 preview using the Odd Page, Even Page, or Spread tabs, then Save Folio Preset, Apply to Current Document, or Apply to All Pages.',
    ],
    notes: [
      'Saved presets can be reused across any manuscript in the application.',
      'Applied folios automatically appear in the Export to IDML live preview for that manuscript.',
    ],
  },

  'masters:template': {
    title: 'Template',
    purpose: 'Coming soon — not available yet.',
  },
};
