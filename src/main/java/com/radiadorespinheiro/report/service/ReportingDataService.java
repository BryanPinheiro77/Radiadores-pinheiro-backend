package com.radiadorespinheiro.report.service;

import com.radiadorespinheiro.common.config.CacheConfig;
import com.radiadorespinheiro.common.dto.FinancialTotals;
import com.radiadorespinheiro.common.dto.MonthlyTotal;
import com.radiadorespinheiro.expense.repository.ExpenseRepository;
import com.radiadorespinheiro.product.repository.ProductRepository;
import com.radiadorespinheiro.report.dto.LowStockItem;
import com.radiadorespinheiro.report.dto.SalesAnalysisData;
import com.radiadorespinheiro.sale.repository.SaleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReportingDataService {
    private final SaleRepository saleRepository;
    private final ExpenseRepository expenseRepository;
    private final ProductRepository productRepository;
    private final ReportService reportService;

    @Cacheable(value = "dashboard-revenue", sync = true, condition = CacheConfig.SAFE_READ_CONDITION)
    public FinancialTotals revenue(LocalDate start, LocalDate end) {
        return saleRepository.summarize(start.atStartOfDay(), end.plusDays(1).atStartOfDay());
    }

    @Cacheable(value = "dashboard-revenue-monthly", sync = true, condition = CacheConfig.SAFE_READ_CONDITION)
    public List<MonthlyTotal> monthlyRevenue(YearMonth chartMonth) {
        return saleRepository.sumTotalAmountByMonth(chartMonth.minusMonths(5).atDay(1).atStartOfDay(),
                chartMonth.plusMonths(1).atDay(1).atStartOfDay());
    }

    @Cacheable(value = "dashboard-expenses", sync = true, condition = CacheConfig.SAFE_READ_CONDITION)
    public FinancialTotals expenses(LocalDate start, LocalDate end) {
        return expenseRepository.summarize(start, end.plusDays(1));
    }

    @Cacheable(value = "dashboard-expenses-monthly", sync = true, condition = CacheConfig.SAFE_READ_CONDITION)
    public List<MonthlyTotal> monthlyExpenses(YearMonth chartMonth) {
        return expenseRepository.sumValueByMonth(chartMonth.minusMonths(5).atDay(1), chartMonth.plusMonths(1).atDay(1));
    }

    @Cacheable(value = "dashboard-sales-analysis", sync = true, condition = CacheConfig.SAFE_READ_CONDITION)
    public SalesAnalysisData salesAnalysis(LocalDate start, LocalDate end) {
        return reportService.getSalesAnalysisData(start, end);
    }

    @Cacheable(value = "report-expense-categories", sync = true, condition = CacheConfig.SAFE_READ_CONDITION)
    public List<Map<String, Object>> expenseCategories(LocalDate start, LocalDate end) {
        return reportService.getCategoryExpenses(start, end);
    }

    @Cacheable(value = "dashboard-stock", sync = true, condition = CacheConfig.SAFE_READ_CONDITION)
    public List<LowStockItem> lowStock() {
        return productRepository.findBelowMinStock();
    }
}
