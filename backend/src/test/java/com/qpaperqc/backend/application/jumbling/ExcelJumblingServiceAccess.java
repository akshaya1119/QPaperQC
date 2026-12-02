package com.qpaperqc.backend.application.jumbling;

import com.qpaperqc.backend.application.idml.JumblingIdmlAssemblyService;

import java.util.List;

/** Lets tests in other packages run the As Per Excel page planner. */
public final class ExcelJumblingServiceAccess {
    private ExcelJumblingServiceAccess() {
    }

    public static List<Integer> plan(String label, List<String> order, JumblingIdmlAssemblyService.Measure measure,
                                     int contentPages, List<String> errors) {
        return ExcelJumblingService.planPages(label, order, measure, contentPages, errors).sizes();
    }
}
