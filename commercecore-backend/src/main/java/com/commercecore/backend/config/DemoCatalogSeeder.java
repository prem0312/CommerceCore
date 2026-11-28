package com.commercecore.backend.config;

import com.commercecore.backend.entity.Category;
import com.commercecore.backend.entity.Product;
import com.commercecore.backend.entity.ProductImage;
import com.commercecore.backend.repository.CategoryRepository;
import com.commercecore.backend.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** Adds a small, idempotent showcase catalog only when explicitly enabled. */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.demo-catalog", name = "enabled", havingValue = "true")
public class DemoCatalogSeeder implements CommandLineRunner {

    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;

    @Override
    @Transactional
    public void run(String... args) {
        Category audio = getOrCreateCategory("audio", "Audio", "Everyday audio essentials");
        Category home = getOrCreateCategory("home-living", "Home & Living", "Useful pieces for a calmer home");
        Category travel = getOrCreateCategory("travel", "Travel", "Practical travel accessories");

        seedProduct("DEMO-AUD-001", "studio-wireless-headphones", "Studio Wireless Headphones",
                "Comfortable over-ear headphones for music, calls, and everyday listening.", "6499.00", "4999.00", 18,
                audio, "https://images.unsplash.com/photo-1505740420928-5e560c06d30e?auto=format&fit=crop&w=900&q=80");
        seedProduct("DEMO-HOME-001", "ceramic-coffee-set", "Ceramic Coffee Set",
                "A pair of glazed ceramic cups for a relaxed morning coffee.", "1299.00", "999.00", 24,
                home, "https://images.unsplash.com/photo-1514228742587-6b1558fcca3d?auto=format&fit=crop&w=900&q=80");
        seedProduct("DEMO-TRAVEL-001", "everyday-canvas-backpack", "Everyday Canvas Backpack",
                "A sturdy daily backpack with a padded laptop sleeve and compact organiser pockets.", "3299.00", "2799.00", 12,
                travel, "https://images.unsplash.com/photo-1553062407-98eeb64c6a62?auto=format&fit=crop&w=900&q=80");
        seedProduct("DEMO-TRAVEL-002", "insulated-steel-bottle", "Insulated Steel Bottle",
                "A reusable double-wall bottle for commutes, desk days, and weekend trips.", "1199.00", "899.00", 30,
                travel, "https://images.unsplash.com/photo-1602143407151-7111542de6e8?auto=format&fit=crop&w=900&q=80");

        log.info("Demo catalog initialization completed (existing categories and products were preserved)");
    }

    private Category getOrCreateCategory(String slug, String name, String description) {
        return categoryRepository.findBySlug(slug).orElseGet(() -> categoryRepository.save(
                Category.builder().name(name).slug(slug).description(description).active(true).build()));
    }

    private void seedProduct(String sku, String slug, String name, String description,
                             String price, String discountPrice, int stock, Category category, String imageUrl) {
        if (productRepository.existsBySkuIgnoreCase(sku) || productRepository.findBySlug(slug).isPresent()) {
            return;
        }

        Product product = Product.builder()
                .name(name)
                .slug(slug)
                .sku(sku)
                .description(description)
                .price(new BigDecimal(price))
                .discountPrice(new BigDecimal(discountPrice))
                .stockQuantity(stock)
                .featured(true)
                .active(true)
                .unitsSold(0L)
                .category(category)
                .build();
        ProductImage image = ProductImage.builder()
                .imageUrl(imageUrl)
                .primary(true)
                .displayOrder(0)
                .product(product)
                .build();
        product.setImages(new ArrayList<>(List.of(image)));
        productRepository.save(product);
    }
}
