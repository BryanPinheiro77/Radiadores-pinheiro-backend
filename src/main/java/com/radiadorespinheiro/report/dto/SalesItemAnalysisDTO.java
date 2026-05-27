package com.radiadorespinheiro.report.dto;

import com.radiadorespinheiro.sale.domain.ItemType;
import lombok.Builder;

import java.math.BigDecimal;

@Builder
public record SalesItemAnalysisDTO(
        String itemKey,
        String itemName,
        ItemType itemType,
        String categoryName,
        Integer totalQuantitySold,
        BigDecimal grossRevenue,
        BigDecimal allocatedDiscount,
        BigDecimal netRevenue,
        BigDecimal totalCost,
        BigDecimal totalProfit,
        BigDecimal marginPercent,
        BigDecimal averageUnitPrice,
        BigDecimal profitPerUnit
) {}