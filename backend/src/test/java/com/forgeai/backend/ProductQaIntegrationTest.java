package com.forgeai.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.backend.dto.ChatMessageDto;
import com.forgeai.backend.dto.ProductQaRequest;
import com.forgeai.backend.entity.Inventory;
import com.forgeai.backend.entity.Product;
import com.forgeai.backend.entity.ProductCategory;
import com.forgeai.backend.exception.AiTimeoutException;
import com.forgeai.backend.exception.AiUpstreamException;
import com.forgeai.backend.repository.InventoryRepository;
import com.forgeai.backend.repository.InventoryTransactionRepository;
import com.forgeai.backend.repository.ProductRepository;
import com.forgeai.backend.config.JwtUtil;
import com.forgeai.backend.entity.Role;
import com.forgeai.backend.service.ProductQaService;
import com.forgeai.backend.service.ai.LlmClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 5C Product Question & Answer Integration Tests.
 * 
 * Verifies:
 * 1. Valid question about an existing product.
 * 2. Accurate response grounded in product information.
 * 3. Nonexistent product returning 404.
 * 4. Blank question returning 400.
 * 5. Overlong question returning 400.
 * 6. Missing product specifications handled without fabricated answers.
 * 7. Price and stock retrieved from current database values.
 * 8. Gemini unavailable or timed out with a controlled error response.
 * 9. Product-specific context preserved across follow-up questions.
 * 10. Existing product, cart, inventory, and chatbot APIs remain unaffected.
 */
