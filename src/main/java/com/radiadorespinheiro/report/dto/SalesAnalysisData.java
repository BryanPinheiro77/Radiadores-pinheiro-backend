package com.radiadorespinheiro.report.dto;

import java.util.List;
import java.util.Map;

public record SalesAnalysisData(List<SalesItemAnalysisDTO> items,
                                List<Map<String, Object>> categoryRevenue,
                                List<Map<String, Object>> categoryProfit) {
}
