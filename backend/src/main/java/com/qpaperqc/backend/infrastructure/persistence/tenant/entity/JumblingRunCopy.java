package com.qpaperqc.backend.infrastructure.persistence.tenant.entity;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One generated copy (Set) within a {@link JumblingRun}. {@code pageOrder} is the sequence of
 * original content-page numbers in this copy's new order (position i holds
 * {@code pageOrder.get(i)}'s questions); {@code questionOrder} is that same reordering flattened
 * down to original question numbers, in the copy's new question sequence — the new question number
 * is always {@code index + 1} (not stored, to avoid a second numbering source drifting from this
 * one), zero-padded to match the original numbering scheme's width when displayed.
 */
@Entity
@Table(name = "jumbling_run_copies")
public class JumblingRunCopy {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "run_id", nullable = false)
    private JumblingRun run;

    @Column(name = "copy_index", nullable = false)
    private int copyIndex;

    /** "As Per Excel" only, null when untouched: the set needed tighter spacing to fit on the original
     * number of pages — the padding above/below question text (bilingual) or the gap between question
     * boxes (single-language), in points. */
    @Column(name = "tight_spacing")
    private Double tightSpacing;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "jumbling_run_copy_pages", joinColumns = @JoinColumn(name = "copy_id"))
    @OrderColumn(name = "position_index")
    @Column(name = "original_content_page_number")
    private List<Integer> pageOrder = new ArrayList<>();

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "jumbling_run_copy_questions", joinColumns = @JoinColumn(name = "copy_id"))
    @OrderColumn(name = "position_index")
    @Column(name = "original_question_number")
    private List<String> questionOrder = new ArrayList<>();

    /** Only populated for logics that reorder options within a question (Logic 3) — aligned 1:1
     * with {@code questionOrder} (same {@code position_index}); each entry is that question's own
     * new-order option letters, comma-joined, e.g. "B,C,A,D". Empty for logics that don't reorder
     * options. */
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "jumbling_run_copy_option_orders", joinColumns = @JoinColumn(name = "copy_id"))
    @OrderColumn(name = "position_index")
    @Column(name = "option_order")
    private List<String> optionOrder = new ArrayList<>();

    /** Questions on each content page of this copy — only for "As Per Excel" copies, whose pages are
     * re-filled by height; empty means every page keeps the size of the master page it came from. */
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "jumbling_run_copy_page_sizes", joinColumns = @JoinColumn(name = "copy_id"))
    @OrderColumn(name = "position_index")
    @Column(name = "page_size")
    private List<Integer> pageSizes = new ArrayList<>();

    public UUID getId() {
        return id;
    }

    public JumblingRun getRun() {
        return run;
    }

    public void setRun(JumblingRun run) {
        this.run = run;
    }

    public int getCopyIndex() {
        return copyIndex;
    }

    public void setCopyIndex(int copyIndex) {
        this.copyIndex = copyIndex;
    }

    public List<Integer> getPageOrder() {
        return pageOrder;
    }

    public void setPageOrder(List<Integer> pageOrder) {
        this.pageOrder = pageOrder;
    }

    public List<String> getQuestionOrder() {
        return questionOrder;
    }

    public void setQuestionOrder(List<String> questionOrder) {
        this.questionOrder = questionOrder;
    }

    public List<String> getOptionOrder() {
        return optionOrder;
    }

    public void setOptionOrder(List<String> optionOrder) {
        this.optionOrder = optionOrder;
    }

    public List<Integer> getPageSizes() {
        return pageSizes;
    }

    public void setPageSizes(List<Integer> pageSizes) {
        this.pageSizes = pageSizes;
    }

    public Double getTightSpacing() {
        return tightSpacing;
    }

    public void setTightSpacing(Double tightSpacing) {
        this.tightSpacing = tightSpacing;
    }
}
