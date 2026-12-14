package com.forgeai.backend.service.rag;

import com.forgeai.backend.entity.Inventory;
import com.forgeai.backend.entity.Product;
import com.forgeai.backend.repository.InventoryRepository;
import com.forgeai.backend.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Collectors;

/**
 * Service responsible for ingesting, preparing, and serving current platform knowledge
 * from ForgeAI's relational database and approved store policies.
 * 
 * Enforces strict data governance:
 * - Only public product and policy information is indexed.
 * - Customer personal information, credentials, orders, and internal admin details are NEVER included.
 * - Inactive products are explicitly tagged as non-purchasable.
 * - N+1 database queries are prevented by batch-loading products and inventory together.
 */
@Service
public class PlatformKnowledgeService implements PlatformKnowledgeProvider {

    private static final Logger log = LoggerFactory.getLogger(PlatformKnowledgeService.class);

    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;
    private final StorePolicyProvider storePolicyProvider;
    private final long cacheTtlMs;

    private List<KnowledgeItem> cachedKnowledgeItems = new ArrayList<>();
    private long lastIndexTimestamp = 0L;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    @Autowired
    public PlatformKnowledgeService(
            ProductRepository productRepository,
            InventoryRepository inventoryRepository,
            StorePolicyProvider storePolicyProvider,
            @Value("${ai.rag.cache-ttl-seconds:60}") long cacheTtlSeconds) {
        this.productRepository = productRepository;
        this.inventoryRepository = inventoryRepository;
        this.storePolicyProvider = storePolicyProvider;
        this.cacheTtlMs = Math.max(1, cacheTtlSeconds) * 1000L;
    }

    /**
     * Retrieves all current platform knowledge items (products and store policies).
     * Uses in-memory caching with TTL to eliminate redundant database load while ensuring freshness.
     */
    @Transactional(readOnly = true)
    public List<KnowledgeItem> getAllKnowledgeItems() {
        long now = System.currentTimeMillis();
        lock.readLock().lock();
        try {
            if (!cachedKnowledgeItems.isEmpty() && (now - lastIndexTimestamp) < cacheTtlMs) {
                return cachedKnowledgeItems;
            }
        } finally {
            lock.readLock().unlock();
        }

        // Cache expired or empty; acquire write lock and rebuild index
        lock.writeLock().lock();
        try {
            if (!cachedKnowledgeItems.isEmpty() && (now - lastIndexTimestamp) < cacheTtlMs) {
                return cachedKnowledgeItems;
            }
            cachedKnowledgeItems = buildKnowledgeIndex();
            lastIndexTimestamp = System.currentTimeMillis();
            return cachedKnowledgeItems;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Forces immediate cache invalidation and re-indexing.
     */
    @Transactional(readOnly = true)
    public void refreshIndex() {
        lock.writeLock().lock();
        try {
            cachedKnowledgeItems = buildKnowledgeIndex();
            lastIndexTimestamp = System.currentTimeMillis();
            log.info("Platform knowledge index refreshed. Total items indexed: {}", cachedKnowledgeItems.size());
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Builds the unified knowledge index from database records and store policies.
     * Prevents N+1 database queries by batch fetching all inventories in one query.
     */
    private List<KnowledgeItem> buildKnowledgeIndex() {
        List<KnowledgeItem> items = new ArrayList<>();

        // 1. Ingest approved store policies
        items.addAll(storePolicyProvider.getAllPolicies());

        // 2. Batch-fetch all products and inventory to prevent N+1 queries
        List<Product> products = productRepository.findAll();
        Map<Long, Inventory> inventoryMap = inventoryRepository.findAll().stream()
                .filter(inv -> inv.getProduct() != null && inv.getProduct().getId() != null)
                .collect(Collectors.toMap(inv -> inv.getProduct().getId(), inv -> inv, (a, b) -> a));

        for (Product product : products) {
            KnowledgeItem productItem = mapProductToKnowledgeItem(product, inventoryMap.get(product.getId()));
            items.add(productItem);
        }

        return Collections.unmodifiableList(items);
    }

    /**
     * Maps a product and its optional inventory to a standardized KnowledgeItem.
     */
    public KnowledgeItem mapProductToKnowledgeItem(Product product, Inventory inventory) {
        boolean isActive = Boolean.TRUE.equals(product.getActive());

        int availableStock;
        int lowStockThreshold = 10;
        if (inventory != null) {
            availableStock = inventory.getAvailableStock() != null ? inventory.getAvailableStock() : 0;
            if (inventory.getLowStockThreshold() != null) {
                lowStockThreshold = inventory.getLowStockThreshold();
            }
        } else {
            availableStock = product.getStockQuantity() != null ? product.getStockQuantity() : 0;
        }

        boolean isPurchasable = isActive && (availableStock > 0);

        String stockStatus;
        if (!isActive) {
            stockStatus = "INACTIVE / DISCONTINUED (Not available for purchase)";
        } else if (availableStock <= 0) {
            stockStatus = "OUT OF STOCK (0 units available)";
        } else if (availableStock <= lowStockThreshold) {
            stockStatus = "LOW STOCK (" + availableStock + " units remaining)";
        } else {
            stockStatus = "IN STOCK (" + availableStock + " units available)";
        }

        BigDecimal price = product.getPrice() != null ? product.getPrice() : BigDecimal.ZERO;
        String categoryName = product.getCategory() != null ? product.getCategory().name() : "GENERAL";
        String brandName = product.getBrand() != null && !product.getBrand().trim().isEmpty() ? product.getBrand().trim() : "ForgeAI Signature";
        String sku = product.getSku() != null ? product.getSku().trim() : "N/A";
        String description = product.getDescription() != null ? product.getDescription().trim() : "";

        // Format clean, factual product snippet
        StringBuilder sb = new StringBuilder();
        sb.append("Product Name: ").append(product.getName()).append("\n");
        sb.append("Brand: ").append(brandName).append("\n");
        sb.append("Category: ").append(categoryName).append("\n");
        sb.append("Price: ₹").append(price).append("\n");
        sb.append("Stock Status: ").append(stockStatus).append("\n");
        sb.append("Purchasable: ").append(isPurchasable ? "Yes" : "No").append("\n");
        sb.append("SKU: ").append(sku).append("\n");
        if (!description.isEmpty()) {
            sb.append("Description: ").append(description).append("\n");
        }

        Map<String, Object> metadata = new HashMap<>();
        metadata.put("productId", product.getId());
        metadata.put("name", product.getName());
        metadata.put("brand", brandName);
        metadata.put("category", categoryName);
        metadata.put("price", price);
        metadata.put("stockQuantity", availableStock);
        metadata.put("active", isActive);
        metadata.put("purchasable", isPurchasable);
        metadata.put("sku", sku);

        return new KnowledgeItem(
                "product-" + product.getId(),
                product.getName() + " (" + brandName + ")",
                KnowledgeItem.SourceType.PRODUCT,
                sb.toString().trim(),
                metadata
        );
    }
}
