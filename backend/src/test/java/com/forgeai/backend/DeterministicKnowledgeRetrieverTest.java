package com.forgeai.backend;

import com.forgeai.backend.entity.ProductCategory;
import com.forgeai.backend.service.rag.DeterministicKnowledgeRetriever;
import com.forgeai.backend.service.rag.KnowledgeItem;
import com.forgeai.backend.service.rag.PlatformKnowledgeProvider;
import com.forgeai.backend.service.rag.PlatformKnowledgeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

public class DeterministicKnowledgeRetrieverTest {

    private PlatformKnowledgeProvider platformKnowledgeProvider;
    private DeterministicKnowledgeRetriever retriever;

    private KnowledgeItem skilletItem;
    private KnowledgeItem knifeItem;
    private KnowledgeItem shippingPolicy;
    private KnowledgeItem returnsPolicy;

    @BeforeEach
    public void setup() {
        skilletItem = new KnowledgeItem(
                "product-1",
                "Cast Iron Skillet (ForgeAI Signature)",
                KnowledgeItem.SourceType.PRODUCT,
                "Product Name: Cast Iron Skillet\nBrand: ForgeAI Signature\nCategory: KITCHEN_UTENSILS\nPrice: ₹1499.00\nStock Status: IN STOCK (25 units available)\nPurchasable: Yes\nSKU: COOK-SKIL-01\nDescription: Heavy-duty pre-seasoned cast iron skillet for searing and baking.",
                Map.of(
                        "productId", 1L,
                        "name", "Cast Iron Skillet",
                        "brand", "ForgeAI Signature",
                        "category", ProductCategory.KITCHEN_UTENSILS.name(),
                        "price", new BigDecimal("1499.00"),
                        "active", true,
                        "purchasable", true
                )
        );

        knifeItem = new KnowledgeItem(
                "product-2",
                "Chef Knife 8-Inch (ForgeAI Signature)",
                KnowledgeItem.SourceType.PRODUCT,
                "Product Name: Chef Knife 8-Inch\nBrand: ForgeAI Signature\nCategory: KITCHEN_UTENSILS\nPrice: ₹2199.00\nStock Status: LOW STOCK (3 units remaining)\nPurchasable: Yes\nSKU: CUTL-KNIF-01\nDescription: Japanese high-carbon stainless steel ergonomic kitchen knife.",
                Map.of(
                        "productId", 2L,
                        "name", "Chef Knife 8-Inch",
                        "brand", "ForgeAI Signature",
                        "category", ProductCategory.KITCHEN_UTENSILS.name(),
                        "price", new BigDecimal("2199.00"),
                        "active", true,
                        "purchasable", true
                )
        );

        shippingPolicy = new KnowledgeItem(
                "policy-shipping",
                "Store Shipping & Delivery Policy",
                KnowledgeItem.SourceType.STORE_POLICY,
                "Shipping & Delivery Policy:\n- Free shipping across Pan India.\n- Standard delivery in 3 to 5 business days.",
                Map.of(
                        "policyType", "SHIPPING",
                        "keywords", "shipping delivery free shipping pan india courier timeline delivery time dispatch"
                )
        );

        returnsPolicy = new KnowledgeItem(
                "policy-returns",
                "Store Returns & Refund Policy",
                KnowledgeItem.SourceType.STORE_POLICY,
                "Returns & Refund Policy:\n- 7-day hassle-free return window.\n- Refunds processed within 5 to 7 business days.",
                Map.of(
                        "policyType", "RETURNS",
                        "keywords", "return refund exchange replace return policy money back cancellation damaged item"
                )
        );

        platformKnowledgeProvider = new PlatformKnowledgeProvider() {
            @Override
            public List<KnowledgeItem> getAllKnowledgeItems() {
                return List.of(skilletItem, knifeItem, shippingPolicy, returnsPolicy);
            }

            @Override
            public void refreshIndex() {
            }
        };

        retriever = new DeterministicKnowledgeRetriever(platformKnowledgeProvider, 4, 0.20);
    }

    @Test
    @DisplayName("1. Text normalization correctly cleans punctuation, case, and spacing")
    public void testTextNormalization() {
        String raw = "  Hello, World! What's the price of skillet???   ";
        String normalized = DeterministicKnowledgeRetriever.normalizeText(raw);
        assertThat(normalized).isEqualTo("hello world what s the price of skillet");
    }

