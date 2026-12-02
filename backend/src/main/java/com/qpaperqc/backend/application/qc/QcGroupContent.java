package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestionGroup;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.storage.FileStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a question in a passage / shared-figure group must be judged against. Content rules
 * ("Relevant Questions", "One of the options is the correct answer") judge such a question against
 * its own passage or figure — not the paper's subject, and not the question text alone, which is
 * meaningless without it (e.g. "What does the poet mean by …?").
 *
 * <p>A PASSAGE is given as text placed before the questions. A FIGURE is attached: its cropped
 * image when image capture produced one, else the whole manuscript PDF with its page named.
 */
@Component
public class QcGroupContent {

    private static final Logger log = LoggerFactory.getLogger(QcGroupContent.class);

    /**
     * @param promptBlock text to place before the group's questions in the prompt
     * @param attachment  the figure (image, or manuscript PDF) — null for a passage
     * @param label       short human-readable name for descriptions, e.g. "the passage (G1, Q41–44)"
     */
    public record Shared(String kind, String promptBlock, QcSecondPassVerifier.Attachment attachment, String label) {

        public boolean isPassage() {
            return ExtractedQuestionGroup.KIND_PASSAGE.equals(kind);
        }
    }

    private final FileStorageService fileStorageService;
    private final ManuscriptProcessingTransactionRepository transactionRepository;

    public QcGroupContent(FileStorageService fileStorageService,
                          ManuscriptProcessingTransactionRepository transactionRepository) {
        this.fileStorageService = fileStorageService;
        this.transactionRepository = transactionRepository;
    }

    /** Standalone questions keep their order; grouped ones are listed per group number, in order. */
    public static List<ExtractedQuestion> standalone(List<ExtractedQuestion> questions) {
        return questions.stream().filter(q -> q.getGroupNumber() == null).toList();
    }

    public static Map<Integer, List<ExtractedQuestion>> byGroup(List<ExtractedQuestion> questions) {
        Map<Integer, List<ExtractedQuestion>> groups = new LinkedHashMap<>();
        for (ExtractedQuestion q : questions) {
            if (q.getGroupNumber() != null) {
                groups.computeIfAbsent(q.getGroupNumber(), k -> new ArrayList<>()).add(q);
            }
        }
        return groups;
    }

    /** One per rule run — reads the manuscript PDF at most once, and only if a figure needs it. */
    public Session open(QcProcessingContext context) {
        return new Session(context);
    }

    public final class Session {
        private final QcProcessingContext context;
        private byte[] manuscriptPdf;
        private boolean manuscriptPdfTried;

        private Session(QcProcessingContext context) {
            this.context = context;
        }

        /** Null when the group has nothing usable to judge against (no stored passage text, or a
         * figure whose image and manuscript can't be read) — the caller then treats its questions
         * as standalone, exactly as before groups existed. */
        public Shared resolve(int groupNumber, String language, List<ExtractedQuestion> members) {
            ExtractedQuestionGroup group = context.questionGroup(groupNumber, language);
            if (group == null) {
                return null;
            }
            if (ExtractedQuestionGroup.KIND_SECTION.equals(group.getKind())) {
                return null; // a section's instruction isn't content its questions are based on
            }
            String range = "Q" + members.get(0).getQuestionNumber() + "–" + members.get(members.size() - 1).getQuestionNumber();
            String heading = group.getHeading() == null ? "" : "Heading as printed: " + group.getHeading() + "\n";

            if (ExtractedQuestionGroup.KIND_PASSAGE.equals(group.getKind())) {
                if (group.getPassageText() == null || group.getPassageText().isBlank()) {
                    return null;
                }
                String block = "SHARED PASSAGE for questions " + range + " (group G" + groupNumber + "):\n" + heading
                        + "-----\n" + group.getPassageText() + "\n-----\n";
                return new Shared(group.getKind(), block, null, "the passage (G" + groupNumber + ", " + range + ")");
            }

            String label = "the shared figure (G" + groupNumber + ", " + range + ")";
            if (group.getImagePath() != null) {
                try {
                    byte[] image = fileStorageService.read(group.getImagePath());
                    String block = "SHARED FIGURE for questions " + range + " (group G" + groupNumber
                            + "): it is the attached image.\n" + heading;
                    return new Shared(group.getKind(), block, new QcSecondPassVerifier.Attachment(image, false), label);
                } catch (Exception e) {
                    log.warn("Could not read shared figure for group G{}: {}", groupNumber, e.getMessage());
                }
            }
            byte[] pdf = manuscriptPdf();
            if (pdf == null) {
                return null;
            }
            String where = group.getPageNumber() == null ? "in" : "on page " + group.getPageNumber() + " of";
            String block = "SHARED FIGURE for questions " + range + " (group G" + groupNumber + "): it is printed "
                    + where + " the attached manuscript PDF, next to these questions.\n" + heading;
            return new Shared(group.getKind(), block, new QcSecondPassVerifier.Attachment(pdf, true), label);
        }

        private byte[] manuscriptPdf() {
            if (!manuscriptPdfTried) {
                manuscriptPdfTried = true;
                try {
                    ManuscriptProcessingTransaction transaction =
                            transactionRepository.findById(context.transactionId()).orElse(null);
                    manuscriptPdf = transaction == null ? null : fileStorageService.read(transaction.getFilePath());
                } catch (Exception e) {
                    log.warn("Could not read manuscript PDF for shared figures: {}", e.getMessage());
                }
            }
            return manuscriptPdf;
        }
    }
}
