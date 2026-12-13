package com.radiadorespinheiro.dashboard.service;

import com.radiadorespinheiro.dashboard.dto.DashboardSummaryResponse;
import com.radiadorespinheiro.dashboard.dto.MonthlyChartPoint;
import com.radiadorespinheiro.common.dto.MonthlyTotal;
import com.radiadorespinheiro.report.dto.ReportResponse;
import com.radiadorespinheiro.report.service.ReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Service
@RequiredArgsConstructor
public class DashboardService {

    private final DashboardDataService dataService;

    // Compose one HTTP response from independently cached dependencies.
    public DashboardSummaryResponse getSummary(LocalDate start, LocalDate end) {
        YearMonth chartMonth = YearMonth.now();
        var revenue = dataService.revenue(start, end, chartMonth);
        var expenses = dataService.expenses(start, end, chartMonth);
        ReportResponse currentMonthReport = ReportService.assembleReport(
                revenue.totals().periodTotal(), expenses.totals().periodTotal(),
                dataService.salesAnalysis(start, end), dataService.lowStock());

        BigDecimal totalRevenue = revenue.totals().total();
        BigDecimal totalExpenses = expenses.totals().total();
        BigDecimal balance = totalRevenue.subtract(totalExpenses);

        List<MonthlyChartPoint> monthlyChart = buildLastSixMonthsChart(chartMonth, revenue.months(), expenses.months());

        return new DashboardSummaryResponse(
                currentMonthReport,
                totalRevenue,
                totalExpenses,
                balance,
                monthlyChart
        );
    }

    private List<MonthlyChartPoint> buildLastSixMonthsChart(YearMonth currentMonth,
                                                          List<MonthlyTotal> revenue, List<MonthlyTotal> expenses) {
        Map<YearMonth, BigDecimal> revenueByMonth = indexByMonth(revenue);
        Map<YearMonth, BigDecimal> expensesByMonth = indexByMonth(expenses);

        return IntStream.rangeClosed(0, 5)
                .map(i -> 5 - i)
                .mapToObj(offset -> {
                    YearMonth month = currentMonth.minusMonths(offset);

                    return new MonthlyChartPoint(
                            formatMonthLabel(month.atDay(1)),
                            revenueByMonth.getOrDefault(month, BigDecimal.ZERO),
                            expensesByMonth.getOrDefault(month, BigDecimal.ZERO)
                    );
                })
                .toList();
    }

    private Map<YearMonth, BigDecimal> indexByMonth(List<MonthlyTotal> totals) {
        return totals.stream().collect(Collectors.toMap(
                row -> YearMonth.of(row.year(), row.month()), MonthlyTotal::total));
    }

    private String formatMonthLabel(LocalDate date) {
        String month = date.getMonth().getDisplayName(TextStyle.SHORT, new Locale("pt", "BR"));
        String year = String.valueOf(date.getYear()).substring(2);
        return month + "/" + year;
    }
}