    @Test
    @DisplayName("2. Meaningful token extraction strips standard stop words")
    public void testTokenExtraction() {
        String normalized = "what is the price of the cast iron skillet";
        List<String> tokens = DeterministicKnowledgeRetriever.extractMeaningfulTokens(normalized);
        assertThat(tokens).contains("cast", "iron", "skillet");
        assertThat(tokens).doesNotContain("what", "is", "the", "of", "price");
    }

    @Test
    @DisplayName("3. Relevant product query retrieves matching product with high score")
    public void testRelevantProductRetrieval() {
        List<KnowledgeItem> results = retriever.retrieve("Tell me about the cast iron skillet");
        assertThat(results).isNotEmpty();
        assertThat(results.get(0).getId()).isEqualTo("product-1");
        assertThat(results.get(0).getScore()).isGreaterThan(0.20);
    }

    @Test
    @DisplayName("4. Policy query retrieves matching policy item")
    public void testPolicyRetrieval() {
        List<KnowledgeItem> results = retriever.retrieve("Do you offer free shipping delivery?");
        assertThat(results).isNotEmpty();
        assertThat(results.get(0).getId()).isEqualTo("policy-shipping");
        assertThat(results.get(0).getTitle()).contains("Shipping");
    }

    @Test
    @DisplayName("5. Return policy query retrieves return policy")
    public void testReturnPolicyRetrieval() {
        List<KnowledgeItem> results = retriever.retrieve("How can I return or get a refund for an item?");
        assertThat(results).isNotEmpty();
        assertThat(results.get(0).getId()).isEqualTo("policy-returns");
    }

    @Test
    @DisplayName("6. Empty, whitespace, or punctuation-only query returns empty list")
    public void testEmptyQueryReturnsEmpty() {
        assertThat(retriever.retrieve("")).isEmpty();
        assertThat(retriever.retrieve("   ")).isEmpty();
        assertThat(retriever.retrieve(null)).isEmpty();
        assertThat(retriever.retrieve("??? !!!")).isEmpty();
    }

    @Test
    @DisplayName("7. Irrelevant non-platform query yields empty list (below threshold)")
    public void testIrrelevantQueryReturnsEmpty() {
        List<KnowledgeItem> results = retriever.retrieve("Jupiter spacecraft atmospheric probe speed");
        assertThat(results).isEmpty();
    }

    @Test
    @DisplayName("8. Retrieval respects maxResults limit")
    public void testRetrievalLimit() {
        List<KnowledgeItem> results = retriever.retrieve("ForgeAI store items policy knife skillet", 2);
        assertThat(results.size()).isLessThanOrEqualTo(2);
    }

    @Test
    @DisplayName("9. Highest-price / costly query retrieves products sorted by price descending")
    public void testHighestPriceRetrieval() {
        List<KnowledgeItem> results = retriever.retrieve("costly product in this platform");
        assertThat(results).hasSize(2);
        assertThat(results.get(0).getId()).isEqualTo("product-2"); // Chef Knife ₹2199.00
        assertThat(results.get(1).getId()).isEqualTo("product-1"); // Cast Iron Skillet ₹1499.00
    }

    @Test
    @DisplayName("10. Lowest-price / cheapest query retrieves products sorted by price ascending")
    public void testLowestPriceRetrieval() {
        List<KnowledgeItem> results = retriever.retrieve("cheapest product available");
        assertThat(results).hasSize(2);
        assertThat(results.get(0).getId()).isEqualTo("product-1"); // Cast Iron Skillet ₹1499.00
        assertThat(results.get(1).getId()).isEqualTo("product-2"); // Chef Knife ₹2199.00
    }

    @Test
    @DisplayName("11. General catalog overview query returns active catalog summary")
    public void testCatalogOverviewRetrieval() {
        List<KnowledgeItem> results = retriever.retrieve("what products do you sell");
        assertThat(results).isNotEmpty();
        assertThat(results.get(0).getId()).isEqualTo("catalog-overview");
        assertThat(results.get(0).getContent()).contains("Cast Iron Skillet").contains("Chef Knife 8-Inch");
    }
}
