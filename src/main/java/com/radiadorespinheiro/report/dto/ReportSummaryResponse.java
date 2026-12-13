package com.radiadorespinheiro.report.dto;

import java.util.List;
import java.util.Map;

public record ReportSummaryResponse(ReportResponse report,
                                    List<Map<String, Object>> categoryRevenue,
                                    List<Map<String, Object>> categoryExpenses,
                                    List<Map<String, Object>> categoryProfit) {
}
