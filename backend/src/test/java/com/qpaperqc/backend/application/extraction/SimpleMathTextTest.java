package com.qpaperqc.backend.application.extraction;

import com.qpaperqc.backend.application.extraction.SimpleMathText.Run;
import com.qpaperqc.backend.application.extraction.SimpleMathText.ScriptType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class SimpleMathTextTest {

    private static String flat(String latex) {
        Optional<List<Run>> runs = SimpleMathText.tryConvert(latex);
        assertThat(runs).as(latex).isPresent();
        StringBuilder out = new StringBuilder();
        for (Run run : runs.get()) {
            out.append(switch (run.scriptType()) {
                case SUPERSCRIPT -> "^[" + run.text() + "]";
                case SUBSCRIPT -> "_[" + run.text() + "]";
                case NORMAL -> run.text();
            });
        }
        return out.toString();
    }

    /** 9141 Q2: hapticity options were exported as the raw code "\eta^2". */
    @Test
    void greekLettersWithScripts() {
        assertThat(flat("\\eta^2")).isEqualTo("η^[2]");
        assertThat(flat("\\eta^n")).isEqualTo("η^[n]");
        assertThat(flat("\\eta")).isEqualTo("η");
        assertThat(flat("\\Delta H = -40\\,\\text{kJ}")).isEqualTo("ΔH = -40 kJ");
        assertThat(flat("\\lambda_{max}")).isEqualTo("λ_[max]");
        assertThat(flat("x^{\\alpha}")).isEqualTo("x^[α]");
    }

    @Test
    void chemistryAndPhysicsNotation() {
        assertThat(flat("\\text{CO}_2")).isEqualTo("CO_[2]");
        assertThat(flat("\\mathrm{H_2O}")).isEqualTo("H_[2]O");
        assertThat(flat("25^\\circ C")).isEqualTo("25^[°] C");
        assertThat(flat("N_2 + 3H_2 \\rightleftharpoons 2NH_3")).isEqualTo("N_[2] + 3H_[2] ⇌ 2NH_[3]");
        assertThat(flat("\\left(a+b\\right)^2")).isEqualTo("(a+b)^[2]");
        assertThat(flat("x \\le 5")).isEqualTo("x ≤ 5");
        assertThat(flat("x \\in A")).isEqualTo("x ∈ A");
        assertThat(flat("\\infty")).isEqualTo("∞");
    }

    @Test
    void accentsFunctionsAndSets() {
        assertThat(flat("\\vec{E}")).isEqualTo("E\u20D7");
        assertThat(flat("\\hat{n}")).isEqualTo("n\u0302");
        assertThat(flat("\\overline{AB}")).isEqualTo("A\u0305B\u0305");
        assertThat(flat("2d \\sin\\theta = n\\lambda")).isEqualTo("2d sin\u2009θ = nλ");
        assertThat(flat("\\mathbb{R}")).isEqualTo("ℝ");
        assertThat(flat("\\langle i|H|f \\rangle")).isEqualTo("⟨ i|H|f ⟩");
        assertThat(flat("{\\lambda} N")).isEqualTo("λ N");
    }

    @Test
    void blanksAndDamagedCommands() {
        assertThat(flat("a ______")).isEqualTo("a ______");
        // "\\text" whose "\\t" was decoded as a tab on the way in
        assertThat(flat("\text{CH}_3")).isEqualTo("CH_[3]");
        assertThat(flat("300-360^\text{o}C")).isEqualTo("300-360^[o]C");
    }

    @Test
    void unknownCommandsStillFallBack() {
        assertThat(SimpleMathText.tryConvert("\\int_0^1 x\\,dx")).isEmpty();
        assertThat(SimpleMathText.tryConvert("\\leqslant")).isEmpty();
    }

    @Test
    void scriptTypesAreReported() {
        assertThat(SimpleMathText.tryConvert("\\eta^2").orElseThrow())
                .containsExactly(new Run("η", ScriptType.NORMAL), new Run("2", ScriptType.SUPERSCRIPT));
    }
}
