package com.radiadorespinheiro.report.service;

import com.radiadorespinheiro.report.dto.ReportSummaryResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;

@Service
@RequiredArgsConstructor
public class ReportSummaryService {
    private final ReportingDataService dataService;

    public ReportSummaryResponse getSummary(LocalDate start, LocalDate end) {
        var revenue = dataService.revenue(start, end);
        var expenses = dataService.expenses(start, end);
        var sales = dataService.salesAnalysis(start, end);
        var report = ReportService.assembleReport(revenue.periodTotal(), expenses.periodTotal(), sales.items(), dataService.lowStock());
        return new ReportSummaryResponse(report, sales.categoryRevenue(), dataService.expenseCategories(start, end), sales.categoryProfit());
    }
}
