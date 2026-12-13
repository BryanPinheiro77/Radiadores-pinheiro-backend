package com.radiadorespinheiro.dashboard.service;

import com.radiadorespinheiro.dashboard.dto.DashboardSummaryResponse;
import com.radiadorespinheiro.category.domain.Category;
import com.radiadorespinheiro.category.repository.CategoryRepository;
import com.radiadorespinheiro.category.dto.CategoryRequest;
import com.radiadorespinheiro.category.service.CategoryService;
import com.radiadorespinheiro.dashboard.controller.DashboardController;
import com.radiadorespinheiro.product.domain.Product;
import com.radiadorespinheiro.sale.domain.SaleItem;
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
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private CategoryService categoryService;
    @Autowired private DashboardController dashboardController;

    @BeforeEach
    void clearCache() {
        saleRepository.deleteAll();
        expenseRepository.deleteAll();
        productRepository.deleteAll();
        categoryRepository.deleteAll();
        cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
    }

    @Test
    void shouldMeasurePopulatedSummaryWithoutRepeatedItemQueries() {
        List<Category> categories = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            categories.add(categoryRepository.save(Category.builder().name("Grupo " + i).build()));
        }
        List<Product> products = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            products.add(productRepository.save(Product.builder().name("Radiador " + i)
                    .costPrice(new BigDecimal("40")).salePrice(new BigDecimal("100"))
                    .stock(i % 10 == 0 ? 1 : 10).minStock(2).active(true)
                    .category(categories.get(i % 6)).build()));
        }
        LocalDate today = LocalDate.now();
        for (int i = 0; i < 60; i++) {
            Product product = products.get(i % products.size());
            Sale sale = Sale.builder().customerName("Cliente " + i).saleDate(today.atTime(10, 0))
                    .subtotal(new BigDecimal("100")).totalAmount(new BigDecimal("100")).build();
            sale.setItems(List.of(SaleItem.builder().sale(sale).product(product).description(product.getName())
                    .itemType(ItemType.PRODUCT).quantity(1).unitPrice(new BigDecimal("100"))
                    .totalPrice(new BigDecimal("100")).build()));
            saleRepository.saveAndFlush(sale);
        }
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        for (int run = 0; run < 3; run++) {
            cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
            statistics.clear();
            long started = System.nanoTime();
            var summary = dashboardService.getSummary(today, today);
            double elapsedMs = (System.nanoTime() - started) / 1_000_000.0;
            System.out.printf(Locale.ROOT, "Populated dashboard run %d: SQL=%d duration=%.2fms%n",
                    run + 1, statistics.getPrepareStatementCount(), elapsedMs);
            assertThat(statistics.getPrepareStatementCount()).isEqualTo(6);
            assertThat(summary.totalRevenue()).isEqualByComparingTo("6000");
            assertThat(summary.currentMonthReport().getFullItemsAnalysis()).hasSize(30);
            assertThat(summary.currentMonthReport().getProductsBelowMinStock()).hasSize(3);
        }
    }

    @Test
    void shouldMeasureColdSummaryAndReuseCachedResult() {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        LocalDate start = LocalDate.now().withDayOfMonth(1);

        DashboardSummaryResponse first = dashboardService.getSummary(start, start.plusMonths(1).minusDays(1));
        long coldStatements = statistics.getPrepareStatementCount();
        System.out.println("Dashboard cold SQL statements: " + coldStatements);
        assertThat(coldStatements).isEqualTo(6);
        assertThat(first.monthlyChart()).hasSize(6);
        assertThat(first.monthlyChart()).allSatisfy(point -> {
            assertThat(point.faturamento()).isZero();
            assertThat(point.despesas()).isZero();
        });

        assertThat(dashboardService.getSummary(start, start.plusMonths(1).minusDays(1))).isEqualTo(first);
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(coldStatements);
    }

    @Test
    void shouldRefreshOnlyDependenciesAffectedByEachMutation() {
        LocalDate today = LocalDate.now();
        var product = productService.create(new ProductRequest("Radiador", null,
                BigDecimal.TEN, new BigDecimal("25"), 1, 2, null));
        dashboardService.getSummary(today, today);
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();

        saleService.create(new SaleRequest("Cliente", null, null, null, List.of(
                new SaleItemRequest(ItemType.PRODUCT, product.id(), "Radiador", 1,
                        new BigDecimal("25"), null, null))));
        statistics.clear();
        var afterSale = dashboardService.getSummary(today, today);
        assertThat(afterSale.totalRevenue()).isEqualByComparingTo("25");
        assertThat(afterSale.totalExpenses()).isZero();
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(4);
        assertNoQueriesFor(statistics, "Expense");

        expenseService.save(expenseRequest("15"));
        statistics.clear();
        var afterExpense = dashboardService.getSummary(today, today);
        assertThat(afterExpense.totalRevenue()).isEqualByComparingTo("25");
        assertThat(afterExpense.totalExpenses()).isEqualByComparingTo("15");
        assertThat(afterExpense.balance()).isEqualByComparingTo("10");
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(2);
        assertNoQueriesFor(statistics, "Sale");
        assertNoQueriesFor(statistics, "Product");

        productService.update(product.id(), new ProductRequest("Radiador atualizado", null,
                new BigDecimal("12"), new BigDecimal("25"), 0, 2, null));
        statistics.clear();
        var afterProduct = dashboardService.getSummary(today, today);
        assertThat(afterProduct.currentMonthReport().getFullItemsAnalysis()).singleElement().satisfies(item -> {
            assertThat(item.itemName()).isEqualTo("Radiador atualizado");
            assertThat(item.totalCost()).isEqualByComparingTo("12");
        });
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(2);
        assertNoQueriesFor(statistics, "Expense");
    }

    @Test
    void shouldInvalidateCommercialAnalysisAfterCategoryChanges() {
        LocalDate today = LocalDate.now();
        var category = categoryService.create(new CategoryRequest("Radiadores", null));
        var product = productService.create(new ProductRequest("Radiador", null,
                BigDecimal.TEN, new BigDecimal("25"), 1, 2, category.id()));
        saleService.create(new SaleRequest("Cliente", null, null, null, List.of(
                new SaleItemRequest(ItemType.PRODUCT, product.id(), "Radiador", 1,
                        new BigDecimal("25"), null, null))));
        assertThat(dashboardService.getSummary(today, today).currentMonthReport().getFullItemsAnalysis()).hasSize(1);
        categoryService.update(category.id(), new CategoryRequest("Empréstimo", null));
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        var summary = dashboardService.getSummary(today, today);
        assertThat(summary.currentMonthReport().getFullItemsAnalysis()).isEmpty();
        assertThat(summary.totalRevenue()).isEqualByComparingTo("25");
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
    }

    @Test
    void shouldExposeBackendDurationForColdAndWarmRequests() {
        LocalDate today = LocalDate.now();
        var cold = dashboardController.getSummary(today, today);
        assertThat(cold.getHeaders().getFirst("Server-Timing")).matches("dashboard;dur=\\d+\\.\\d{2}");
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        var warm = dashboardController.getSummary(today, today);
        assertThat(warm.getHeaders().getFirst("Server-Timing")).matches("dashboard;dur=\\d+\\.\\d{2}");
        assertThat(warm.getBody()).isEqualTo(cold.getBody());
        assertThat(statistics.getPrepareStatementCount()).isZero();
    }

    private void assertNoQueriesFor(Statistics statistics, String entity) {
        long executions = java.util.Arrays.stream(statistics.getQueries()).filter(query -> query.contains(entity))
                .mapToLong(query -> statistics.getQueryStatistics(query).getExecutionCount()).sum();
        assertThat(executions).as("queries for %s", entity).isZero();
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

        var summary = dashboardService.getSummary(first, endExclusive.minusDays(1));
        assertThat(summary.currentMonthReport().getTotalRevenue()).isEqualByComparingTo("75");
        assertThat(summary.currentMonthReport().getTotalExpenses()).isEqualByComparingTo("12");
        var chart = summary.monthlyChart();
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
        assertThat(created).isNotEqualTo(original);
        assertThat(created.totalExpenses()).isEqualByComparingTo("12");
        assertThat(dashboardService.getSummary(today.minusMonths(1), today)).isNotEqualTo(otherPeriod);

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
        assertThat(withProduct).isNotEqualTo(original);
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
        assertThat(dashboardService.getSummary(today, today)).isEqualTo(original);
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
                assertThat(result.get(10, TimeUnit.SECONDS)).isEqualTo(first);
            }
        }
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(6);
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
