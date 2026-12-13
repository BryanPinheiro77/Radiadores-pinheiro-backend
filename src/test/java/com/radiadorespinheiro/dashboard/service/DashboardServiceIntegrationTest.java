package com.radiadorespinheiro.dashboard.service;

import com.radiadorespinheiro.dashboard.dto.DashboardSummaryResponse;
import com.radiadorespinheiro.expense.domain.Expense;
import com.radiadorespinheiro.expense.dto.ExpenseRequest;
import com.radiadorespinheiro.expense.repository.ExpenseRepository;
import com.radiadorespinheiro.expense.service.ExpenseService;
import com.radiadorespinheiro.product.dto.ProductRequest;
import com.radiadorespinheiro.product.repository.ProductRepository;
import com.radiadorespinheiro.product.service.ProductService;
import com.radiadorespinheiro.sale.domain.ItemType;
import com.radiadorespinheiro.sale.domain.Sale;
import com.radiadorespinheiro.sale.dto.SaleItemRequest;
import com.radiadorespinheiro.sale.dto.SaleRequest;
import com.radiadorespinheiro.sale.repository.SaleRepository;
import com.radiadorespinheiro.sale.service.SaleService;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.time.format.TextStyle;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:dashboardtest;NON_KEYWORDS=VALUE",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "logging.level.org.hibernate.stat=OFF",
        "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=OFF"
})
@ActiveProfiles("test")
class DashboardServiceIntegrationTest {
    @Autowired private DashboardService dashboardService;
    @Autowired private CacheManager cacheManager;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @Autowired private SaleRepository saleRepository;
    @Autowired private ExpenseRepository expenseRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private ExpenseService expenseService;
    @Autowired private SaleService saleService;
    @Autowired private ProductService productService;
    @Autowired private PlatformTransactionManager transactionManager;

    @BeforeEach
    void clearCache() {
        saleRepository.deleteAll();
        expenseRepository.deleteAll();
        productRepository.deleteAll();
        cacheManager.getCache("dashboard-summary").clear();
    }

    @Test
    void shouldMeasureColdSummaryAndReuseCachedResult() {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        LocalDate start = LocalDate.now().withDayOfMonth(1);

        DashboardSummaryResponse first = dashboardService.getSummary(start, start.plusMonths(1).minusDays(1));
        long coldStatements = statistics.getPrepareStatementCount();
        System.out.println("Dashboard cold SQL statements: " + coldStatements);
        assertThat(coldStatements).isEqualTo(8);
        assertThat(first.monthlyChart()).hasSize(6);
        assertThat(first.monthlyChart()).allSatisfy(point -> {
            assertThat(point.faturamento()).isZero();
            assertThat(point.despesas()).isZero();
        });

        assertThat(dashboardService.getSummary(start, start.plusMonths(1).minusDays(1))).isSameAs(first);
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(coldStatements);
    }

    @Test
    void shouldGroupMonthsAndIncludeLastFractionOfSecondWithoutIncludingOutsideDates() {
        YearMonth current = YearMonth.now();
        LocalDate first = current.minusMonths(5).atDay(1);
        LocalDate endExclusive = current.plusMonths(1).atDay(1);
        saveSale(first.minusDays(1), "1000.00");
        saveSale(first, "10.00");
        saveSale(first.plusDays(1), "20.00");
        saveSale(current.atEndOfMonth(), "45.00");
        saveSale(endExclusive, "2000.00");
        saveExpense(first.minusDays(1), "3000.00");
        saveExpense(first, "3.00");
        saveExpense(first.plusDays(1), "4.00");
        saveExpense(current.atEndOfMonth(), "5.00");
        saveExpense(endExclusive, "4000.00");

        var chart = dashboardService.getSummary(first, endExclusive.minusDays(1)).monthlyChart();
        assertThat(chart).hasSize(6);
        for (int i = 0; i < 6; i++) {
            YearMonth month = current.minusMonths(5 - i);
            String label = month.getMonth().getDisplayName(TextStyle.SHORT, Locale.forLanguageTag("pt-BR"))
                    + "/" + String.valueOf(month.getYear()).substring(2);
            assertThat(chart.get(i).mes()).isEqualTo(label);
            assertThat(chart.get(i).faturamento()).isEqualByComparingTo(i == 0 ? "30" : i == 5 ? "45" : "0");
            assertThat(chart.get(i).despesas()).isEqualByComparingTo(i == 0 ? "7" : i == 5 ? "5" : "0");
        }

        // A fixed cross-year interval also verifies that January totals from different years never merge.
        saveSale(LocalDate.of(2024, 1, 1), "11.00");
        saveSale(LocalDate.of(2025, 1, 1), "22.00");
        saveExpense(LocalDate.of(2024, 1, 1), "1.00");
        saveExpense(LocalDate.of(2025, 1, 1), "2.00");
        var sales = saleRepository.sumTotalAmountByMonth(
                LocalDate.of(2024, 1, 1).atStartOfDay(), LocalDate.of(2025, 2, 1).atStartOfDay());
        assertThat(sales).anySatisfy(row -> {
            assertThat(row.year()).isEqualTo(2024);
            assertThat(row.month()).isEqualTo(1);
            assertThat(row.total()).isEqualByComparingTo("11");
        }).anySatisfy(row -> {
            assertThat(row.year()).isEqualTo(2025);
            assertThat(row.month()).isEqualTo(1);
            assertThat(row.total()).isEqualByComparingTo("22");
        });
        var expenses = expenseRepository.sumValueByMonth(LocalDate.of(2024, 1, 1), LocalDate.of(2025, 2, 1));
        assertThat(expenses).anySatisfy(row -> {
            assertThat(row.year()).isEqualTo(2024);
            assertThat(row.total()).isEqualByComparingTo("1");
        }).anySatisfy(row -> {
            assertThat(row.year()).isEqualTo(2025);
            assertThat(row.total()).isEqualByComparingTo("2");
        });
    }

