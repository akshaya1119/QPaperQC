package com.qpaperqc.backend.application.qc;

import static org.assertj.core.api.Assertions.assertThat;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcError;
import org.junit.jupiter.api.Test;

/**
 * 5122.pdf's QC run failed with "value too long for type character varying(30)": the AI labelled a
 * grammar finding with an issue type longer than the 30-character category column. Issue types are
 * now limited to three values, odd answers are mapped to them, and QC error fields are cut to their
 * column sizes before saving.
 */
class GrammarIssueCategoryTest {

    @Test
    void issueTypesMapToTheThreeCategories() {
        assertThat(GrammarCheckProcessor.issueCategory("SPELLING")).isEqualTo("SPELLING");
        assertThat(GrammarCheckProcessor.issueCategory(" punctuation ")).isEqualTo("PUNCTUATION");
        assertThat(GrammarCheckProcessor.issueCategory("SPELLING_AND_PUNCTUATION_ERROR_IN_OPTION")).isEqualTo("SPELLING");
        assertThat(GrammarCheckProcessor.issueCategory("Incorrect use of punctuation marks")).isEqualTo("PUNCTUATION");
        assertThat(GrammarCheckProcessor.issueCategory("SUBJECT_VERB_AGREEMENT_AND_TENSE_CONSISTENCY")).isEqualTo("GRAMMAR");
        assertThat(GrammarCheckProcessor.issueCategory(null)).isEqualTo("GRAMMAR");
        assertThat(GrammarCheckProcessor.ISSUE_TYPES).allMatch(t -> t.length() <= 30);
    }

    @Test
    void qcErrorFieldsAreCutToTheirColumnSizes() {
        ManuscriptQcError e = new ManuscriptQcError();
        e.setCategory("A_CATEGORY_NAME_THAT_IS_MUCH_LONGER_THAN_THIRTY_CHARACTERS");
        e.setLanguage("ENGLISH_AND_HINDI_MIXED_LANGUAGE");
        e.setQuestionNumber("Q" + "9".repeat(50));
        e.setSeverity("CRITICAL");
        assertThat(e.getCategory()).hasSize(30);
        assertThat(e.getLanguage()).hasSize(20);
        assertThat(e.getQuestionNumber()).hasSize(32);
        assertThat(e.getSeverity()).isEqualTo("CRITICAL");
        e.setCategory(null);
        assertThat(e.getCategory()).isNull();
    }
}
