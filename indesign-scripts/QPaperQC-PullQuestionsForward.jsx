//@target indesign
/*
 * QPaperQC — Pull questions forward
 * ---------------------------------
 * For a question paper exported by QPaperQC (one column, bilingual, or two columns).
 *
 * After the font size or line spacing is made smaller in InDesign, pages are left with free space at
 * the bottom, because every page is a separate text box or table (so that a question can never be split
 * across pages). This script moves questions up into that free space, in the same order, page after
 * page:
 *   - a question moves only as a whole (its text, options, image and any heading above it);
 *   - it moves only if it fits completely on the earlier page (or column);
 *   - question numbers do not change (the order does not change).
 * Pages left with no questions at the end are listed, and can be deleted (option in the dialog).
 *
 * How to use
 *   1. Open the exported paper in InDesign (keep a copy of the file first while testing).
 *   2. Window > Utilities > Scripts. Right-click "User" > Reveal in Explorer / Reveal in Finder.
 *      Copy this file into the "Scripts Panel" folder that opens.
 *   3. Double-click "QPaperQC-PullQuestionsForward.jsx" in the Scripts panel, choose the options, OK.
 *   4. Edit > Undo (Ctrl+Z / Cmd+Z) once undoes the whole run.
 *
 * Layouts it understands (as QPaperQC exports them)
 *   - One column:  one text box per question, stacked down the page.
 *   - Bilingual:   one two-column table per page, a question being its rows.
 *   - Two columns: a one-column table down each side of the page (left first, then right).
 *   The older two-column layout with separate boxes is not handled (export the paper again).
 *
 * Passage groups (a passage, figure or section with its questions)
 *   Papers exported by a QPaperQC version with group labels carry an invisible label on every question of a group.
 *   A group moves to an earlier page only as a whole — the passage and all its questions — and only if
 *   all of it fits there (in two columns it may fill the rest of the left column and go on in the
 *   right one). If it doesn't fit, nothing from it moves, and nothing after it moves to that page
 *   either (the order never changes); the script carries on from the next page. A group already split
 *   across two pages is left where it is.
 *   Papers exported earlier have no labels: their questions move one by one as usual, and the script
 *   warns that groups were not checked.
 *
 * Limits
 *   - In the one-column layout, the boxes on a page are re-stacked from the top with the gap chosen
 *     in the dialog (default 10 pt), so a box moved by hand is put back in line.
 */
// A question's first line: its number, a full stop, then a tab or space — e.g. "12.\tWhich…" or "01.\t…".
var STEM = /^\s*\d+\s*\.\s/;
var GROUP_HEADING_STYLE = "Group Heading";
// The label QPaperQC puts on every question of a passage group (its value: the group's number).
var GROUP_LABEL_KEY = "qpaperqcGroup";

(function () {
    if (app.documents.length === 0) {
        alert("QPaperQC: open the question paper first.");
        return;
    }
    var doc = app.activeDocument;
    var options = askOptions();
    if (!options) {
        return;
    }
    var report = { moved: 0, groupsMoved: 0, groupsKept: 0, emptyPages: [], removedPages: 0, problems: [] };
    try {
        app.doScript(function () { run(doc, options, report); }, ScriptLanguage.JAVASCRIPT, undefined,
            UndoModes.ENTIRE_SCRIPT, "QPaperQC: pull questions forward");
    } catch (e) {
        report.problems.push("Stopped with an error: " + e + (e.line ? " (line " + e.line + ")" : ""));
    }
    alert(summary(report));
})();

function askOptions() {
    var dialog = app.dialogs.add({ name: "QPaperQC – Pull questions forward" });
    var column = dialog.dialogColumns.add();
    column.staticTexts.add({ staticLabel: "Moves questions up into free space on earlier pages, in the same order." });
    column.staticTexts.add({ staticLabel: "A question moves only if it fits completely. Numbers do not change." });
    column.staticTexts.add({ staticLabel: "A passage group moves only as a whole — passage and all its questions." });
    var removeEmpty = column.checkboxControls.add({ staticLabel: "Delete pages left with no questions at the end", checkedState: false });
    var gapRow = column.dialogRows.add();
    gapRow.dialogColumns.add().staticTexts.add({ staticLabel: "Gap between question boxes, one-column papers (pt):" });
    var gapField = gapRow.dialogColumns.add().realEditboxes.add({ editValue: 10, minimumValue: 0, maximumValue: 72 });
    var ok = dialog.show();
    var result = ok ? { removeEmpty: removeEmpty.checkedState, gap: gapField.editValue } : null;
    dialog.destroy();
    return result;
}

