package com.qpaperqc.backend.application.jumbling;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The pure "User Defined Reordering" chained-permutation math — no persistence, no Spring — so it
 * can be unit tested directly against the worked examples that defined it. Given a universe of
 * {@code N} distinct values (content-page numbers 1..N, or question positions 1..questionsPerPage,
 * or option letters like "A".."D") and a user-entered selection {@code S} (1–6 distinct values,
 * each a member of the universe):
 * <pre>
 * perm      = S ++ (universe values not in S, in the universe's own order)
 * Copy 1    = perm
 * Copy m[i] = Copy(m-1)[position of perm[i] within the universe]   for m &gt; 1
 * </pre>
 * i.e. the same perm is re-applied to the *previous* copy every time, never re-applied to the
 * master — chained, not repeated. This is generic over the universe's element type so the exact
 * same math drives page reordering (Logic 1), within-page question reordering (Logic 2), and
 * within-question option reordering (Logic 3) without three separate implementations to drift
 * apart — verified to reduce to the original Integer-only algorithm exactly when the universe is
 * {@code [1..N]} (a value's position within that universe is itself, by construction).
 */
public final class PageReorderAlgorithm {

    public static final int MIN_POSITIONS = 1;
    public static final int MAX_COPIES = 50;

    private PageReorderAlgorithm() {
    }

    // ==================== generic core ====================

    public static <T> void validateSelection(List<T> selection, List<T> universe, String unitLabel, String limitLabel) {
        // A rule may name every position there is (spelling out the whole order) — never more.
        int max = Math.max(MIN_POSITIONS, universe.size());
        if (selection == null || selection.size() < MIN_POSITIONS || selection.size() > max) {
            throw new IllegalArgumentException(
                    "Enter between " + MIN_POSITIONS + " and " + max + " " + unitLabel + "s");
        }
        Set<T> distinct = new HashSet<>(selection);
        if (distinct.size() != selection.size()) {
            throw new IllegalArgumentException(capitalize(unitLabel) + "s must not repeat");
        }
        Set<T> universeSet = new HashSet<>(universe);
        for (T value : selection) {
            if (!universeSet.contains(value)) {
                throw new IllegalArgumentException(
                        capitalize(unitLabel) + " " + value + " is out of range — this manuscript has "
                                + universe.size() + " " + limitLabel);
            }
        }
    }

    public static void validateCopyCount(int copyCount) {
        if (copyCount < 1 || copyCount > MAX_COPIES) {
            throw new IllegalArgumentException("Number of copies must be between 1 and " + MAX_COPIES);
        }
    }

    public static <T> List<T> buildPermutation(List<T> selection, List<T> universe) {
        List<T> perm = new ArrayList<>(selection);
        Set<T> used = new LinkedHashSet<>(selection);
        for (T value : universe) {
            if (!used.contains(value)) {
                perm.add(value);
            }
        }
        return perm;
    }

    /** Validates inputs, then returns one chained order per copy (each the same length as {@code
     * universe}), as described above. */
    public static <T> List<List<T>> generateOrders(List<T> selection, List<T> universe, int copyCount,
                                                     String unitLabel, String limitLabel) {
        validateSelection(selection, universe, unitLabel, limitLabel);
        return chain(selection, universe, copyCount);
    }

    private static <T> List<List<T>> chain(List<T> selection, List<T> universe, int copyCount) {
        validateCopyCount(copyCount);
        List<T> perm = buildPermutation(selection, universe);
        // perm holds VALUES (e.g. page numbers, or option letters); the chaining step below re-samples
        // by POSITION, so each perm value is resolved once to its canonical 1-indexed position within
        // the universe (for the Integer/[1..N] case this position equals the value itself, which is
        // exactly why the original algorithm could use perm's entries directly as array indices).
        List<Integer> permPositions = perm.stream().map(v -> universe.indexOf(v) + 1).toList();

        List<List<T>> orders = new ArrayList<>();
        List<T> previous = perm; // Copy 1 = perm applied to the identity universe order
        orders.add(previous);
        for (int m = 2; m <= copyCount; m++) {
            List<T> next = new ArrayList<>(universe.size());
            for (int position : permPositions) {
                next.add(previous.get(position - 1));
            }
            orders.add(next);
            previous = next;
        }
        return orders;
    }

    /** A plain containment filter, preserving {@code fullOrder}'s relative order — used for an item
     * (a question's own options) whose "position" and "identity" are the same thing, unlike a page
     * or question slot which references separate content by a numeric position. See {@link
     * #applyPermutationToSlice} for the index-based equivalent used there instead. */
    public static <T> List<T> filterToPresent(List<T> fullOrder, Collection<T> present) {
        return fullOrder.stream().filter(present::contains).toList();
    }

    private static String capitalize(String s) {
        return s.substring(0, 1).toUpperCase() + s.substring(1);
    }

    // ==================== Integer/[1..N] convenience overloads (unchanged behavior) ====================

    public static void validatePositions(List<Integer> positions, int contentPages) {
        validatePositions(positions, contentPages, "page position", "content page(s)");
    }

    /** Same validation, reused for the within-page question-order axis (Logic 2) with wording that
     * actually matches what's being validated, instead of a "page" message on a question count. */
    public static void validatePositions(List<Integer> positions, int limit, String unitLabel, String limitLabel) {
        validateSelection(positions, integerUniverse(limit), unitLabel, limitLabel);
    }

    public static List<Integer> buildPermutation(List<Integer> positions, int contentPages) {
        return buildPermutation(positions, integerUniverse(contentPages));
    }

    /**
     * Validates inputs, then returns one page-order list per copy (1-indexed content-page numbers,
     * length {@code contentPages} each), chained as described above over pages 1..N-1. The last
     * content page never moves: it is usually the short one (e.g. 2 questions where the others have
     * 4), and a half-empty page in the middle of a booklet looks wrong — so it stays last in every
     * copy, and the rule may not name it. Pages after the last content page are rough work, never
     * jumbled.
     */
    public static List<List<Integer>> generatePageOrders(List<Integer> positions, int contentPages, int copyCount) {
        return generatePageOrders(positions, contentPages, copyCount, false);
    }

    /** {@code lastPageMovable}: the last content page is full enough to be jumbled like any other
     * (see the Jumbling Master's last-page fill %) — then every content page may be in the rule. */
    public static List<List<Integer>> generatePageOrders(List<Integer> positions, int contentPages, int copyCount,
                                                         boolean lastPageMovable) {
        if (lastPageMovable && contentPages > 1) {
            if (positions != null) {
                for (Integer page : positions) {
                    if (page != null && page > contentPages) {
                        throw new IllegalArgumentException("Page " + page + " is not a content page — this manuscript has "
                                + contentPages + " content pages, and the pages after them are rough work, which is never "
                                + "jumbled. Use pages 1–" + contentPages + ".");
                    }
                }
            }
            validatePositions(positions, contentPages);
            return chain(positions, integerUniverse(contentPages), copyCount);
        }
        if (contentPages == 1) {
            // Nothing to move, but question/option jumbling (Logic 2/3) still needs a page order.
            if (positions == null || !positions.stream().allMatch(p -> p != null && p == 1)) {
                throw new IllegalArgumentException("This manuscript has only one content page — enter page 1");
            }
            List<List<Integer>> orders = new ArrayList<>();
            validateCopyCount(copyCount);
            for (int m = 0; m < copyCount; m++) {
                orders.add(List.of(1));
            }
            return orders;
        }
        int lastMovable = contentPages - 1;
        String allowed = lastMovable == 1 ? "page 1" : "pages 1–" + lastMovable;
        if (positions != null) {
            for (Integer page : positions) {
                if (page != null && page == contentPages) {
                    throw new IllegalArgumentException("Page " + page + " is the last content page — it always stays "
                            + "last and can't be part of the jumbling rule. Use " + allowed + ".");
                }
                if (page != null && page > contentPages) {
                    throw new IllegalArgumentException("Page " + page + " is not a content page — this manuscript has "
                            + contentPages + " content pages, and the pages after them are rough work, which is never "
                            + "jumbled. Use " + allowed + ".");
                }
            }
        }
        validatePositions(positions, lastMovable, "page position", "pages that can be jumbled (" + allowed
                + "; the last content page stays last)");
        List<List<Integer>> orders = new ArrayList<>();
        for (List<Integer> order : chain(positions, integerUniverse(lastMovable), copyCount)) {
            List<Integer> withLast = new ArrayList<>(order);
            withLast.add(contentPages);
            orders.add(withLast);
        }
        return orders;
    }

    /** Same chained-permutation math, reused for the within-page question-order axis (Logic 2):
     * {@code limit} is {@code questionsPerPage} instead of a content-page count. */
    public static List<List<Integer>> generatePositionOrders(List<Integer> positions, int limit, int copyCount,
                                                               String unitLabel, String limitLabel) {
        validatePositions(positions, limit, unitLabel, limitLabel);
        return chain(positions, integerUniverse(limit), copyCount);
    }

    private static List<Integer> integerUniverse(int limit) {
        List<Integer> universe = new ArrayList<>(limit);
        for (int i = 1; i <= limit; i++) {
            universe.add(i);
        }
        return universe;
    }

    /** Applies a full-length permutation to a (possibly shorter) slice: filters {@code
     * fullPermutation} down to values {@code <= slice.size()}, preserving relative order — this is
     * provably still a valid permutation of {@code [1, slice.size()]} — then reindexes {@code slice}
     * by it. Used for a page whose real question count is less than {@code questionsPerPage} (only
     * possible on the last content page): every other page uses {@code fullPermutation} untouched,
     * since filtering is a no-op when nothing exceeds the slice's own size. */
    public static <T> List<T> applyPermutationToSlice(List<T> slice, List<Integer> fullPermutation) {
        List<T> result = new ArrayList<>(slice.size());
        for (int position : fullPermutation) {
            if (position <= slice.size()) {
                result.add(slice.get(position - 1));
            }
        }
        return result;
    }
}
