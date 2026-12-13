package com.radiadorespinheiro.expense.repository;

import com.radiadorespinheiro.expense.domain.Expense;
import com.radiadorespinheiro.common.dto.MonthlyTotal;
import com.radiadorespinheiro.common.dto.FinancialTotals;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public interface ExpenseRepository extends JpaRepository<Expense, Long> {

    Page<Expense> findByDateBetween(LocalDate start, LocalDate end, Pageable pageable);

    Page<Expense> findByCategory_Id(Long categoryId, Pageable pageable);

    Page<Expense> findByDateBetweenAndCategory_Id(
            LocalDate start,
            LocalDate end,
            Long categoryId,
            Pageable pageable
    );

    // Métodos para uso interno / relatórios
    List<Expense> findAllByDateBetween(LocalDate start, LocalDate end);

    List<Expense> findAllByCategory_Id(Long categoryId);

    List<Expense> findAllByDateBetweenAndCategory_Id(
            LocalDate start,
            LocalDate end,
            Long categoryId
    );

    @Query("SELECT COALESCE(SUM(e.value), 0) FROM Expense e WHERE e.date BETWEEN :start AND :end")
    BigDecimal sumValueBetween(@Param("start") LocalDate start, @Param("end") LocalDate end);

    @Query("SELECT COALESCE(SUM(e.value), 0) FROM Expense e")
    BigDecimal sumValue();

    @Query("""
            SELECT new com.radiadorespinheiro.common.dto.FinancialTotals(
                COALESCE(SUM(CASE WHEN e.date >= :start AND e.date < :endExclusive
                    THEN e.value ELSE 0 END), 0),
                COALESCE(SUM(e.value), 0))
            FROM Expense e
            """)
    FinancialTotals summarize(@Param("start") LocalDate start,
                              @Param("endExclusive") LocalDate endExclusive);

    @Query("""
            SELECT new com.radiadorespinheiro.common.dto.MonthlyTotal(
                YEAR(e.date), MONTH(e.date), SUM(e.value))
            FROM Expense e
            WHERE e.date >= :start AND e.date < :endExclusive
            GROUP BY YEAR(e.date), MONTH(e.date)
            """)
    List<MonthlyTotal> sumValueByMonth(
            @Param("start") LocalDate start,
            @Param("endExclusive") LocalDate endExclusive);
}