function run(doc, options, report) {
    var view = doc.viewPreferences;
    var saved = [view.horizontalMeasurementUnits, view.verticalMeasurementUnits, view.rulerOrigin, doc.zeroPoint];
    view.horizontalMeasurementUnits = MeasurementUnits.POINTS;
    view.verticalMeasurementUnits = MeasurementUnits.POINTS;
    view.rulerOrigin = RulerOrigin.PAGE_ORIGIN;
    doc.zeroPoint = [0, 0];
    try {
        doc.recompose();
        var containers = findContainers(doc, report);
        if (containers === null) {
            return;
        }
        checkGroupLabels(containers, report);
        flow(doc, containers, options, report);
        handleEmptyPages(doc, containers, options, report);
    } finally {
        view.horizontalMeasurementUnits = saved[0];
        view.verticalMeasurementUnits = saved[1];
        view.rulerOrigin = saved[2];
        doc.zeroPoint = saved[3];
    }
}

// ==================== where the questions are ====================

/**
 * The places questions sit, in reading order: for a table layout each table (a page's left table, then
 * its right one); for the one-column layout each page. Cover and rough-work pages hold none and are skipped.
 */
function findContainers(doc, report) {
    var list = [];
    for (var p = 0; p < doc.pages.length; p++) {
        var page = doc.pages[p];
        var tableFrames = [];
        var boxes = [];
        for (var f = 0; f < page.textFrames.length; f++) {
            var frame = page.textFrames[f];
            var story = frame.parentStory;
            if (story.tables.length > 0) {
                tableFrames.push(frame);
            } else if (isQuestionStory(story)) {
                boxes.push(frame);
            }
        }
        if (tableFrames.length > 0) {
            tableFrames.sort(function (a, b) { return a.geometricBounds[1] - b.geometricBounds[1]; });
            for (var t = 0; t < tableFrames.length; t++) {
                list.push({ kind: "table", page: page, frame: tableFrames[t], table: tableFrames[t].parentStory.tables[0] });
            }
        } else if (boxes.length > 0) {
            var textWidth = pageWidth(page) - page.marginPreferences.left - page.marginPreferences.right;
            for (var b = 0; b < boxes.length; b++) {
                var gb = boxes[b].geometricBounds;
                if (gb[3] - gb[1] < 0.75 * textWidth) {
                    report.problems.push("Page " + page.name + " has question boxes in two columns (the older layout). "
                        + "Export the paper from QPaperQC again — two columns now use tables — and run this on that file.");
                    return null;
                }
            }
            list.push({ kind: "box", page: page });
        }
    }
    if (list.length === 0) {
        report.problems.push("No question pages were found. Is this a paper exported by QPaperQC?");
        return null;
    }
    return list;
}

function isQuestionStory(story) {
    var count = Math.min(3, story.paragraphs.length);
    for (var i = 0; i < count; i++) {
        if (STEM.test(String(story.paragraphs[i].contents))) {
            return true;
        }
    }
    return false;
}

function pageWidth(page) {
    return page.bounds[3] - page.bounds[1];
}

/** The lowest a question may reach on a page: the bottom margin. */
function pageLimit(page) {
    return page.bounds[2] - page.marginPreferences.bottom;
}

function pageTop(page) {
    return page.bounds[0] + page.marginPreferences.top;
}

// ==================== moving questions up ====================

/**
 * For each place in turn, while the next question after it (on a later page or column) fits completely
 * in the space left, move that question up. A question that starts a passage group on a later page
 * moves only with its whole group (see moveWholeGroup). Stops at anything that can't move safely.
 */
