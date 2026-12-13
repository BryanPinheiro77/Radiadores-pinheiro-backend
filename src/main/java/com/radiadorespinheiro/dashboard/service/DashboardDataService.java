package com.radiadorespinheiro.dashboard.service;

import com.radiadorespinheiro.common.config.CacheConfig;
import com.radiadorespinheiro.common.dto.FinancialTotals;
import com.radiadorespinheiro.common.dto.MonthlyTotal;
import com.radiadorespinheiro.expense.repository.ExpenseRepository;
import com.radiadorespinheiro.product.repository.ProductRepository;
import com.radiadorespinheiro.report.dto.LowStockItem;
import com.radiadorespinheiro.report.dto.SalesItemAnalysisDTO;
import com.radiadorespinheiro.report.service.ReportService;
import com.radiadorespinheiro.sale.repository.SaleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DashboardDataService {
    private final SaleRepository saleRepository;
    private final ExpenseRepository expenseRepository;
    private final ProductRepository productRepository;
    private final ReportService reportService;

    public record FinancialData(FinancialTotals totals, List<MonthlyTotal> months) { }

    @Cacheable(value = "dashboard-revenue", sync = true, condition = CacheConfig.SAFE_READ_CONDITION)
    public FinancialData revenue(LocalDate start, LocalDate end, YearMonth chartMonth) {
        return new FinancialData(
                saleRepository.summarize(start.atStartOfDay(), end.plusDays(1).atStartOfDay()),
                saleRepository.sumTotalAmountByMonth(chartMonth.minusMonths(5).atDay(1).atStartOfDay(),
                        chartMonth.plusMonths(1).atDay(1).atStartOfDay()));
    }

    @Cacheable(value = "dashboard-expenses", sync = true, condition = CacheConfig.SAFE_READ_CONDITION)
    public FinancialData expenses(LocalDate start, LocalDate end, YearMonth chartMonth) {
        return new FinancialData(
                expenseRepository.summarize(start, end.plusDays(1)),
                expenseRepository.sumValueByMonth(chartMonth.minusMonths(5).atDay(1), chartMonth.plusMonths(1).atDay(1)));
    }

    @Cacheable(value = "dashboard-sales-analysis", sync = true, condition = CacheConfig.SAFE_READ_CONDITION)
    public List<SalesItemAnalysisDTO> salesAnalysis(LocalDate start, LocalDate end) {
        return reportService.getSalesItemsAnalysis(start, end);
    }

    @Cacheable(value = "dashboard-stock", sync = true, condition = CacheConfig.SAFE_READ_CONDITION)
    public List<LowStockItem> lowStock() {
        return productRepository.findBelowMinStock();
    }
}
