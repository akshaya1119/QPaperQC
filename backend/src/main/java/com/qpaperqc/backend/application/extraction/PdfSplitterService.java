package com.qpaperqc.backend.application.extraction;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.multipdf.Splitter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Splits a PDF into page-range chunks. Splitting on page boundaries is safe for extraction
 * because a single question and all of its options are always printed on one page — see
 * question-extractor.md §4.2 — so chunk results can simply be concatenated, no stitching needed.
 *
 * <p>Each returned {@link PdfChunk} carries the absolute page number (1-indexed, in the original
 * manuscript) its first page corresponds to — Gemini only ever sees one chunk's bytes at a time,
 * so it can only report a page number relative to that chunk; {@code startPage} is what lets
 * {@link QuestionExtractionService} convert that back to the manuscript's real page number.
 */
@Service
public class PdfSplitterService {

    /** {@code bytes} is a standalone PDF covering {@code pageCount} pages starting at the
     * original manuscript's absolute page {@code startPage} (1-indexed). */
    public record PdfChunk(byte[] bytes, int startPage, int pageCount) {
    }

    public int countPages(byte[] pdfBytes) {
        try (PDDocument document = Loader.loadPDF(pdfBytes)) {
            return document.getNumberOfPages();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read PDF page count", e);
        }
    }

    /** Splits into standalone PDFs of up to {@code pagesPerChunk} pages each, in document order. */
    public List<PdfChunk> splitByPageCount(byte[] pdfBytes, int pagesPerChunk) {
        try (PDDocument document = Loader.loadPDF(pdfBytes)) {
            int totalPages = document.getNumberOfPages();
            if (totalPages <= pagesPerChunk) {
                return List.of(new PdfChunk(pdfBytes, 1, totalPages));
            }

            Splitter splitter = new Splitter();
            splitter.setSplitAtPage(pagesPerChunk);
            List<byte[]> parts = toByteArrays(splitter.split(document));

            List<PdfChunk> chunks = new ArrayList<>(parts.size());
            int page = 1;
            for (byte[] part : parts) {
                int count = Math.min(pagesPerChunk, totalPages - page + 1);
                chunks.add(new PdfChunk(part, page, count));
                page += count;
            }
            return chunks;
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to split PDF", e);
        }
    }

    /** Splits a chunk in half (by page count) for truncation-recovery resplitting — see §7.
     * {@code startPage} is the absolute manuscript page the given bytes' first page starts on. */
    public List<PdfChunk> splitInHalf(byte[] pdfBytes, int startPage) {
        try (PDDocument document = Loader.loadPDF(pdfBytes)) {
            int pageCount = document.getNumberOfPages();
            int half = (int) Math.ceil(pageCount / 2.0);

            Splitter splitter = new Splitter();
            splitter.setSplitAtPage(half);
            List<byte[]> parts = toByteArrays(splitter.split(document));

            List<PdfChunk> result = new ArrayList<>(parts.size());
            result.add(new PdfChunk(parts.get(0), startPage, half));
            if (parts.size() > 1) {
                result.add(new PdfChunk(parts.get(1), startPage + half, pageCount - half));
            }
            return result;
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to split PDF in half", e);
        }
    }

    private List<byte[]> toByteArrays(List<PDDocument> parts) throws IOException {
        List<byte[]> result = new ArrayList<>(parts.size());
        try {
            for (PDDocument part : parts) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                part.save(out);
                result.add(out.toByteArray());
            }
        } finally {
            for (PDDocument part : parts) {
                part.close();
            }
        }
        return result;
    }
}