function flow(doc, containers, options, report) {
    for (var i = 0; i < containers.length; i++) {
        for (var guard = 0; guard < 1000; guard++) {
            var j = nextWithQuestions(containers, i + 1);
            if (j < 0) {
                return;
            }
            var unit = firstUnit(containers[j]);
            if (unit === null || !unit.movable) {
                break;
            }
            var group = groupOf(unit);
            if (group !== "" && containers[i].page.id !== containers[j].page.id && !groupOnPage(containers, i, group)) {
                if (!moveWholeGroup(doc, containers, i, j, group, options, report)) {
                    break;
                }
                continue;
            }
            if (!fits(containers[i], unit, options)) {
                break;
            }
            if (!moveUnit(doc, containers[j], containers[i], unit, options, report)) {
                break;
            }
            report.moved++;
        }
    }
}

// ==================== passage groups ====================

/** The question's group label ("" for a question in no group). */
function groupOf(unit) {
    if (unit.frame) {
        return labelOf(unit.frame);
    }
    for (var k = 0; k < unit.rows.length; k++) {
        var row = unit.table.rows[unit.rows[k]];
        if (rowKind(row) === "stem") {
            return labelOf(row.cells[0]);
        }
    }
    return "";
}

function labelOf(object) {
    try {
        return String(object.extractLabel(GROUP_LABEL_KEY) || "");
    } catch (e) {
        return "";
    }
}

/** All the questions in a place, in order. */
function allUnits(container) {
    if (container.kind === "box") {
        var frames = boxFrames(container.page);
        var units = [];
        for (var f = 0; f < frames.length; f++) {
            var gb = frames[f].geometricBounds;
            units.push({ frame: frames[f], height: gb[2] - gb[0], movable: true });
        }
        return units;
    }
    return tableUnits(container.table);
}

function heightOf(unit) {
    return unit.frame ? unit.height : unitHeight(unit);
}

/** Whether the group already has a question on place {@code i}'s page — then its next questions may join it one by one. */
function groupOnPage(containers, i, group) {
    for (var k = 0; k < containers.length; k++) {
        if (containers[k].page.id !== containers[i].page.id) {
            continue;
        }
        var units = allUnits(containers[k]);
        for (var u = 0; u < units.length; u++) {
            if (groupOf(units[u]) === group) {
                return true;
            }
        }
    }
    return false;
}

/**
 * Moves the group that starts at place {@code j} — all its questions — up to place {@code i}'s page:
 * into the space left in place {@code i}, then (two columns) into the page's right column if that is
 * still empty. All of it, or nothing.
 */
function moveWholeGroup(doc, containers, i, j, group, options, report) {
    // The group's questions, in order, with the place each is in now.
    var members = [];
    for (var k = j; k < containers.length; k++) {
        var units = allUnits(containers[k]);
        var ended = false;
        for (var u = 0; u < units.length; u++) {
            if (groupOf(units[u]) !== group) {
                ended = true;
                break;
            }
            if (!units[u].movable) {
                return false;
            }
            members.push({ from: k, height: heightOf(units[u]) });
        }
        if (ended) {
            break;
        }
    }
    if (members.length > 1 && containers[members[members.length - 1].from].page.id !== containers[j].page.id) {
        report.groupsKept++; // already split across pages: leave it
        return false;
    }

    // Where each would go: the rest of place i, then its page's right column if empty.
    var targets = [i];
    if (i + 1 < containers.length && i + 1 < j && containers[i + 1].page.id === containers[i].page.id && isEmpty(containers[i + 1])) {
        targets.push(i + 1);
    }
    var t = 0;
    var free = freeSpace(containers[targets[0]]);
    var started = !isEmpty(containers[targets[0]]);
    var plan = [];
    for (var m = 0; m < members.length; m++) {
        var gap = containers[targets[t]].kind === "box" && started ? options.gap : 0;
        while (members[m].height + gap > free + 0.5) {
            t++;
            if (t >= targets.length) {
                report.groupsKept++;
                return false; // the whole group doesn't fit: nothing moves
            }
            free = freeSpace(containers[targets[t]]);
            started = !isEmpty(containers[targets[t]]);
            gap = containers[targets[t]].kind === "box" && started ? options.gap : 0;
        }
        plan.push(targets[t]);
        free -= members[m].height + gap;
        started = true;
    }

    for (var n = 0; n < members.length; n++) {
        var from = containers[members[n].from];
        var unit = firstUnit(from);
        if (!moveUnit(doc, from, containers[plan[n]], unit, options, report)) {
            report.problems.push("A passage group moved only partly (to page " + containers[i].page.name
                + ") — please check it, or undo the run.");
            return false;
        }
        report.moved++;
    }
    report.groupsMoved++;
    return true;
}

