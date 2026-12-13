package com.radiadorespinheiro.expense.repository;

import com.radiadorespinheiro.expense.domain.Expense;
import com.radiadorespinheiro.common.dto.MonthlyTotal;
import com.radiadorespinheiro.common.dto.FinancialTotals;
import com.radiadorespinheiro.report.dto.CategoryExpenseTotal;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.EntityGraph;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public interface ExpenseRepository extends JpaRepository<Expense, Long> {

    @Override
    @EntityGraph(attributePaths = "category")
    Page<Expense> findAll(Pageable pageable);

    @EntityGraph(attributePaths = "category")
    Page<Expense> findByDateBetween(LocalDate start, LocalDate end, Pageable pageable);

    @EntityGraph(attributePaths = "category")
    Page<Expense> findByCategory_Id(Long categoryId, Pageable pageable);

    @EntityGraph(attributePaths = "category")
    Page<Expense> findByDateBetweenAndCategory_Id(
            LocalDate start,
            LocalDate end,
            Long categoryId,
            Pageable pageable
    );

    // Métodos para uso interno / relatórios
    List<Expense> findAllByDateBetween(LocalDate start, LocalDate end);

    @Query("""
            SELECT new com.radiadorespinheiro.report.dto.CategoryExpenseTotal(c.name, SUM(e.value))
            FROM Expense e JOIN e.category c
            WHERE e.date BETWEEN :start AND :end
            GROUP BY c.name ORDER BY SUM(e.value) DESC
            """)
    List<CategoryExpenseTotal> sumByCategory(@Param("start") LocalDate start, @Param("end") LocalDate end);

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
