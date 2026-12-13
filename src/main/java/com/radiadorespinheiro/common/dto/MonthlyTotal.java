package com.radiadorespinheiro.common.dto;

import java.math.BigDecimal;

public record MonthlyTotal(Integer year, Integer month, BigDecimal total) {
}
