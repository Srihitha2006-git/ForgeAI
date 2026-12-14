package com.forgeai.backend;

import com.forgeai.backend.entity.Inventory;
import com.forgeai.backend.entity.Product;
import com.forgeai.backend.entity.ProductCategory;
import com.forgeai.backend.repository.InventoryRepository;
import com.forgeai.backend.repository.ProductRepository;
import com.forgeai.backend.service.rag.KnowledgeItem;
import com.forgeai.backend.service.rag.PlatformKnowledgeService;
import com.forgeai.backend.service.rag.StorePolicyProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

public class PlatformKnowledgeServiceTest {

    private ProductRepository productRepository;
    private InventoryRepository inventoryRepository;
    private StorePolicyProvider storePolicyProvider;
    private PlatformKnowledgeService knowledgeService;

    @BeforeEach
    public void setup() {
        productRepository = Mockito.mock(ProductRepository.class);
        inventoryRepository = Mockito.mock(InventoryRepository.class);
        storePolicyProvider = new StorePolicyProvider(); // Real store policies
        knowledgeService = new PlatformKnowledgeService(productRepository, inventoryRepository, storePolicyProvider, 60);
    }

    @Test
    @DisplayName("1. Active in-stock product maps with purchasable=true and correct stock count")
    public void testActiveInStockProductMapping() {
        Product p = new Product("Stainless Steel Pan", "Tri-ply 10 inch pan", new BigDecimal("1899.00"), 20, ProductCategory.KITCHEN_UTENSILS, "ForgeAI Chef", "PAN-01", null);
        p.setId(10L);
        p.setActive(true);

        Inventory inv = new Inventory(p, 20, 5);
        inv.setId(100L);

        KnowledgeItem item = knowledgeService.mapProductToKnowledgeItem(p, inv);

        assertThat(item.getId()).isEqualTo("product-10");
        assertThat(item.getTitle()).contains("Stainless Steel Pan");
        assertThat(item.getContent()).contains("Price: ₹1899.00");
        assertThat(item.getContent()).contains("Stock Status: IN STOCK (20 units available)");
        assertThat(item.getContent()).contains("Purchasable: Yes");
        assertThat(item.getMetadata().get("purchasable")).isEqualTo(true);
        assertThat(item.getMetadata().get("active")).isEqualTo(true);
    }

    @Test
    @DisplayName("2. Inactive product is explicitly marked as non-purchasable and discontinued")
    public void testInactiveProductMapping() {
        Product p = new Product("Old Model Wok", "Discontinued 12 inch wok", new BigDecimal("999.00"), 10, ProductCategory.KITCHEN_UTENSILS, "ForgeAI", "WOK-OLD", null);
        p.setId(20L);
        p.setActive(false);

        Inventory inv = new Inventory(p, 10, 5);

        KnowledgeItem item = knowledgeService.mapProductToKnowledgeItem(p, inv);

        assertThat(item.getId()).isEqualTo("product-20");
        assertThat(item.getContent()).contains("INACTIVE / DISCONTINUED (Not available for purchase)");
        assertThat(item.getContent()).contains("Purchasable: No");
        assertThat(item.getMetadata().get("purchasable")).isEqualTo(false);
        assertThat(item.getMetadata().get("active")).isEqualTo(false);
    }

    @Test
    @DisplayName("3. Out-of-stock product maps with purchasable=false and OUT OF STOCK label")
    public void testOutOfStockProductMapping() {
        Product p = new Product("Espresso Maker", "Stovetop moka pot", new BigDecimal("2499.00"), 0, ProductCategory.KITCHEN_UTENSILS, "ForgeAI Brew", "MOKA-01", null);
        p.setId(30L);
        p.setActive(true);

        Inventory inv = new Inventory(p, 0, 5);

        KnowledgeItem item = knowledgeService.mapProductToKnowledgeItem(p, inv);

        assertThat(item.getId()).isEqualTo("product-30");
        assertThat(item.getContent()).contains("OUT OF STOCK (0 units available)");
        assertThat(item.getContent()).contains("Purchasable: No");
        assertThat(item.getMetadata().get("purchasable")).isEqualTo(false);
    }

    @Test
    @DisplayName("4. Low-stock product reflects LOW STOCK label with remaining count")
    public void testLowStockProductMapping() {
        Product p = new Product("Bread Knife", "Serrated 9 inch blade", new BigDecimal("1299.00"), 3, ProductCategory.KITCHEN_UTENSILS, "ForgeAI Edge", "KNIF-BRD", null);
        p.setId(40L);
        p.setActive(true);

        Inventory inv = new Inventory(p, 3, 10); // 3 <= 10 threshold

        KnowledgeItem item = knowledgeService.mapProductToKnowledgeItem(p, inv);

        assertThat(item.getContent()).contains("LOW STOCK (3 units remaining)");
        assertThat(item.getContent()).contains("Purchasable: Yes");
        assertThat(item.getMetadata().get("purchasable")).isEqualTo(true);
    }

    @Test
    @DisplayName("5. Ingestion includes verified store policies and products in unified index")
    public void testBuildKnowledgeIndex() {
        Product p = new Product("Dutch Oven", "Enamelled cast iron", new BigDecimal("3499.00"), 15, ProductCategory.KITCHEN_UTENSILS, "ForgeAI", "DUTCH-01", null);
        p.setId(50L);
        p.setActive(true);

        Inventory inv = new Inventory(p, 15, 5);

        when(productRepository.findAll()).thenReturn(List.of(p));
        when(inventoryRepository.findAll()).thenReturn(List.of(inv));

        List<KnowledgeItem> items = knowledgeService.getAllKnowledgeItems();

        assertThat(items).isNotEmpty();
        // Check policies are included
        assertThat(items.stream().anyMatch(i -> i.getSourceType() == KnowledgeItem.SourceType.STORE_POLICY)).isTrue();
        // Check product is included
        assertThat(items.stream().anyMatch(i -> "product-50".equals(i.getId()))).isTrue();

        // Verify single-batch loading (zero N+1)
        verify(productRepository, times(1)).findAll();
        verify(inventoryRepository, times(1)).findAll();
    }

    @Test
    @DisplayName("6. Caching preserves index within TTL without hitting repositories multiple times")
    public void testIndexCaching() {
        when(productRepository.findAll()).thenReturn(List.of());
        when(inventoryRepository.findAll()).thenReturn(List.of());

        // First call
        knowledgeService.getAllKnowledgeItems();
        // Second call immediately
        knowledgeService.getAllKnowledgeItems();

        // Repositories should only be queried once
        verify(productRepository, times(1)).findAll();
        verify(inventoryRepository, times(1)).findAll();

        // Forced refresh should query again
        knowledgeService.refreshIndex();
        verify(productRepository, times(2)).findAll();
    }
}