    @Test
    void shouldInvalidateAllPeriodsAfterExpenseChanges() {
        LocalDate today = LocalDate.now();
        var original = dashboardService.getSummary(today, today);
        var otherPeriod = dashboardService.getSummary(today.minusMonths(1), today);
        var expense = expenseService.save(expenseRequest("12.00"));
        var created = dashboardService.getSummary(today, today);
        assertThat(created).isNotSameAs(original);
        assertThat(created.totalExpenses()).isEqualByComparingTo("12");
        assertThat(dashboardService.getSummary(today.minusMonths(1), today)).isNotSameAs(otherPeriod);

        expenseService.update(expense.getId(), expenseRequest("20.00"));
        assertThat(dashboardService.getSummary(today, today).totalExpenses()).isEqualByComparingTo("20");
        expenseService.delete(expense.getId());
        assertThat(dashboardService.getSummary(today, today).totalExpenses()).isZero();
    }

    @Test
    void shouldInvalidateAfterSaleAndProductChanges() {
        LocalDate today = LocalDate.now();
        var original = dashboardService.getSummary(today, today);
        var product = productService.create(new ProductRequest("Radiador", null,
                BigDecimal.TEN, new BigDecimal("25"), 1, 2, null));
        var withProduct = dashboardService.getSummary(today, today);
        assertThat(withProduct).isNotSameAs(original);
        assertThat(withProduct.currentMonthReport().getProductsBelowMinStock()).hasSize(1);

        var sale = saleService.create(new SaleRequest("Cliente", null, null, null, List.of(
                new SaleItemRequest(ItemType.PRODUCT, product.id(), "Radiador", 1,
                        new BigDecimal("25"), null, null))));
        var withSale = dashboardService.getSummary(today, today);
        assertThat(withSale.totalRevenue()).isEqualByComparingTo("25");
        assertThat(withSale.currentMonthReport().getProductsBelowMinStock().get(0).getCurrentStock()).isZero();
        saleService.delete(sale.id());
        assertThat(dashboardService.getSummary(today, today).totalRevenue()).isZero();
    }

    @Test
    void shouldDeferInvalidationUntilCommitAndPreserveCacheOnRollback() {
        LocalDate today = LocalDate.now();
        var original = dashboardService.getSummary(today, today);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            expenseService.save(expenseRequest("12.00"));
            assertThat(dashboardService.getSummary(today, today).totalExpenses()).isEqualByComparingTo("12");
            status.setRollbackOnly();
        });
        assertThat(dashboardService.getSummary(today, today)).isSameAs(original);
        assertThat(expenseRepository.count()).isZero();

        transaction.executeWithoutResult(status -> {
            expenseService.save(expenseRequest("15.00"));
            assertThat(dashboardService.getSummary(today, today).totalExpenses()).isEqualByComparingTo("15");
        });
        assertThat(dashboardService.getSummary(today, today).totalExpenses()).isEqualByComparingTo("15");
    }

    @Test
    void shouldNotPublishUncommittedSummaryOnColdCache() {
        LocalDate today = LocalDate.now();
        try (var executor = Executors.newSingleThreadExecutor()) {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                expenseService.save(expenseRequest("12.00"));
                assertThat(dashboardService.getSummary(today, today).totalExpenses()).isEqualByComparingTo("12");
                var concurrentRead = CompletableFuture.supplyAsync(
                                () -> dashboardService.getSummary(today, today), executor)
                        .orTimeout(10, TimeUnit.SECONDS).join();
                assertThat(concurrentRead.totalExpenses()).isZero();
                status.setRollbackOnly();
            });
        }
        assertThat(expenseRepository.count()).isZero();
        assertThat(dashboardService.getSummary(today, today).totalExpenses()).isZero();
    }

    @Test
    void shouldLoadConcurrentRequestsForSamePeriodOnlyOnce() throws Exception {
        LocalDate today = LocalDate.now();
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(6)) {
            List<Future<DashboardSummaryResponse>> results = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                results.add(executor.submit(() -> {
                    assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                    return dashboardService.getSummary(today, today);
                }));
            }
            start.countDown();
            var first = results.get(0).get(10, TimeUnit.SECONDS);
            for (var result : results) {
                assertThat(result.get(10, TimeUnit.SECONDS)).isSameAs(first);
            }
        }
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(8);
    }

    private void saveSale(LocalDate date, String amount) {
        saleRepository.saveAndFlush(Sale.builder().customerName("Cliente")
                .saleDate(date.atTime(23, 59, 59, 999_999_000))
                .subtotal(new BigDecimal(amount)).totalAmount(new BigDecimal(amount))
                .items(List.of()).build());
    }

    private void saveExpense(LocalDate date, String amount) {
        expenseRepository.saveAndFlush(Expense.builder().description("Despesa")
                .date(date).value(new BigDecimal(amount)).build());
    }

    private ExpenseRequest expenseRequest(String amount) {
        return ExpenseRequest.builder().description("Despesa").date(LocalDate.now())
                .value(new BigDecimal(amount)).build();
    }
}
