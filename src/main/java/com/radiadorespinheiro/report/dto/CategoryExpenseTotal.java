package com.radiadorespinheiro.report.dto;

import java.math.BigDecimal;

public record CategoryExpenseTotal(String categoryName, BigDecimal totalExpenses) {
}
