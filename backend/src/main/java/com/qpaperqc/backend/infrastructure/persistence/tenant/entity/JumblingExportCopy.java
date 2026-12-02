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

/**
 * One copy's real export attempt within a {@link JumblingExportBatch}. {@code success}/{@code
 * errorMessage} are per-copy so one bad copy's physical-reassembly failure doesn't hide the others'
 * results — {@code storagePath} is only set when {@code success} is true.
 */
@Entity
@Table(name = "jumbling_export_copies")
public class JumblingExportCopy {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "batch_id", nullable = false)
    private JumblingExportBatch batch;

    @Column(name = "copy_index", nullable = false)
    private int copyIndex;

    @Column(name = "filename", nullable = false)
    private String filename;

    @Column(name = "series")
    private String series;

    @Column(name = "header")
    private String header;

    @Column(name = "footer")
    private String footer;

    @Column(name = "storage_path")
    private String storagePath;

    @Column(name = "success", nullable = false)
    private boolean success;

    @Column(name = "error_message")
    private String errorMessage;

    public UUID getId() {
        return id;
    }

    public JumblingExportBatch getBatch() {
        return batch;
    }

    public void setBatch(JumblingExportBatch batch) {
        this.batch = batch;
    }

    public int getCopyIndex() {
        return copyIndex;
    }

    public void setCopyIndex(int copyIndex) {
        this.copyIndex = copyIndex;
    }

    public String getFilename() {
        return filename;
    }

    public void setFilename(String filename) {
        this.filename = filename;
    }

    public String getSeries() {
        return series;
    }

    public void setSeries(String series) {
        this.series = series;
    }

    public String getHeader() {
        return header;
    }

    public void setHeader(String header) {
        this.header = header;
    }

    public String getFooter() {
        return footer;
    }

    public void setFooter(String footer) {
        this.footer = footer;
    }

    public String getStoragePath() {
        return storagePath;
    }

    public void setStoragePath(String storagePath) {
        this.storagePath = storagePath;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }
}
