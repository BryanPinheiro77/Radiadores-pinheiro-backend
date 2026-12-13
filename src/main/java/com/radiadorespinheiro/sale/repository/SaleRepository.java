package com.radiadorespinheiro.sale.repository;

import com.radiadorespinheiro.sale.domain.Sale;
import com.radiadorespinheiro.common.dto.MonthlyTotal;
import com.radiadorespinheiro.common.dto.FinancialTotals;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public interface SaleRepository extends JpaRepository<Sale, Long> {
    Page<Sale> findAll(Pageable pageable);
    List<Sale> findBySaleDateBetween(LocalDateTime start, LocalDateTime end);

    @Query(value = "SELECT s.id FROM Sale s", countQuery = "SELECT COUNT(s) FROM Sale s")
    Page<Long> findPageIds(Pageable pageable);

    @Query("""
            SELECT DISTINCT s FROM Sale s
            LEFT JOIN FETCH s.items i
            LEFT JOIN FETCH i.product p
            LEFT JOIN FETCH p.category
            LEFT JOIN FETCH i.category
            WHERE s.id IN :ids
            """)
    List<Sale> findWithItemsByIds(@Param("ids") List<Long> ids);

    @Query("""
            SELECT DISTINCT s FROM Sale s
            LEFT JOIN FETCH s.items i
            LEFT JOIN FETCH i.product p
            LEFT JOIN FETCH p.category
            LEFT JOIN FETCH i.category
            WHERE s.saleDate >= :start AND s.saleDate < :endExclusive
            """)
    List<Sale> findWithItemsInPeriod(@Param("start") LocalDateTime start,
                                    @Param("endExclusive") LocalDateTime endExclusive);

    @Query("SELECT COALESCE(SUM(s.totalAmount), 0) FROM Sale s WHERE s.saleDate >= :start AND s.saleDate < :endExclusive")
    BigDecimal sumTotalAmountInPeriod(@Param("start") LocalDateTime start,
                                     @Param("endExclusive") LocalDateTime endExclusive);

    @Query("""
            SELECT new com.radiadorespinheiro.common.dto.FinancialTotals(
                COALESCE(SUM(CASE WHEN s.saleDate >= :start AND s.saleDate < :endExclusive
                    THEN s.totalAmount ELSE 0 END), 0),
                COALESCE(SUM(s.totalAmount), 0))
            FROM Sale s
            """)
    FinancialTotals summarize(@Param("start") LocalDateTime start,
                              @Param("endExclusive") LocalDateTime endExclusive);

    @Query("SELECT COALESCE(SUM(s.totalAmount), 0) FROM Sale s WHERE s.saleDate BETWEEN :start AND :end")
    BigDecimal sumTotalAmountBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    @Query("SELECT COALESCE(SUM(s.totalAmount), 0) FROM Sale s")
    BigDecimal sumTotalAmount();

    @Query("""
            SELECT new com.radiadorespinheiro.common.dto.MonthlyTotal(
                YEAR(s.saleDate), MONTH(s.saleDate), SUM(s.totalAmount))
            FROM Sale s
            WHERE s.saleDate >= :start AND s.saleDate < :endExclusive
            GROUP BY YEAR(s.saleDate), MONTH(s.saleDate)
            """)
    List<MonthlyTotal> sumTotalAmountByMonth(
            @Param("start") LocalDateTime start,
            @Param("endExclusive") LocalDateTime endExclusive);

    @Query("""
    SELECT COALESCE(SUM(
        CASE
            WHEN si.itemType = 'SERVICE' AND si.serviceCost IS NOT NULL
                THEN si.serviceCost * si.quantity
            WHEN si.product IS NOT NULL
                THEN si.product.costPrice * si.quantity
            ELSE 0
        END
    ), 0)
    FROM SaleItem si
    JOIN si.sale s
    WHERE s.saleDate BETWEEN :start AND :end
""")
    BigDecimal sumTotalCostBetween(@Param("start") LocalDateTime start, @Param("end") LocalDateTime end);
}
