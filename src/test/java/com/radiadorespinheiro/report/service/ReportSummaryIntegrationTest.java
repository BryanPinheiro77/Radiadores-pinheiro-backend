package com.radiadorespinheiro.report.service;

import com.radiadorespinheiro.category.domain.Category;
import com.radiadorespinheiro.category.repository.CategoryRepository;
import com.radiadorespinheiro.expense.domain.Expense;
import com.radiadorespinheiro.expense.domain.ExpenseCategory;
import com.radiadorespinheiro.expense.dto.ExpenseRequest;
import com.radiadorespinheiro.expense.repository.ExpenseCategoryRepository;
import com.radiadorespinheiro.expense.repository.ExpenseRepository;
import com.radiadorespinheiro.expense.service.ExpenseService;
import com.radiadorespinheiro.product.domain.Product;
import com.radiadorespinheiro.product.repository.ProductRepository;
import com.radiadorespinheiro.sale.domain.ItemType;
import com.radiadorespinheiro.sale.domain.Sale;
import com.radiadorespinheiro.sale.domain.SaleItem;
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
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:reportsummary;NON_KEYWORDS=VALUE",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.jpa.properties.hibernate.generate_statistics=true",
        "logging.level.org.hibernate.stat=OFF",
        "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=OFF"
})
@ActiveProfiles("test")
class ReportSummaryIntegrationTest {
    @Autowired private ReportSummaryService summaryService;
    @Autowired private SaleRepository saleRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private ExpenseRepository expenseRepository;
    @Autowired private ExpenseCategoryRepository expenseCategoryRepository;
    @Autowired private SaleService saleService;
    @Autowired private ExpenseService expenseService;
    @Autowired private CacheManager cacheManager;
    @Autowired private EntityManagerFactory entityManagerFactory;
    @Autowired private PlatformTransactionManager transactionManager;
    private final LocalDate day = LocalDate.now();
    private Product product;
    private ExpenseCategory expenseCategory;
    private Statistics statistics;

    @BeforeEach
    void seed() {
        saleRepository.deleteAll();
        expenseRepository.deleteAll();
        productRepository.deleteAll();
        categoryRepository.deleteAll();
        expenseCategoryRepository.deleteAll();
        Category category = categoryRepository.save(Category.builder().name("Radiadores").build());
        product = productRepository.save(Product.builder().name("Radiador").category(category)
                .costPrice(new BigDecimal("40")).salePrice(new BigDecimal("100"))
                .stock(10).minStock(2).active(true).build());
        Sale sale = Sale.builder().customerName("Cliente").saleDate(day.atTime(10, 0))
                .subtotal(new BigDecimal("100")).totalAmount(new BigDecimal("100")).build();
        sale.setItems(List.of(item(sale, null, "100")));
        saleRepository.saveAndFlush(sale);
        expenseCategory = expenseCategoryRepository.save(ExpenseCategory.builder().name("Contas").build());
        expenseRepository.save(Expense.builder().description("Conta").value(new BigDecimal("20"))
                .date(day).category(expenseCategory).build());
        cacheManager.getCacheNames().forEach(name -> cacheManager.getCache(name).clear());
        statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
    }

    @Test
    void shouldRefreshOnlyExpenseSectionsAndKeepUncategorizedExpensesOutOfChart() {
        summaryService.getSummary(day, day);
        expenseService.save(ExpenseRequest.builder().description("Sem categoria").date(day)
                .value(new BigDecimal("15")).build());
        statistics.clear();
        var result = summaryService.getSummary(day, day);
        assertThat(result.report().getTotalRevenue()).isEqualByComparingTo("100");
        assertThat(result.report().getTotalExpenses()).isEqualByComparingTo("35");
        assertThat(result.categoryExpenses()).singleElement().satisfies(row ->
                assertThat((BigDecimal) row.get("totalExpenses")).isEqualByComparingTo("20"));
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(2);
        expenseCategory.setName("Contas atualizadas");
        expenseService.saveCategory(expenseCategory);
        statistics.clear();
        assertThat(summaryService.getSummary(day, day).categoryExpenses()).singleElement().satisfies(row ->
                assertThat(row.get("categoryName")).isEqualTo("Contas atualizadas"));
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
    }

    @Test
    void shouldRefreshOnlySalesSectionsAfterSale() {
        summaryService.getSummary(day, day);
        saleService.create(new SaleRequest("Outro cliente", null, null, null, List.of(
                new SaleItemRequest(ItemType.PRODUCT, product.getId(), "Radiador", 1,
                        new BigDecimal("100"), null, null))));
        statistics.clear();
        var result = summaryService.getSummary(day, day);
        assertThat(result.report().getTotalRevenue()).isEqualByComparingTo("200");
        assertThat(result.report().getTotalExpenses()).isEqualByComparingTo("20");
        assertThat(result.categoryRevenue()).singleElement().satisfies(row ->
                assertThat((BigDecimal) row.get("totalRevenue")).isEqualByComparingTo("200"));
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(3);
    }

    @Test
    void shouldRespectHistoricalItemCategoryOverridesWhenGrouping() {
        Category first = categoryRepository.save(Category.builder().name("Histórica A").build());
        Category second = categoryRepository.save(Category.builder().name("Histórica B").build());
        Sale sale = Sale.builder().customerName("Histórico").saleDate(day.plusDays(1).atTime(10, 0))
                .subtotal(new BigDecimal("100")).totalAmount(new BigDecimal("100")).build();
        sale.setItems(List.of(item(sale, first, "50"), item(sale, second, "50")));
        saleRepository.saveAndFlush(sale);
        var result = summaryService.getSummary(day.plusDays(1), day.plusDays(1));
        assertThat(result.report().getFullItemsAnalysis()).hasSize(1);
        assertThat(result.categoryRevenue()).hasSize(2).allSatisfy(row ->
                assertThat((BigDecimal) row.get("totalRevenue")).isEqualByComparingTo("50"));
        assertThat(result.categoryProfit()).hasSize(2).allSatisfy(row ->
                assertThat((BigDecimal) row.get("totalProfit")).isEqualByComparingTo("10"));
    }

    @Test
    void shouldNotPublishUncommittedReportDuringRollback() {
        try (var executor = Executors.newSingleThreadExecutor()) {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                expenseService.save(ExpenseRequest.builder().description("Revertida").date(day)
                        .value(new BigDecimal("15")).categoryId(expenseCategory.getId()).build());
                assertThat(summaryService.getSummary(day, day).report().getTotalExpenses()).isEqualByComparingTo("35");
                var concurrent = CompletableFuture.supplyAsync(() -> summaryService.getSummary(day, day), executor)
                        .orTimeout(10, TimeUnit.SECONDS).join();
                assertThat(concurrent.report().getTotalExpenses()).isEqualByComparingTo("20");
                status.setRollbackOnly();
            });
        }
        var result = summaryService.getSummary(day, day);
        assertThat(result.report().getTotalExpenses()).isEqualByComparingTo("20");
        assertThat(result.categoryExpenses()).singleElement().satisfies(row ->
                assertThat((BigDecimal) row.get("totalExpenses")).isEqualByComparingTo("20"));
    }

    private SaleItem item(Sale sale, Category category, String amount) {
        return SaleItem.builder().sale(sale).product(product).category(category).description("Radiador")
                .itemType(ItemType.PRODUCT).quantity(1).unitPrice(new BigDecimal(amount))
                .totalPrice(new BigDecimal(amount)).build();
    }
}