/** Room left at the bottom of a place. */
function freeSpace(container) {
    if (container.kind === "box") {
        var frames = boxFrames(container.page);
        return pageLimit(container.page) - (frames.length === 0 ? pageTop(container.page) : bottomOf(frames));
    }
    return pageLimit(container.page) - tableBottom(container);
}

/** Papers exported before group labels existed: say that groups weren't checked, if the paper has headings. */
function checkGroupLabels(containers, report) {
    var labelled = false;
    var headings = false;
    for (var k = 0; k < containers.length && !labelled; k++) {
        var c = containers[k];
        var units = allUnits(c);
        for (var u = 0; u < units.length; u++) {
            if (groupOf(units[u]) !== "") {
                labelled = true;
                break;
            }
        }
        if (c.kind === "table") {
            for (var r = 0; r < c.table.rows.length; r++) {
                if (rowKind(c.table.rows[r]) === "heading" && /\S/.test(String(c.table.rows[r].cells[0].contents))) {
                    headings = true;
                }
            }
        } else {
            for (var f = 0; f < units.length; f++) {
                var story = units[f].frame.parentStory;
                if (story.paragraphs.length > 0 && story.paragraphs[0].appliedParagraphStyle.name === GROUP_HEADING_STYLE) {
                    headings = true;
                }
            }
        }
    }
    report.groupsChecked = labelled;
    if (!labelled && headings) {
        report.problems.push("This paper has passage/section headings but was exported before groups were labelled, "
            + "so groups were NOT kept together — check them, or export the paper again from QPaperQC.");
    }
}

function nextWithQuestions(containers, from) {
    for (var k = from; k < containers.length; k++) {
        if (!isEmpty(containers[k])) {
            return k;
        }
    }
    return -1;
}

function isEmpty(container) {
    return container.kind === "box" ? boxFrames(container.page).length === 0 : tableUnits(container.table).length === 0;
}

function firstUnit(container) {
    if (container.kind === "box") {
        var frames = boxFrames(container.page);
        if (frames.length === 0) {
            return null;
        }
        var gb = frames[0].geometricBounds;
        return { frame: frames[0], height: gb[2] - gb[0], movable: true };
    }
    var units = tableUnits(container.table);
    return units.length === 0 ? null : units[0];
}

function fits(container, unit, options) {
    if (container.kind === "box") {
        var frames = boxFrames(container.page);
        var next = frames.length === 0 ? pageTop(container.page) : bottomOf(frames) + options.gap;
        return next + unit.height <= pageLimit(container.page) + 0.5;
    }
    return tableBottom(container) + unitHeight(unit) <= pageLimit(container.page) + 0.5;
}

function moveUnit(doc, from, to, unit, options, report) {
    if (from.kind === "box") {
        return moveBox(doc, from, to, unit, options);
    }
    return moveTableRows(doc, from, to, unit, report);
}

// ==================== one-column layout: a box per question ====================

/** The page's question boxes, top first. */
function boxFrames(page) {
    var frames = [];
    for (var f = 0; f < page.textFrames.length; f++) {
        var frame = page.textFrames[f];
        if (frame.parentStory.tables.length === 0 && isQuestionStory(frame.parentStory)) {
            frames.push(frame);
        }
    }
    frames.sort(function (a, b) { return a.geometricBounds[0] - b.geometricBounds[0]; });
    return frames;
}

function bottomOf(frames) {
    var bottom = -1e9;
    for (var i = 0; i < frames.length; i++) {
        bottom = Math.max(bottom, frames[i].geometricBounds[2]);
    }
    return bottom;
}

function moveBox(doc, from, to, unit, options) {
    var frames = boxFrames(to.page);
    var y = frames.length === 0 ? pageTop(to.page) : bottomOf(frames) + options.gap;
    var gb = unit.frame.geometricBounds;
    var height = gb[2] - gb[0];
    unit.frame.move(to.page);
    unit.frame.geometricBounds = [y, gb[1], y + height, gb[3]];
    restack(from.page, options.gap);
    doc.recompose();
    return true;
}

