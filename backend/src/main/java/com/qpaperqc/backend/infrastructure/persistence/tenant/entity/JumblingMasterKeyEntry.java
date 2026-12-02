package com.qpaperqc.backend.infrastructure.persistence.tenant.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.UUID;

/** One question's correct answer letter within a {@link JumblingMasterKey}. */
@Entity
@Table(name = "jumbling_master_key_entries")
public class JumblingMasterKeyEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "master_key_id", nullable = false)
    private JumblingMasterKey masterKey;

    @Column(name = "question_number", nullable = false)
    private String questionNumber;

    @Column(name = "correct_answer", nullable = false)
    private String correctAnswer;

    public JumblingMasterKeyEntry() {
    }

    public JumblingMasterKeyEntry(String questionNumber, String correctAnswer) {
        this.questionNumber = questionNumber;
        this.correctAnswer = correctAnswer;
    }

    public UUID getId() {
        return id;
    }

    public JumblingMasterKey getMasterKey() {
        return masterKey;
    }

    public void setMasterKey(JumblingMasterKey masterKey) {
        this.masterKey = masterKey;
    }

    public String getQuestionNumber() {
        return questionNumber;
    }

    public void setQuestionNumber(String questionNumber) {
        this.questionNumber = questionNumber;
    }

    public String getCorrectAnswer() {
        return correctAnswer;
    }

    public void setCorrectAnswer(String correctAnswer) {
        this.correctAnswer = correctAnswer;
    }
}
