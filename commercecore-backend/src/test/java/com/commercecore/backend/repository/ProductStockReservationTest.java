package com.commercecore.backend.repository;

import com.commercecore.backend.entity.Category;
import com.commercecore.backend.entity.Product;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@DataJpaTest(showSql = false, properties = {
        "spring.datasource.url=${TEST_DB_URL}",
        "spring.datasource.username=${TEST_DB_USERNAME}",
        "spring.datasource.password=${TEST_DB_PASSWORD}"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ProductStockReservationTest {

    @Autowired private ProductRepository productRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private PlatformTransactionManager transactionManager;

    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void initializeTransactionTemplate() {
        transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Test
    void reserveStock_decrementsStockAndIncrementsUnitsSold() {
        Product product = product("SINGLE", 4);

        Integer updated = transactionTemplate.execute(status -> productRepository.reserveStock(product.getId(), 3));
        Product saved = productRepository.findById(product.getId()).orElseThrow();

        assertEquals(1, updated);
        assertEquals(1, saved.getStockQuantity());
        assertEquals(3L, saved.getUnitsSold());
    }

    @Test
    void reserveStock_returnsZeroWhenInsufficientAndDoesNotChangeStock() {
        Product product = product("SHORT", 1);

        Integer updated = transactionTemplate.execute(status -> productRepository.reserveStock(product.getId(), 2));
        Product saved = productRepository.findById(product.getId()).orElseThrow();

        assertEquals(0, updated);
        assertEquals(1, saved.getStockQuantity());
    }

    @Test
    void multipleProductReservationsSucceedInOneTransaction() {
        Product first = product("ORDER-A", 3);
        Product second = product("ORDER-B", 5);

        transactionTemplate.executeWithoutResult(status -> {
            assertEquals(1, productRepository.reserveStock(first.getId(), 2));
            assertEquals(1, productRepository.reserveStock(second.getId(), 4));
        });

        assertEquals(1, productRepository.findById(first.getId()).orElseThrow().getStockQuantity());
        assertEquals(1, productRepository.findById(second.getId()).orElseThrow().getStockQuantity());
    }

    @Test
    void multipleReservationsRollbackTogetherWhenOneProductIsOutOfStock() {
        Product first = product("MULTI-A", 2);
        Product second = product("MULTI-B", 0);

        assertThrows(ReservationFailed.class, () -> transactionTemplate.execute(status -> {
            assertEquals(1, productRepository.reserveStock(first.getId(), 1));
            if (productRepository.reserveStock(second.getId(), 1) == 0) {
                throw new ReservationFailed();
            }
            return null;
        }));

        assertEquals(2, productRepository.findById(first.getId()).orElseThrow().getStockQuantity());
        assertEquals(0, productRepository.findById(second.getId()).orElseThrow().getStockQuantity());
    }

    @Test
    void concurrentCheckoutsCannotReserveTheFinalUnitTwice() throws Exception {
        Product product = product("RACE", 1);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> concurrentReserve(product.getId(), ready, start));
            var second = executor.submit(() -> concurrentReserve(product.getId(), ready, start));
            if (!ready.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("Concurrent test workers did not become ready");
            }
            start.countDown();

            int reservations = first.get(10, TimeUnit.SECONDS) + second.get(10, TimeUnit.SECONDS);
            Product saved = productRepository.findById(product.getId()).orElseThrow();
            assertEquals(1, reservations);
            assertEquals(0, saved.getStockQuantity());
            assertEquals(1L, saved.getUnitsSold());
        } finally {
            executor.shutdownNow();
        }
    }

    private int concurrentReserve(Long productId, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new AssertionError("Concurrent test start signal timed out");
        }
        return transactionTemplate.execute(status -> productRepository.reserveStock(productId, 1));
    }

    private Product product(String sku, int stock) {
        Category category = categoryRepository.findBySlug("test-category").orElseGet(() ->
                categoryRepository.saveAndFlush(categoryFixture()));
        Product fixture = Product.builder()
                .name("Test " + sku)
                .slug("test-" + sku.toLowerCase())
                .sku(sku)
                .price(new BigDecimal("100.00"))
                .stockQuantity(stock)
                .unitsSold(0L)
                .active(true)
                .featured(false)
                .category(category)
                .build();
        fixture.setCreatedAt(LocalDateTime.now());
        return productRepository.saveAndFlush(fixture);
    }

    private Category categoryFixture() {
        Category category = Category.builder().name("Test Category").slug("test-category").active(true).build();
        category.setCreatedAt(LocalDateTime.now());
        return category;
    }

    private static final class ReservationFailed extends RuntimeException { }
}