/** Stacks the page's question boxes from the top margin down, {@code gap} apart. */
function restack(page, gap) {
    var frames = boxFrames(page);
    var y = pageTop(page);
    for (var i = 0; i < frames.length; i++) {
        var gb = frames[i].geometricBounds;
        var height = gb[2] - gb[0];
        frames[i].geometricBounds = [y, gb[1], y + height, gb[3]];
        y += height + gap;
    }
}

// ==================== table layouts: a question is its rows ====================

/**
 * The table's questions, in order. A question is its text row, the rows after it (image, options), and
 * any heading rows just above it. Blank rows (an empty column) are skipped. Rows that come before any
 * question text (options whose question is on the previous page — split by hand) can't be moved.
 */
function tableUnits(table) {
    var units = [];
    var pending = [];
    var current = null;
    for (var r = 0; r < table.rows.length; r++) {
        var row = table.rows[r];
        var kind = rowKind(row);
        if (kind === "blank") {
            continue;
        }
        if (kind === "heading") {
            current = null;
            pending.push(r);
        } else if (kind === "stem") {
            current = { rows: pending.concat([r]), movable: true, table: table };
            pending = [];
            units.push(current);
        } else if (current !== null) {
            current.rows.push(r);
        } else {
            current = { rows: pending.concat([r]), movable: false, table: table };
            pending = [];
            units.push(current);
        }
    }
    if (pending.length > 0) {
        units.push({ rows: pending, movable: false, table: table });
    }
    return units;
}

function rowKind(row) {
    var text = "";
    for (var c = 0; c < row.cells.length; c++) {
        var cell = row.cells[c];
        if (cell.paragraphs.length > 0 && cell.paragraphs[0].appliedParagraphStyle.name === GROUP_HEADING_STYLE) {
            return "heading";
        }
        text += String(cell.contents);
        if (cell.allPageItems.length > 0) {
            text += "#";
        }
    }
    if (STEM.test(String(row.cells[0].contents))) {
        return "stem";
    }
    return /^\s*$/.test(text) ? "blank" : "body";
}

function unitHeight(unit) {
    var height = 0;
    for (var k = 0; k < unit.rows.length; k++) {
        height += unit.table.rows[unit.rows[k]].height;
    }
    return height;
}

/** Where the table's question rows end on the page (blank rows don't count — they go when a question comes in). */
function tableBottom(container) {
    var frame = container.frame;
    var table = container.table;
    var inset = frame.textFramePreferences.insetSpacing;
    var top = frame.geometricBounds[0] + (inset instanceof Array ? inset[0] : inset);
    var used = table.spaceBefore + table.spaceAfter;
    for (var r = 0; r < table.rows.length; r++) {
        if (rowKind(table.rows[r]) !== "blank") {
            used += table.rows[r].height;
        }
    }
    return top + used;
}

function moveTableRows(doc, from, to, unit, report) {
    var count = unit.rows.length;
    copyRows(from.table, unit.rows, to.table, true);
    removeRows(from.table, unit.rows);
    dropBlankRows(to.table);
    doc.recompose();
    if (tableBottom(to) > pageLimit(to.page) + 0.5 || to.frame.overflows) {
        // It didn't fit after all: put it back where it was.
        var last = to.table.rows.length;
        var moved = [];
        for (var k = last - count; k < last; k++) {
            moved.push(k);
        }
        copyRows(to.table, moved, from.table, false);
        removeRows(to.table, moved);
        dropBlankRows(from.table);
        doc.recompose();
        return false;
    }
    return true;
}

/** Copies the rows (by index) to the end (or the start) of another table — cell padding, lines and text with its formatting and images. */
function copyRows(sourceTable, rowIndexes, targetTable, atEnd) {
    var reference = atEnd ? targetTable.rows.lastItem() : targetTable.rows.firstItem();
    for (var k = 0; k < rowIndexes.length; k++) {
        var source = sourceTable.rows[rowIndexes[k]];
        var created = (atEnd || k > 0)
            ? targetTable.rows.add(LocationOptions.AFTER, reference)
            : targetTable.rows.add(LocationOptions.BEFORE, reference);
        copyRow(source, created);
        reference = created;
    }
}

