package com.radiadorespinheiro.report.service;

import com.radiadorespinheiro.category.domain.Category;
import com.radiadorespinheiro.category.repository.CategoryRepository;
import com.radiadorespinheiro.expense.domain.Expense;
import com.radiadorespinheiro.expense.domain.ExpenseCategory;
import com.radiadorespinheiro.expense.repository.ExpenseCategoryRepository;
import com.radiadorespinheiro.expense.repository.ExpenseRepository;
import com.radiadorespinheiro.expense.service.ExpenseService;
import com.radiadorespinheiro.dashboard.service.DashboardService;
import com.radiadorespinheiro.product.domain.Product;
import com.radiadorespinheiro.product.repository.ProductRepository;
import com.radiadorespinheiro.product.service.ProductService;
import com.radiadorespinheiro.sale.domain.ItemType;
import com.radiadorespinheiro.sale.domain.Sale;
import com.radiadorespinheiro.sale.domain.SaleItem;
import com.radiadorespinheiro.sale.repository.SaleRepository;
import com.radiadorespinheiro.sale.service.SaleService;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:readperf;NON_KEYWORDS=VALUE",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "spring.jpa.properties.hibernate.query.fail_on_pagination_over_collection_fetch=true",
        "logging.level.org.hibernate.stat=OFF",
        "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=OFF"
})
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ReadPerformanceIntegrationTest {
    @Autowired private SaleRepository saleRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private ExpenseRepository expenseRepository;
    @Autowired private ExpenseCategoryRepository expenseCategoryRepository;
    @Autowired private SaleService saleService;
    @Autowired private ProductService productService;
    @Autowired private ExpenseService expenseService;
    @Autowired private ReportSummaryService summaryService;
    @Autowired private DashboardService dashboardService;
    @Autowired private CacheManager cacheManager;
    @Autowired private EntityManagerFactory entityManagerFactory;
    private Statistics statistics;
    private final LocalDate start = LocalDate.now().withDayOfMonth(1);
    private final LocalDate end = start.plusMonths(1).minusDays(1);
    private Long categoryId;
    private Long expenseCategoryId;

    @BeforeAll
    void seed() {
        statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        List<Category> categories = new ArrayList<>();
        List<ExpenseCategory> expenseCategories = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            categories.add(categoryRepository.save(Category.builder().name("Grupo " + i).build()));
            expenseCategories.add(expenseCategoryRepository.save(ExpenseCategory.builder().name("Despesa " + i).build()));
        }
        categoryId = categories.get(0).getId();
        expenseCategoryId = expenseCategories.get(0).getId();
        for (int i = 0; i < 60; i++) {
            Product product = productRepository.save(Product.builder().name(String.format("Radiador %02d", i))
                    .category(categories.get(i % 12)).costPrice(new BigDecimal("40"))
                    .salePrice(new BigDecimal("100")).stock(100).minStock(2).active(true).build());
            Sale sale = Sale.builder().customerName("Cliente " + i).saleDate(start.atTime(10, 0).plusMinutes(i))
                    .subtotal(new BigDecimal("100")).totalAmount(new BigDecimal("100")).build();
            sale.setItems(List.of(SaleItem.builder().sale(sale).product(product).description(product.getName())
                    .itemType(ItemType.PRODUCT).quantity(1).unitPrice(new BigDecimal("100"))
                    .totalPrice(new BigDecimal("100")).build()));
            saleRepository.saveAndFlush(sale);
            expenseRepository.save(Expense.builder().description("Despesa " + i).date(start)
                    .value(new BigDecimal("20")).category(expenseCategories.get(i % 12)).build());
        }
    }

    @BeforeEach
    void resetMeasurements() {
        cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
        statistics.clear();
    }

    @Test
    void shouldMeasureSalesPage() {
        var result = saleService.findAll(PageRequest.of(0, 20, Sort.by("saleDate").descending()));
        assertThat(result.getContent()).hasSize(20).allSatisfy(sale -> assertThat(sale.items()).hasSize(1));
        assertThat(result.getTotalElements()).isEqualTo(60);
        System.out.println("Sales page SQL=" + statistics.getPrepareStatementCount());
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(3);
    }

    @Test
    void shouldMeasureProductsPage() {
        var result = productService.findAll(null, null, null, PageRequest.of(0, 20, Sort.by("name")));
        assertThat(result.getContent()).hasSize(20).allSatisfy(product -> assertThat(product.categoryName()).isNotBlank());
        assertThat(result.getTotalElements()).isEqualTo(60);
        System.out.println("Products page SQL=" + statistics.getPrepareStatementCount());
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(2);
    }

    @Test
    void shouldMeasureExpensesPage() {
        var result = expenseService.findAll(PageRequest.of(0, 20, Sort.by("date").descending()));
        assertThat(result.getContent()).hasSize(20).allSatisfy(expense -> assertThat(expense.getCategoryName()).isNotBlank());
        assertThat(result.getTotalElements()).isEqualTo(60);
        System.out.println("Expenses page SQL=" + statistics.getPrepareStatementCount());
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(2);
    }

    @Test
    void shouldMeasureCompleteReport() {
        var result = summaryService.getSummary(start, end);
        assertThat(result.report().getTotalRevenue()).isEqualByComparingTo("6000");
        assertThat(result.report().getTotalExpenses()).isEqualByComparingTo("1200");
        assertThat(result.report().getFullItemsAnalysis()).hasSize(60);
        assertThat(result.categoryRevenue()).hasSize(12).allSatisfy(row ->
                assertThat((BigDecimal) row.get("totalRevenue")).isEqualByComparingTo("500"));
        assertThat(result.categoryExpenses()).hasSize(12).allSatisfy(row ->
                assertThat((BigDecimal) row.get("totalExpenses")).isEqualByComparingTo("100"));
        assertThat(result.categoryProfit()).hasSize(12).allSatisfy(row ->
                assertThat((BigDecimal) row.get("totalProfit")).isEqualByComparingTo("300"));
        System.out.println("Complete report SQL=" + statistics.getPrepareStatementCount());
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(5);
        statistics.clear();
        assertThat(summaryService.getSummary(start, end)).isEqualTo(result);
        assertThat(statistics.getPrepareStatementCount()).isZero();
    }

    @Test
    void shouldReuseDashboardCalculationsInReport() {
        dashboardService.getSummary(start, end);
        statistics.clear();
        assertThat(summaryService.getSummary(start, end).categoryExpenses()).hasSize(12);
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
    }

    @Test
    void shouldPreserveSortedSalesPaginationAndCapPageSize() {
        var first = saleService.findAll(PageRequest.of(0, 20, Sort.by("saleDate").descending()));
        statistics.clear();
        var second = saleService.findAll(PageRequest.of(1, 20, Sort.by("saleDate").descending()));
        assertThat(second.getTotalElements()).isEqualTo(60);
        assertThat(second.getNumber()).isEqualTo(1);
        assertThat(second.getContent()).hasSize(20).allSatisfy(sale -> assertThat(sale.items()).hasSize(1));
        assertThat(second.getContent().stream().map(sale -> sale.id()).toList())
                .isSortedAccordingTo(java.util.Comparator.reverseOrder())
                .doesNotContainAnyElementsOf(first.getContent().stream().map(sale -> sale.id()).toList());
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(3);
        var capped = saleService.findAll(PageRequest.of(0, 500));
        assertThat(capped.getSize()).isEqualTo(50);
        assertThat(capped.getContent()).hasSize(50);
        var empty = saleService.findAll(PageRequest.of(20, 20));
        assertThat(empty).isEmpty();
        assertThat(empty.getTotalElements()).isEqualTo(60);
    }

    @Test
    void shouldJoinCategoriesWithFiltersAndRetainCounts() {
        var products = productService.findAll("Radiador", categoryId, true, PageRequest.of(0, 20));
        assertThat(products.getTotalElements()).isEqualTo(5);
        assertThat(products.getContent()).hasSize(5).allSatisfy(product -> assertThat(product.categoryName()).isEqualTo("Grupo 0"));
        assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(2);
        statistics.clear();
        var expenses = expenseService.filter(start, end, expenseCategoryId, PageRequest.of(0, 20));
        assertThat(expenses.getTotalElements()).isEqualTo(5);
        assertThat(expenses.getContent()).hasSize(5).allSatisfy(expense -> assertThat(expense.getCategoryName()).isEqualTo("Despesa 0"));
        assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(2);
    }
}
