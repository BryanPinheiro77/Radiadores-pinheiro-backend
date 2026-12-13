package com.radiadorespinheiro.dashboard.service;

import com.radiadorespinheiro.dashboard.dto.DashboardSummaryResponse;
import com.radiadorespinheiro.dashboard.dto.MonthlyChartPoint;
import com.radiadorespinheiro.common.dto.MonthlyTotal;
import com.radiadorespinheiro.expense.repository.ExpenseRepository;
import com.radiadorespinheiro.report.dto.ReportResponse;
import com.radiadorespinheiro.report.service.ReportService;
import com.radiadorespinheiro.sale.repository.SaleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    private final ReportService reportService;
    private final SaleRepository saleRepository;
    private final ExpenseRepository expenseRepository;

    @Transactional(readOnly = true)
    // The chart is relative to the current month, even when the requested period is unchanged.
    // A write transaction may contain uncommitted changes; never share its snapshot.
    @Cacheable(value = "dashboard-summary",
            key = "{#start, #end, T(java.time.YearMonth).now()}", sync = true,
            condition = "!T(org.springframework.transaction.support.TransactionSynchronizationManager).isActualTransactionActive()"
                    + " || T(org.springframework.transaction.support.TransactionSynchronizationManager).isCurrentTransactionReadOnly()")
    public DashboardSummaryResponse getSummary(LocalDate start, LocalDate end) {
        ReportResponse currentMonthReport = reportService.getReport(start, end);

        BigDecimal totalRevenue = saleRepository.sumTotalAmount();
        BigDecimal totalExpenses = expenseRepository.sumValue();
        BigDecimal balance = totalRevenue.subtract(totalExpenses);

        List<MonthlyChartPoint> monthlyChart = buildLastSixMonthsChart();

        return new DashboardSummaryResponse(
                currentMonthReport,
                totalRevenue,
                totalExpenses,
                balance,
                monthlyChart
        );
    }

    private List<MonthlyChartPoint> buildLastSixMonthsChart() {
        YearMonth currentMonth = YearMonth.now();
        LocalDate firstMonthStart = currentMonth.minusMonths(5).atDay(1);
        LocalDate endExclusive = currentMonth.plusMonths(1).atDay(1);

        Map<YearMonth, BigDecimal> revenueByMonth = indexByMonth(
                saleRepository.sumTotalAmountByMonth(firstMonthStart.atStartOfDay(), endExclusive.atStartOfDay()));
        Map<YearMonth, BigDecimal> expensesByMonth = indexByMonth(
                expenseRepository.sumValueByMonth(firstMonthStart, endExclusive));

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