@SpringBootTest
@AutoConfigureMockMvc
public class ProductQaIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ProductQaService productQaService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private InventoryTransactionRepository inventoryTransactionRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private Product testSkillet;
    private Product testInactiveProduct;
    private final AtomicReference<String> capturedSystemPrompt = new AtomicReference<>();
    private final AtomicReference<List<ChatMessageDto>> capturedMessages = new AtomicReference<>();
    private final AtomicInteger callCount = new AtomicInteger(0);

    private static class StubLlmClient implements LlmClient {
        private final AtomicReference<String> promptRef;
        private final AtomicReference<List<ChatMessageDto>> messagesRef;
        private final AtomicInteger counter;
        private String reply;
        private RuntimeException errorToThrow;

        public StubLlmClient(AtomicReference<String> promptRef,
                             AtomicReference<List<ChatMessageDto>> messagesRef,
                             AtomicInteger counter,
                             String reply) {
            this.promptRef = promptRef;
            this.messagesRef = messagesRef;
            this.counter = counter;
            this.reply = reply;
        }

        public void setReply(String reply) {
            this.reply = reply;
        }

        public void setErrorToThrow(RuntimeException errorToThrow) {
            this.errorToThrow = errorToThrow;
        }

        @Override
        public String generateResponse(String systemPrompt, List<ChatMessageDto> messages) {
            counter.incrementAndGet();
            if (promptRef != null) {
                promptRef.set(systemPrompt);
            }
            if (messagesRef != null) {
                messagesRef.set(messages);
            }
            if (errorToThrow != null) {
                throw errorToThrow;
            }
            return reply;
        }

        @Override
        public boolean isConfigured() {
            return true;
        }

        @Override
        public String getProviderName() {
            return "stub-llm";
        }
    }

    private StubLlmClient stubLlmClient;

    @BeforeEach
    public void setup() {
        productQaService.clearConversations();
        capturedSystemPrompt.set(null);
        capturedMessages.set(null);
        callCount.set(0);

        stubLlmClient = new StubLlmClient(
                capturedSystemPrompt,
                capturedMessages,
                callCount,
                "The Cast Iron Skillet is priced at ₹1299.00 and currently has 15 units available in stock."
        );
        productQaService.setMockLlmClient(stubLlmClient);

        // Create test active product
        String skilletSku = "SKU-QA-SKILLET-" + System.currentTimeMillis();
        testSkillet = new Product(
                "Forge Cast Iron Skillet",
                "Pre-seasoned heavy-duty 10-inch skillet. Oven safe up to 260°C.",
                new BigDecimal("1299.00"),
                15,
                ProductCategory.KITCHEN_UTENSILS,
                "ForgeCulinary",
                skilletSku,
                "https://images.unsplash.com/photo-example"
        );
        testSkillet.setActive(true);
        testSkillet = productRepository.save(testSkillet);

        Inventory inv = new Inventory(testSkillet, 15, 5);
        inventoryRepository.save(inv);

        // Create test inactive product
        String inactiveSku = "SKU-QA-INACTIVE-" + System.currentTimeMillis();
        testInactiveProduct = new Product(
                "Discontinued Vintage Wok",
                "Vintage non-stick carbon steel wok.",
                new BigDecimal("899.00"),
                0,
                ProductCategory.KITCHEN_UTENSILS,
                "ForgeCulinary",
                inactiveSku,
                null
        );
        testInactiveProduct.setActive(false);
        testInactiveProduct = productRepository.save(testInactiveProduct);
    }

    @AfterEach
    public void cleanup() {
        productQaService.clearConversations();
        productQaService.clearMockLlmClient();

        if (testSkillet != null && testSkillet.getId() != null) {
            inventoryTransactionRepository.deleteByProductId(testSkillet.getId());
            inventoryRepository.deleteByProductId(testSkillet.getId());
            productRepository.deleteById(testSkillet.getId());
        }

        if (testInactiveProduct != null && testInactiveProduct.getId() != null) {
            inventoryTransactionRepository.deleteByProductId(testInactiveProduct.getId());
            inventoryRepository.deleteByProductId(testInactiveProduct.getId());
            productRepository.deleteById(testInactiveProduct.getId());
        }
    }

    // 1. Valid question about an existing product
    @Test
    @DisplayName("1. Valid question about existing product returns 200 OK with grounded answer")
    public void testValidQuestionAboutExistingProduct() throws Exception {
        ProductQaRequest request = new ProductQaRequest("Is this skillet oven safe?");

        mockMvc.perform(post("/api/products/" + testSkillet.getId() + "/qa")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId", is(testSkillet.getId().intValue())))
                .andExpect(jsonPath("$.productName", is("Forge Cast Iron Skillet")))
                .andExpect(jsonPath("$.answer", notNullValue()))
                .andExpect(jsonPath("$.conversationId", notNullValue()))
                .andExpect(jsonPath("$.sources", hasItem(containsString("Live Catalog Record"))));

        assertThat(callCount.get()).isEqualTo(1);
    }

    // 2. Accurate response grounded in product information
    @Test
    @DisplayName("2. Accurate response grounds system prompt with product attributes")
    public void testResponseGroundedInProductInformation() throws Exception {
        ProductQaRequest request = new ProductQaRequest("Tell me about this skillet.");

        mockMvc.perform(post("/api/products/" + testSkillet.getId() + "/qa")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());

        String prompt = capturedSystemPrompt.get();
        assertThat(prompt).isNotNull();
        assertThat(prompt).contains("Forge Cast Iron Skillet");
        assertThat(prompt).contains("ForgeCulinary");
        assertThat(prompt).contains("KITCHEN_UTENSILS");
        assertThat(prompt).contains("1299.00");
        assertThat(prompt).contains("IN STOCK (15 units available)");
        assertThat(prompt).contains("Pre-seasoned heavy-duty 10-inch skillet");
    }

    // 3. Nonexistent product returning 404
    @Test
    @DisplayName("3. Nonexistent or inactive product returns 404 Not Found")
    public void testNonexistentOrInactiveProductReturns404() throws Exception {
        ProductQaRequest request = new ProductQaRequest("What is this item?");

        // Missing ID
        mockMvc.perform(post("/api/products/999999/qa")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error", containsString("not found")));

        // Inactive product
        mockMvc.perform(post("/api/products/" + testInactiveProduct.getId() + "/qa")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error", containsString("unavailable")));
    }

    // 4. Blank question returning 400
    @Test
    @DisplayName("4. Blank or empty question returns 400 Bad Request")
    public void testBlankQuestionReturns400() throws Exception {
        ProductQaRequest emptyRequest = new ProductQaRequest("   ");

        mockMvc.perform(post("/api/products/" + testSkillet.getId() + "/qa")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(emptyRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("cannot be empty")));
    }

    // 5. Overlong question returning 400
    @Test
    @DisplayName("5. Overlong question exceeding max characters returns 400 Bad Request")
    public void testOverlongQuestionReturns400() throws Exception {
        String longQuestion = "A".repeat(1001);
        ProductQaRequest request = new ProductQaRequest(longQuestion);

        mockMvc.perform(post("/api/products/" + testSkillet.getId() + "/qa")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("exceeds maximum allowed length")));
    }

    // 6. Missing product specifications handled without fabricated answers
    @Test
    @DisplayName("6. Missing specifications prompt instructs not to fabricate unlisted details")
    public void testMissingSpecificationsPromptInstructions() throws Exception {
        ProductQaRequest request = new ProductQaRequest("Is this skillet microwave safe?");

        mockMvc.perform(post("/api/products/" + testSkillet.getId() + "/qa")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());

        String prompt = capturedSystemPrompt.get();
        assertThat(prompt).contains("TRUTHFULNESS & MISSING SPECIFICATIONS");
        assertThat(prompt).contains("This information is not available in the product data.");
    }

    // 7. Price and stock retrieved from current database values
    @Test
    @DisplayName("7. Price and stock are retrieved from current database values dynamically")
    public void testPriceAndStockRetrievedFromCurrentDatabaseValues() throws Exception {
        // Update price in DB
        testSkillet.setPrice(new BigDecimal("1599.50"));
        testSkillet = productRepository.save(testSkillet);

        // Update inventory in DB
        Inventory inv = inventoryRepository.findByProductId(testSkillet.getId()).orElseThrow();
        inv.setAvailableStock(3);
        inventoryRepository.save(inv);

        ProductQaRequest request = new ProductQaRequest("How much does this cost and is it in stock?");

        mockMvc.perform(post("/api/products/" + testSkillet.getId() + "/qa")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());

        String prompt = capturedSystemPrompt.get();
        assertThat(prompt).contains("Price: ₹1599.50");
        assertThat(prompt).contains("LOW STOCK (3 units remaining)");
        assertThat(prompt).contains("Available Stock Units: 3");
    }

    // 8. Gemini unavailable or timed out with a controlled error response
    @Test
    @DisplayName("8. AI service upstream failure returns 502 and timeout returns 504")
    public void testAiFailureReturnsControlledErrorCodes() throws Exception {
        // Upstream 502
        stubLlmClient.setErrorToThrow(new AiUpstreamException("Gemini upstream returned 503"));
        ProductQaRequest request1 = new ProductQaRequest("What is this?");

        mockMvc.perform(post("/api/products/" + testSkillet.getId() + "/qa")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request1)))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error", containsString("upstream")));

        // Timeout 504
        stubLlmClient.setErrorToThrow(new AiTimeoutException("Gemini request timed out"));
        ProductQaRequest request2 = new ProductQaRequest("What is this?");

        mockMvc.perform(post("/api/products/" + testSkillet.getId() + "/qa")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request2)))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.error", containsString("timed out")));
    }

    // 9. Product-specific context preserved across follow-up questions
    @Test
    @DisplayName("9. Multi-turn conversation preserves product context and chat history across turns")
    public void testMultiTurnFollowUpPreservesContext() throws Exception {
        stubLlmClient.setErrorToThrow(null);
        stubLlmClient.setReply("Yes, it is pre-seasoned and ready to use.");

        // First question
        ProductQaRequest turn1 = new ProductQaRequest("Is it pre-seasoned?");
        String turn1ResponseJson = mockMvc.perform(post("/api/products/" + testSkillet.getId() + "/qa")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(turn1)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String conversationId = objectMapper.readTree(turn1ResponseJson).get("conversationId").asText();
        assertThat(conversationId).isNotBlank();

        // Second follow-up question using the same conversationId
        stubLlmClient.setReply("It can be washed with warm water and a brush; avoid harsh soap.");
        ProductQaRequest turn2 = new ProductQaRequest("How should I wash it?", conversationId);

        mockMvc.perform(post("/api/products/" + testSkillet.getId() + "/qa")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(turn2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversationId", is(conversationId)))
                .andExpect(jsonPath("$.productId", is(testSkillet.getId().intValue())));

        // Verify history has both turns
        List<ChatMessageDto> messages = capturedMessages.get();
        assertThat(messages).hasSize(3); // user turn 1, assistant turn 1, user turn 2
        assertThat(messages.get(0).getContent()).isEqualTo("Is it pre-seasoned?");
        assertThat(messages.get(1).getContent()).isEqualTo("Yes, it is pre-seasoned and ready to use.");
        assertThat(messages.get(2).getContent()).isEqualTo("How should I wash it?");
    }

    // 10. Existing product, cart, inventory, and chatbot APIs remain unaffected
    @Test
    @DisplayName("10. Existing product catalog, inventory, and chat endpoints remain unaffected")
    public void testExistingApisRemainUnaffected() throws Exception {
        // GET /api/products returns active products
        mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", isA(List.class)))
                .andExpect(jsonPath("$.length()", greaterThanOrEqualTo(1)));

        // GET /api/products/{id} returns single product
        mockMvc.perform(get("/api/products/" + testSkillet.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(testSkillet.getId().intValue())))
                .andExpect(jsonPath("$.name", is("Forge Cast Iron Skillet")));

        // Alternative endpoint POST /api/chat/product/{id} works identically
        ProductQaRequest request = new ProductQaRequest("What category is this?");
        mockMvc.perform(post("/api/chat/product/" + testSkillet.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId", is(testSkillet.getId().intValue())))
                .andExpect(jsonPath("$.productName", is("Forge Cast Iron Skillet")));
    }

    // 11. Guest users can ask product questions without 401 Unauthorized
    @Test
    @DisplayName("11. Guest user without token can access product Q&A successfully")
    public void testGuestProductQaAccess() throws Exception {
        ProductQaRequest request = new ProductQaRequest("Is this skillet suitable for baking?");

        mockMvc.perform(post("/api/products/" + testSkillet.getId() + "/qa")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId", is(testSkillet.getId().intValue())))
                .andExpect(jsonPath("$.answer", notNullValue()));
    }

    // 12. Authenticated customers with valid JWT can access product Q&A
    @Test
    @DisplayName("12. Authenticated customer with valid JWT can access product Q&A successfully")
    public void testAuthenticatedCustomerProductQa() throws Exception {
        String customerJwt = JwtUtil.generateToken(999L, "customer_qa@forgeai.com", Role.CUSTOMER.name());
        ProductQaRequest request = new ProductQaRequest("What is the diameter?");

        mockMvc.perform(post("/api/products/" + testSkillet.getId() + "/qa")
                .header("Authorization", "Bearer " + customerJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId", is(testSkillet.getId().intValue())))
                .andExpect(jsonPath("$.answer", notNullValue()));
    }

    // 13. Invalid or expired JWT does not block public product Q&A
    @Test
    @DisplayName("13. Expired or malformed token falls back gracefully for public product Q&A")
    public void testExpiredOrMalformedTokenAllowsPublicProductQa() throws Exception {
        // Expired/malformed JWT string
        String badJwt = "eyJhbGciOiJIUzI1NiJ9.eyJpZCI6OTk5LCJleHAiOjEwMDAwMDAwMDB9.invalid_signature";
        ProductQaRequest request = new ProductQaRequest("Can I use this on induction?");

        mockMvc.perform(post("/api/products/" + testSkillet.getId() + "/qa")
                .header("Authorization", "Bearer " + badJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId", is(testSkillet.getId().intValue())));
    }

    // 14. Admin-only endpoints remain strictly protected from guests and customers
    @Test
    @DisplayName("14. Admin-only endpoints remain protected (401 for guests, 403 for customers)")
    public void testAdminEndpointsRemainProtected() throws Exception {
        String testProductJson = "{\"name\":\"Hacker Pan\",\"price\":10.00,\"stockQuantity\":5,\"category\":\"KITCHEN_UTENSILS\"}";

        // Guest denied with 401
        mockMvc.perform(post("/api/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content(testProductJson))
                .andExpect(status().isUnauthorized());

        // Customer denied with 403
        String customerJwt = JwtUtil.generateToken(888L, "shopper@forgeai.com", Role.CUSTOMER.name());
        mockMvc.perform(post("/api/products")
                .header("Authorization", "Bearer " + customerJwt)
                .contentType(MediaType.APPLICATION_JSON)
                .content(testProductJson))
                .andExpect(status().isForbidden());
    }

    // 15. Customer-specific cart and orders endpoints remain strictly protected
    @Test
    @DisplayName("15. Customer cart and order APIs remain protected (401 for guests)")
    public void testCartAndOrdersRemainProtected() throws Exception {
        // Cart requires authentication
        mockMvc.perform(get("/api/cart"))
                .andExpect(status().isUnauthorized());

        // Orders requires authentication
        mockMvc.perform(get("/api/orders"))
                .andExpect(status().isUnauthorized());
    }
}
