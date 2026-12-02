package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.application.extraction.UnderlineMarkup;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcError;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

/** A run's detected errors as a single flat sheet — one row per error, for the Error Processing screen's download. */
@Service
public class ManuscriptQcExcelExportService {

    private static final String[] HEADERS = {
            "Rule", "Question #", "Original Text", "Suggested Correction", "Description", "Status",
    };

    public byte[] export(List<ManuscriptQcError> errors) {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("QC Errors");

            Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            CellStyle headerStyle = workbook.createCellStyle();
            headerStyle.setFont(headerFont);

            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < HEADERS.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(HEADERS[i]);
                cell.setCellStyle(headerStyle);
            }

            int rowIndex = 1;
            for (ManuscriptQcError error : errors) {
                Row row = sheet.createRow(rowIndex++);
                row.createCell(0).setCellValue(error.getRuleName());
                row.createCell(1).setCellValue(error.getQuestionNumber() != null ? error.getQuestionNumber() : "");
                // Underlining captured at extraction (<u>…</u>) shows as real underline formatting.
                UnderlineMarkup.writeCell(row.createCell(2), error.getDetectedText(), workbook);
                UnderlineMarkup.writeCell(row.createCell(3), error.getSuggestedCorrection(), workbook);
                UnderlineMarkup.writeCell(row.createCell(4), error.getDescription(), workbook);
                row.createCell(5).setCellValue(error.getStatus());
            }

            for (int i = 0; i < HEADERS.length; i++) {
                sheet.autoSizeColumn(i);
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
