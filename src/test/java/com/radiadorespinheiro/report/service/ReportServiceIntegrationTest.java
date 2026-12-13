package com.radiadorespinheiro.report.service;

import com.radiadorespinheiro.category.domain.Category;
import com.radiadorespinheiro.category.repository.CategoryRepository;
import com.radiadorespinheiro.product.domain.Product;
import com.radiadorespinheiro.product.repository.ProductRepository;
import com.radiadorespinheiro.report.dto.ReportResponse;
import com.radiadorespinheiro.sale.domain.ItemType;
import com.radiadorespinheiro.sale.domain.Sale;
import com.radiadorespinheiro.sale.domain.SaleItem;
import com.radiadorespinheiro.sale.repository.SaleRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.jpa.open-in-view=false",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.datasource.url=jdbc:h2:mem:reporttest;NON_KEYWORDS=VALUE"
})
@ActiveProfiles("test")
class ReportServiceIntegrationTest {

    @Autowired
    private ReportService reportService;

    @Autowired
    private SaleRepository saleRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Test
    void shouldIncludeAllItemsAtLastFractionOfDayAndExcludeNextMidnight() {
        Category category = categoryRepository.save(Category.builder().name("Serviços fim do dia").build());
        LocalDate day = LocalDate.of(2026, 6, 30);
        Sale late = Sale.builder().customerName("Cliente fim do dia")
                .saleDate(day.atTime(23, 59, 59, 999_999_000))
                .subtotal(new BigDecimal("80")).totalAmount(new BigDecimal("80")).build();
        late.setItems(List.of(
                SaleItem.builder().sale(late).description("Serviço A").category(category).quantity(1)
                        .unitPrice(new BigDecimal("50")).totalPrice(new BigDecimal("50"))
                        .serviceCost(new BigDecimal("5")).itemType(ItemType.SERVICE).build(),
                SaleItem.builder().sale(late).description("Serviço B").category(category).quantity(1)
                        .unitPrice(new BigDecimal("30")).totalPrice(new BigDecimal("30"))
                        .serviceCost(new BigDecimal("2")).itemType(ItemType.SERVICE).build()));
        saleRepository.saveAndFlush(late);
        Sale midnight = Sale.builder().customerName("Cliente dia seguinte")
                .saleDate(day.plusDays(1).atStartOfDay())
                .subtotal(new BigDecimal("100")).totalAmount(new BigDecimal("100")).build();
        midnight.setItems(List.of(SaleItem.builder().sale(midnight).description("Próximo dia").category(category)
                .quantity(1).unitPrice(new BigDecimal("100")).totalPrice(new BigDecimal("100"))
                .itemType(ItemType.SERVICE).build()));
        saleRepository.saveAndFlush(midnight);

        ReportResponse report = reportService.getReport(day, day);
        assertThat(report.getTotalRevenue()).isEqualByComparingTo("80");
        assertThat(report.getFullItemsAnalysis()).hasSize(2).allSatisfy(item ->
                assertThat(item.totalQuantitySold()).isEqualTo(1));
        assertThat(reportService.getCategoryRevenue(day, day)).singleElement().satisfies(row ->
                assertThat((BigDecimal) row.get("totalRevenue")).isEqualByComparingTo("80"));
        assertThat(reportService.getCategoryProfit(day, day)).singleElement().satisfies(row ->
                assertThat((BigDecimal) row.get("totalProfit")).isEqualByComparingTo("73"));
    }

    @Test
    void shouldBuildReportsWithOpenEntityManagerInViewDisabled() {
        Category category = categoryRepository.save(Category.builder()
                .name("Radiadores")
                .build());

        Product product = productRepository.save(Product.builder()
                .name("Radiador teste")
                .category(category)
                .costPrice(new BigDecimal("40.00"))
                .salePrice(new BigDecimal("100.00"))
                .stock(10)
                .minStock(2)
                .active(true)
                .build());

        LocalDateTime saleDate = LocalDateTime.of(2026, 8, 3, 10, 0);
        Sale sale = Sale.builder()
                .customerName("Cliente teste")
                .saleDate(saleDate)
                .subtotal(new BigDecimal("200.00"))
                .totalAmount(new BigDecimal("200.00"))
                .build();
        SaleItem item = SaleItem.builder()
                .sale(sale)
                .product(product)
                .description(product.getName())
                .quantity(2)
                .unitPrice(new BigDecimal("100.00"))
                .totalPrice(new BigDecimal("200.00"))
                .itemType(ItemType.PRODUCT)
                .build();
        sale.setItems(List.of(item));
        saleRepository.saveAndFlush(sale);

        LocalDate reportDate = saleDate.toLocalDate();
        ReportResponse report = reportService.getReport(reportDate, reportDate);
        List<Map<String, Object>> categoryRevenue = reportService.getCategoryRevenue(reportDate, reportDate);
        List<Map<String, Object>> categoryProfit = reportService.getCategoryProfit(reportDate, reportDate);

        assertThat(report.getTotalRevenue()).isEqualByComparingTo("200.00");
        assertThat(report.getFullItemsAnalysis()).hasSize(1);
        assertThat(categoryRevenue).singleElement().satisfies(row -> {
            assertThat(row.get("categoryName")).isEqualTo("Radiadores");
            assertThat((BigDecimal) row.get("totalRevenue")).isEqualByComparingTo("200.00");
        });
        assertThat(categoryProfit).singleElement().satisfies(row -> {
            assertThat(row.get("categoryName")).isEqualTo("Radiadores");
            assertThat((BigDecimal) row.get("totalProfit")).isEqualByComparingTo("120.00");
        });
    }
}
