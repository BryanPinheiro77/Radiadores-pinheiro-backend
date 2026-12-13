package com.radiadorespinheiro.product.repository;

import com.radiadorespinheiro.product.domain.Product;
import com.radiadorespinheiro.report.dto.LowStockItem;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;

public interface ProductRepository extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {

    @Override
    @EntityGraph(attributePaths = "category")
    Page<Product> findAll(Specification<Product> specification, Pageable pageable);

    List<Product> findAllByCategory_Id(Long categoryId);

    List<Product> findAllByActiveTrue();

    @Query("""
            SELECT new com.radiadorespinheiro.report.dto.LowStockItem(p.id, p.name, p.stock, p.minStock)
            FROM Product p WHERE p.stock < p.minStock
            ORDER BY p.id
            """)
    List<LowStockItem> findBelowMinStock();
}