function copyRow(source, target) {
    trySet(target, "autoGrow", source.autoGrow);
    trySet(target, "minimumHeight", source.minimumHeight);
    for (var c = 0; c < source.cells.length && c < target.cells.length; c++) {
        var from = source.cells[c];
        var to = target.cells[c];
        var props = ["topInset", "bottomInset", "leftInset", "rightInset", "topEdgeStrokeWeight", "bottomEdgeStrokeWeight",
            "leftEdgeStrokeWeight", "rightEdgeStrokeWeight", "verticalJustification"];
        for (var p = 0; p < props.length; p++) {
            trySet(to, props[p], from[props[p]]);
        }
        to.contents = "";
        if (from.texts.length > 0 && from.texts[0].length > 0) {
            from.texts[0].duplicate(LocationOptions.AFTER, to.insertionPoints[0]);
        }
    }
}

function trySet(object, name, value) {
    try {
        object[name] = value;
    } catch (e) {
        // not every property can be set on every row/cell — leave it as InDesign made it
    }
}

/** Removes the rows (by index). A table can't be empty: when all its question rows go, one blank row stays. */
function removeRows(table, rowIndexes) {
    if (table.rows.length - rowIndexes.length <= 0) {
        addBlankRow(table);
    }
    var sorted = rowIndexes.slice(0).sort(function (a, b) { return b - a; });
    for (var k = 0; k < sorted.length; k++) {
        table.rows[sorted[k]].remove();
    }
}

function addBlankRow(table) {
    var row = table.rows.add(LocationOptions.AFTER, table.rows.lastItem());
    trySet(row, "autoGrow", true);
    trySet(row, "minimumHeight", 1);
    for (var c = 0; c < row.cells.length; c++) {
        row.cells[c].contents = "";
        trySet(row.cells[c], "topInset", 0);
        trySet(row.cells[c], "bottomInset", 0);
    }
}

/** Removes blank rows once the table has a question in it. */
function dropBlankRows(table) {
    var hasQuestion = false;
    for (var r = 0; r < table.rows.length; r++) {
        if (rowKind(table.rows[r]) !== "blank") {
            hasQuestion = true;
            break;
        }
    }
    if (!hasQuestion) {
        return;
    }
    for (var k = table.rows.length - 1; k >= 0; k--) {
        if (table.rows.length > 1 && rowKind(table.rows[k]) === "blank") {
            table.rows[k].remove();
        }
    }
}

// ==================== pages left empty ====================

function handleEmptyPages(doc, containers, options, report) {
    var pages = [];
    var seen = {};
    for (var i = 0; i < containers.length; i++) {
        var id = containers[i].page.id;
        if (!seen[id]) {
            seen[id] = true;
            pages.push(containers[i].page);
        }
    }
    var trailing = [];
    for (var p = pages.length - 1; p >= 0; p--) {
        if (!pageHasQuestions(containers, pages[p])) {
            trailing.unshift(pages[p]);
        } else {
            break;
        }
    }
    for (var t = 0; t < trailing.length; t++) {
        report.emptyPages.push(trailing[t].name);
    }
    if (options.removeEmpty) {
        for (var k = trailing.length - 1; k >= 0; k--) {
            trailing[k].remove();
            report.removedPages++;
        }
    }
}

function pageHasQuestions(containers, page) {
    for (var i = 0; i < containers.length; i++) {
        if (containers[i].page.id === page.id && !isEmpty(containers[i])) {
            return true;
        }
    }
    return false;
}

function summary(report) {
    var lines = [];
    lines.push(report.moved === 0 ? "No question could move up — no earlier page has room for the next question."
        : report.moved + " question(s) moved up to earlier pages.");
    if (report.groupsMoved > 0) {
        lines.push(report.groupsMoved + " passage group(s) moved up whole.");
    }
    if (report.groupsKept > 0) {
        lines.push(report.groupsKept + " time(s) a passage group could not move whole, so it stayed (with everything after it).");
    }
    if (report.emptyPages.length > 0) {
        lines.push((report.removedPages > 0 ? "Deleted pages left with no questions: " : "Pages now with no questions: ")
            + report.emptyPages.join(", ") + ".");
    }
    for (var i = 0; i < report.problems.length; i++) {
        lines.push(report.problems[i]);
    }
    lines.push("Ctrl+Z / Cmd+Z undoes the whole run.");
    return "QPaperQC – Pull questions forward\n\n" + lines.join("\n");
}
