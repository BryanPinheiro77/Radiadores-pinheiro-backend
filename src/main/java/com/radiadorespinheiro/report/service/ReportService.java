package com.radiadorespinheiro.report.service;

import com.radiadorespinheiro.expense.repository.ExpenseRepository;
import com.radiadorespinheiro.product.repository.ProductRepository;
import com.radiadorespinheiro.report.dto.LowStockItem;
import com.radiadorespinheiro.report.dto.ReportResponse;
import com.radiadorespinheiro.report.dto.SalesAnalysisData;
import com.radiadorespinheiro.report.dto.SalesItemAnalysisDTO;
import com.radiadorespinheiro.sale.domain.ItemType;
import com.radiadorespinheiro.sale.domain.Sale;
import com.radiadorespinheiro.sale.domain.SaleItem;
import com.radiadorespinheiro.sale.repository.SaleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReportService {

    private final SaleRepository saleRepository;
    private final ExpenseRepository expenseRepository;
    private final ProductRepository productRepository;

    public ReportResponse getReport(LocalDate start, LocalDate end) {
        LocalDateTime startDt = start.atStartOfDay();
        LocalDateTime endDt = end.plusDays(1).atStartOfDay();

        BigDecimal totalRevenue = getTotalRevenue(startDt, endDt);
        BigDecimal totalExpenses = getTotalExpenses(start, end);

        return assembleReport(totalRevenue, totalExpenses, getSalesItemsAnalysis(start, end), getProductsBelowMinStock());
    }

    public static ReportResponse assembleReport(BigDecimal totalRevenue, BigDecimal totalExpenses,
                                         List<SalesItemAnalysisDTO> itemsAnalysis, List<LowStockItem> lowStock) {

        // No fluxo atual do sistema, compras de mercadoria já entram como despesa
        // quando o boleto/fornecedor é pago. Então não devemos subtrair o custo
        // dos itens vendidos de novo no lucro estimado geral.
        BigDecimal estimatedProfit = totalRevenue.subtract(totalExpenses);

        BigDecimal averageMargin = totalRevenue.compareTo(BigDecimal.ZERO) > 0
                ? estimatedProfit.divide(totalRevenue, 4, RoundingMode.HALF_UP)
                  .multiply(BigDecimal.valueOf(100))
                : BigDecimal.ZERO;

        return ReportResponse.builder()
                .totalRevenue(totalRevenue)
                .totalExpenses(totalExpenses)
                .estimatedProfit(estimatedProfit)
                .averageMargin(averageMargin)
                .bestSellingItems(getBestSellingItems(itemsAnalysis))
                .mostProfitableItems(getMostProfitableItems(itemsAnalysis))
                .highestMarginItems(getHighestMarginItems(itemsAnalysis))
                .fullItemsAnalysis(getFullItemsAnalysis(itemsAnalysis))
                .productsBelowMinStock(lowStock)
                .build();
    }

    private BigDecimal getTotalRevenue(LocalDateTime start, LocalDateTime end) {
        return saleRepository.sumTotalAmountInPeriod(start, end);
    }

    private BigDecimal getTotalExpenses(LocalDate start, LocalDate end) {
        return expenseRepository.sumValueBetween(start, end);
    }

    public Map<String, BigDecimal> getTotalBalance() {
        BigDecimal totalRevenue = saleRepository.sumTotalAmount();
        BigDecimal totalExpenses = expenseRepository.sumValue();
        BigDecimal balance = totalRevenue.subtract(totalExpenses);

        return Map.of(
                "totalRevenue", totalRevenue,
                "totalExpenses", totalExpenses,
                "balance", balance
        );
    }

    public List<Map<String, Object>> getCategoryRevenue(LocalDate start, LocalDate end) {
        return getSalesAnalysisData(start, end).categoryRevenue();
    }

    public List<Map<String, Object>> getCategoryExpenses(LocalDate start, LocalDate end) {
        return expenseRepository.sumByCategory(start, end).stream()
                .map(row -> Map.<String, Object>of("categoryName", row.categoryName(), "totalExpenses", row.totalExpenses()))
                .toList();
    }

    public List<Map<String, Object>> getCategoryProfit(LocalDate start, LocalDate end) {
        return getSalesAnalysisData(start, end).categoryProfit();
    }

    public SalesAnalysisData getSalesAnalysisData(LocalDate start, LocalDate end) {
        List<Sale> sales = saleRepository.findWithItemsInPeriod(start.atStartOfDay(), end.plusDays(1).atStartOfDay());
        Map<String, BigDecimal[]> totals = new HashMap<>();
        // Aggregate from raw items: a product group can contain different historical categories.
        for (Sale sale : sales) {
            for (SaleItem item : sale.getItems()) {
                if (!shouldIncludeInCommercialAnalysis(item)
                        || (item.getCategory() == null && (item.getProduct() == null || item.getProduct().getCategory() == null))) continue;
                BigDecimal[] amounts = totals.computeIfAbsent(resolveCategoryName(item),
                        key -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
                amounts[0] = amounts[0].add(item.getTotalPrice());
                amounts[1] = amounts[1].add(calculateItemCost(item));
            }
        }
        List<Map<String, Object>> revenue = totals.entrySet().stream()
                .map(entry -> Map.<String, Object>of("categoryName", entry.getKey(), "totalRevenue", entry.getValue()[0]))
                .sorted((a, b) -> ((BigDecimal) b.get("totalRevenue")).compareTo((BigDecimal) a.get("totalRevenue")))
                .toList();
        List<Map<String, Object>> profit = totals.entrySet().stream()
                .map(entry -> Map.<String, Object>of("categoryName", entry.getKey(), "totalRevenue", entry.getValue()[0],
                        "totalProfit", entry.getValue()[0].subtract(entry.getValue()[1])))
                .sorted((a, b) -> ((BigDecimal) b.get("totalProfit")).compareTo((BigDecimal) a.get("totalProfit")))
                .toList();
        return new SalesAnalysisData(buildSalesItemsAnalysis(sales), revenue, profit);
    }

    private List<LowStockItem> getProductsBelowMinStock() {
        return productRepository.findBelowMinStock();
    }

    public List<SalesItemAnalysisDTO> getSalesItemsAnalysis(LocalDate start, LocalDate end) {
        return getSalesAnalysisData(start, end).items();
    }

    private List<SalesItemAnalysisDTO> buildSalesItemsAnalysis(List<Sale> sales) {

        Map<String, List<SaleItem>> groupedItems = sales.stream()
                .flatMap(sale -> sale.getItems().stream())
                .filter(this::shouldIncludeInCommercialAnalysis)
                .collect(Collectors.groupingBy(this::buildItemGroupingKey));

        return groupedItems.entrySet()
                .stream()
                .map(entry -> {
                    List<SaleItem> items = entry.getValue();
                    SaleItem firstItem = items.get(0);

                    String itemName = resolveItemName(firstItem);
                    String categoryName = resolveItemCategoryName(firstItem);
                    ItemType itemType = firstItem.getItemType();

                    int totalQuantitySold = items.stream()
                            .mapToInt(SaleItem::getQuantity)
                            .sum();

                    BigDecimal grossRevenue = items.stream()
                            .map(SaleItem::getTotalPrice)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);

                    BigDecimal allocatedDiscount = BigDecimal.ZERO;
                    BigDecimal netRevenue = grossRevenue.subtract(allocatedDiscount);

                    BigDecimal totalCost = items.stream()
                            .map(this::calculateItemCost)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);

                    BigDecimal totalProfit = netRevenue.subtract(totalCost);

                    BigDecimal marginPercent = netRevenue.compareTo(BigDecimal.ZERO) > 0
                            ? totalProfit.divide(netRevenue, 4, RoundingMode.HALF_UP)
                              .multiply(BigDecimal.valueOf(100))
                            : BigDecimal.ZERO;

                    BigDecimal averageUnitPrice = totalQuantitySold > 0
                            ? netRevenue.divide(BigDecimal.valueOf(totalQuantitySold), 2, RoundingMode.HALF_UP)
                            : BigDecimal.ZERO;

                    BigDecimal profitPerUnit = totalQuantitySold > 0
                            ? totalProfit.divide(BigDecimal.valueOf(totalQuantitySold), 2, RoundingMode.HALF_UP)
                            : BigDecimal.ZERO;

                    return SalesItemAnalysisDTO.builder()
                            .itemKey(entry.getKey())
                            .itemName(itemName)
                            .itemType(itemType)
                            .categoryName(categoryName)
                            .totalQuantitySold(totalQuantitySold)
                            .grossRevenue(grossRevenue)
                            .allocatedDiscount(allocatedDiscount)
                            .netRevenue(netRevenue)
                            .totalCost(totalCost)
                            .totalProfit(totalProfit)
                            .marginPercent(marginPercent)
                            .averageUnitPrice(averageUnitPrice)
                            .profitPerUnit(profitPerUnit)
                            .build();
                })
                .toList();
    }

    private static List<SalesItemAnalysisDTO> getBestSellingItems(List<SalesItemAnalysisDTO> itemsAnalysis) {
        return itemsAnalysis.stream()
                .sorted(Comparator.comparing(SalesItemAnalysisDTO::totalQuantitySold).reversed())
                .limit(10)
                .toList();
    }

    private static List<SalesItemAnalysisDTO> getMostProfitableItems(List<SalesItemAnalysisDTO> itemsAnalysis) {
        return itemsAnalysis.stream()
                .sorted(Comparator.comparing(SalesItemAnalysisDTO::totalProfit).reversed())
                .limit(10)
                .toList();
    }

    private static List<SalesItemAnalysisDTO> getHighestMarginItems(List<SalesItemAnalysisDTO> itemsAnalysis) {
        return itemsAnalysis.stream()
                .filter(item -> item.itemType() == ItemType.PRODUCT)
                .filter(item -> item.totalQuantitySold() > 0)
                .filter(item -> item.netRevenue().compareTo(BigDecimal.ZERO) > 0)
                .sorted(Comparator.comparing(SalesItemAnalysisDTO::marginPercent).reversed())
                .limit(10)
                .toList();
    }

    private static List<SalesItemAnalysisDTO> getFullItemsAnalysis(List<SalesItemAnalysisDTO> itemsAnalysis) {
        return itemsAnalysis.stream()
                .sorted(Comparator.comparing(SalesItemAnalysisDTO::totalProfit).reversed())
                .toList();
    }

    private String buildItemGroupingKey(SaleItem item) {
        if (item.getItemType() == ItemType.PRODUCT && item.getProduct() != null) {
            return "PRODUCT-" + item.getProduct().getId();
        }

        String description = item.getDescription() != null ? item.getDescription().trim() : "SEM_DESCRICAO";
        String categoryPart = item.getCategory() != null
                ? String.valueOf(item.getCategory().getId())
                : "NO_CATEGORY";

        return "SERVICE-" + description + "-" + categoryPart;
    }

    private String resolveItemName(SaleItem item) {
        if (item.getItemType() == ItemType.PRODUCT && item.getProduct() != null) {
            return item.getProduct().getName();
        }
        return item.getDescription();
    }

    private String resolveItemCategoryName(SaleItem item) {
        if (item.getCategory() != null) {
            return item.getCategory().getName();
        }

        if (item.getProduct() != null && item.getProduct().getCategory() != null) {
            return item.getProduct().getCategory().getName();
        }

        return null;
    }

    private String resolveCategoryName(SaleItem item) {
        if (item.getCategory() != null) {
            return item.getCategory().getName();
        }
        return item.getProduct().getCategory().getName();
    }

    private boolean shouldIncludeInCommercialAnalysis(SaleItem item) {
        String description = item.getDescription() != null
                ? item.getDescription().trim().toLowerCase()
                : "";

        String categoryName = null;
        if (item.getCategory() != null) {
            categoryName = item.getCategory().getName();
        } else if (item.getProduct() != null && item.getProduct().getCategory() != null) {
            categoryName = item.getProduct().getCategory().getName();
        }

        String normalizedCategory = categoryName != null
                ? categoryName.trim().toLowerCase()
                : "";

        if (description.contains("empréstimo") || description.contains("emprestimo")) {
            return false;
        }

        if (normalizedCategory.equals("empréstimo") || normalizedCategory.equals("emprestimo")) {
            return false;
        }

        return true;
    }

    private BigDecimal calculateItemCost(SaleItem item) {
        if (item.getItemType() == ItemType.SERVICE) {
            return item.getServiceCost() != null
                    ? item.getServiceCost().multiply(BigDecimal.valueOf(item.getQuantity()))
                    : BigDecimal.ZERO;
        }

        if (item.getProduct() != null && item.getProduct().getCostPrice() != null) {
            return item.getProduct().getCostPrice()
                    .multiply(BigDecimal.valueOf(item.getQuantity()));
        }

        return BigDecimal.ZERO;
    }
}
