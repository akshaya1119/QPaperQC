package com.qpaperqc.backend.application.jumbling;

import java.util.ArrayList;
import java.util.List;

/**
 * Recovers, per question in a copy's flattened {@code questionOrder}, which master content page it
 * originally came from and which page slot it landed in in the copy — purely from the copy's own
 * {@code pageOrder} (master page numbers in new order) and each master page's real question count.
 * No extra storage needed: reordering the questions *within* a page block (Logic 2) never changes
 * that block's *size*, only its contents' order, so walking {@code pageOrder} block by block
 * (block size = that master page's real question count) reconstructs the same boundaries used when
 * {@code questionOrder} was originally built — correct for a page-only reorder (Logic 1) and a
 * page-and-question reorder (Logic 2) alike.
 */
public final class JumblingPageNumbers {

    private JumblingPageNumbers() {
    }

    public record PageNumbers(int master, int copy) {
    }

    /** One {@link PageNumbers} per question, aligned 1:1 with the copy's flattened question order. */
    public static List<PageNumbers> derive(List<Integer> pageOrder, List<List<String>> questionSlices) {
        List<PageNumbers> result = new ArrayList<>();
        for (int block = 0; block < pageOrder.size(); block++) {
            int masterPage = pageOrder.get(block);
            int copyPage = block + 1;
            int size = questionSlices.get(masterPage - 1).size();
            for (int i = 0; i < size; i++) {
                result.add(new PageNumbers(masterPage, copyPage));
            }
        }
        return result;
    }

    /**
     * Same, but the master page of each question is looked up from where the question really sits in
     * the master — needed when questions moved onto other pages ("As Per Excel"), where a copy's page
     * block no longer holds one master page's questions. For page/question/option reorders both
     * give the same numbers.
     */
    public static List<PageNumbers> derive(List<Integer> pageOrder, List<List<String>> questionSlices,
                                           List<String> questionOrder) {
        java.util.Map<String, Integer> masterPage = new java.util.HashMap<>();
        for (int p = 0; p < questionSlices.size(); p++) {
            for (String q : questionSlices.get(p)) {
                masterPage.put(q, p + 1);
            }
        }
        List<PageNumbers> blocks = derive(pageOrder, questionSlices);
        List<PageNumbers> result = new ArrayList<>(blocks.size());
        for (int i = 0; i < blocks.size(); i++) {
            Integer master = i < questionOrder.size() ? masterPage.get(questionOrder.get(i)) : null;
            result.add(new PageNumbers(master != null ? master : blocks.get(i).master(), blocks.get(i).copy()));
        }
        return result;
    }

    /**
     * For copies whose pages hold their own number of questions ({@code pageSizes}, one entry per
     * content page, zeros allowed): the copy page of each question follows those sizes, the master
     * page is where the question sat in the master.
     */
    public static List<PageNumbers> deriveFromPageSizes(List<List<String>> questionSlices, List<String> questionOrder,
                                           List<Integer> pageSizes) {
        java.util.Map<String, Integer> masterPage = new java.util.HashMap<>();
        for (int p = 0; p < questionSlices.size(); p++) {
            for (String q : questionSlices.get(p)) {
                masterPage.put(q, p + 1);
            }
        }
        List<PageNumbers> result = new ArrayList<>(questionOrder.size());
        int index = 0;
        for (int page = 0; page < pageSizes.size(); page++) {
            for (int i = 0; i < pageSizes.get(page) && index < questionOrder.size(); i++, index++) {
                result.add(new PageNumbers(masterPage.getOrDefault(questionOrder.get(index), 0), page + 1));
            }
        }
        return result;
    }
}
