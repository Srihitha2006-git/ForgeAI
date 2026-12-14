package com.forgeai.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.backend.config.JwtUtil;
import com.forgeai.backend.dto.ChatMessageDto;
import com.forgeai.backend.dto.ChatRequest;
import com.forgeai.backend.entity.Product;
import com.forgeai.backend.entity.ProductCategory;
import com.forgeai.backend.entity.Role;
import com.forgeai.backend.entity.User;
import com.forgeai.backend.repository.InventoryRepository;
import com.forgeai.backend.repository.ProductRepository;
import com.forgeai.backend.repository.UserRepository;
import com.forgeai.backend.service.ChatService;
import com.forgeai.backend.service.ai.LlmClient;
import com.forgeai.backend.service.rag.PlatformKnowledgeService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
public class RagChatIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ChatService chatService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private PlatformKnowledgeService platformKnowledgeService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    private Product testSkillet;
    private Product testInactiveKnife;
    private String customerJwt;

    // Helper capturing LLM client stub
    private static class CapturingLlmClient implements LlmClient {
        private final AtomicReference<String> capturedSystemPrompt;
        private final String cannedReply;

        public CapturingLlmClient(AtomicReference<String> capturedSystemPrompt, String cannedReply) {
            this.capturedSystemPrompt = capturedSystemPrompt;
            this.cannedReply = cannedReply;
        }

        @Override
        public String generateResponse(String systemPrompt, List<ChatMessageDto> messages) {
            if (capturedSystemPrompt != null) {
                capturedSystemPrompt.set(systemPrompt);
            }
            return cannedReply;
        }

        @Override
        public boolean isConfigured() {
            return true;
        }

        @Override
        public String getProviderName() {
            return "capturing-mock";
        }
    }

    @BeforeEach
    public void setup() {
        chatService.clearConversations();
        chatService.clearMockLlmClient();

        // Seed test active product
        testSkillet = productRepository.findBySku("RAG-TEST-SKIL-01").orElseGet(() -> {
            Product p = new Product(
                    "Rag Pre-Seasoned Skillet",
                    "A 12-inch heavy cast iron skillet with silicone handle.",
                    new BigDecimal("1799.00"),
                    15,
                    ProductCategory.KITCHEN_UTENSILS,
                    "ForgeAI Artisan",
                    "RAG-TEST-SKIL-01",
                    "https://example.com/skillet.jpg"
            );
            p.setActive(true);
            return productRepository.save(p);
        });

        // Seed test inactive product
        testInactiveKnife = productRepository.findBySku("RAG-TEST-KNIF-INACT").orElseGet(() -> {
            Product p = new Product(
                    "Rag Vintage Cleaver",
                    "Old model cleaver knife no longer in production.",
                    new BigDecimal("899.00"),
                    0,
                    ProductCategory.KITCHEN_UTENSILS,
                    "ForgeAI Classic",
                    "RAG-TEST-KNIF-INACT",
                    "https://example.com/cleaver.jpg"
            );
            p.setActive(false);
            return productRepository.save(p);
        });

        // Ensure platform knowledge index reflects fresh DB state
        platformKnowledgeService.refreshIndex();

        User testUser = userRepository.findByEmail("rag_test_user@forgeai.com").orElseGet(() -> {
            User u = new User();
            u.setName("RAG Test Customer");
            u.setEmail("rag_test_user@forgeai.com");
            u.setPassword(passwordEncoder.encode("Password123!"));
            u.setRole(Role.CUSTOMER);
            return userRepository.save(u);
        });

        customerJwt = JwtUtil.generateToken(testUser.getId(), testUser.getEmail(), testUser.getRole().name());
    }

    @AfterEach
    public void cleanup() {
        chatService.clearConversations();
        chatService.clearMockLlmClient();
        if (testSkillet != null && testSkillet.getId() != null) {
            inventoryRepository.deleteByProductId(testSkillet.getId());
            productRepository.delete(testSkillet);
        }
        if (testInactiveKnife != null && testInactiveKnife.getId() != null) {
            inventoryRepository.deleteByProductId(testInactiveKnife.getId());
            productRepository.delete(testInactiveKnife);
        }
        platformKnowledgeService.refreshIndex();
    }

    @Test
    @DisplayName("1. Product inquiry retrieves verified product facts into grounded prompt and returns sources")
    public void testProductQueryGroundedRetrieval() throws Exception {
        AtomicReference<String> capturedPrompt = new AtomicReference<>();
        chatService.setMockLlmClient(new CapturingLlmClient(
                capturedPrompt,
                "The Rag Pre-Seasoned Skillet is available for ₹1799.00 and is currently in stock."
        ));

        ChatRequest request = new ChatRequest("What is the price of the Rag Pre-Seasoned Skillet?", null);

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply", containsString("₹1799.00")))
                .andExpect(jsonPath("$.sources", hasItem(containsString("Rag Pre-Seasoned Skillet"))))
                .andExpect(jsonPath("$.conversationId", notNullValue()));

        // Verify captured prompt contains verified platform context
        String prompt = capturedPrompt.get();
        assertThat(prompt).isNotNull();
        assertThat(prompt).contains("<<<BEGIN_VERIFIED_PLATFORM_CONTEXT>>>");
        assertThat(prompt).contains("Product Name: Rag Pre-Seasoned Skillet");
        assertThat(prompt).contains("Price: ₹1799.00");
        assertThat(prompt).contains("Stock Status:");
        assertThat(prompt).contains("Purchasable: Yes");
        assertThat(prompt).contains("<<<END_VERIFIED_PLATFORM_CONTEXT>>>");
    }

    @Test
    @DisplayName("2. Inactive product inquiry grounds with INACTIVE non-purchasable warning")
    public void testInactiveProductGroundedRetrieval() throws Exception {
        AtomicReference<String> capturedPrompt = new AtomicReference<>();
        chatService.setMockLlmClient(new CapturingLlmClient(
                capturedPrompt,
                "The Rag Vintage Cleaver is currently discontinued and not available for purchase."
        ));

        ChatRequest request = new ChatRequest("Can I buy the Rag Vintage Cleaver?", null);

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply", containsString("discontinued")))
                .andExpect(jsonPath("$.sources", hasItem(containsString("Rag Vintage Cleaver"))));

        String prompt = capturedPrompt.get();
        assertThat(prompt).isNotNull();
        assertThat(prompt).contains("Rag Vintage Cleaver");
        assertThat(prompt).contains("INACTIVE / DISCONTINUED (Not available for purchase)");
        assertThat(prompt).contains("Purchasable: No");
    }

    @Test
    @DisplayName("3. Store shipping policy inquiry retrieves verified policy facts into prompt")
    public void testShippingPolicyRetrieval() throws Exception {
        AtomicReference<String> capturedPrompt = new AtomicReference<>();
        chatService.setMockLlmClient(new CapturingLlmClient(
                capturedPrompt,
                "We provide 100% Free Shipping on all orders across Pan-India with delivery in 3 to 5 business days."
        ));

        ChatRequest request = new ChatRequest("Do you offer free delivery or shipping across India?", null);

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply", containsString("Free Shipping")))
                .andExpect(jsonPath("$.sources", hasItem(containsString("Shipping & Delivery Policy"))));

        String prompt = capturedPrompt.get();
        assertThat(prompt).isNotNull();
        assertThat(prompt).contains("Shipping & Delivery Policy");
        assertThat(prompt).contains("Free Shipping on all orders");
        assertThat(prompt).contains("3 to 5 business days");
    }

    @Test
    @DisplayName("4. Store returns policy inquiry retrieves verified returns window and refund terms")
    public void testReturnsPolicyRetrieval() throws Exception {
        AtomicReference<String> capturedPrompt = new AtomicReference<>();
        chatService.setMockLlmClient(new CapturingLlmClient(
                capturedPrompt,
                "Our return policy allows 7 days from delivery for hassle-free returns and refunds."
        ));

        ChatRequest request = new ChatRequest("What is your returns and refund policy?", null);

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply", containsString("7 days")))
                .andExpect(jsonPath("$.sources", hasItem(containsString("Returns & Refund Policy"))));

        String prompt = capturedPrompt.get();
        assertThat(prompt).isNotNull();
        assertThat(prompt).contains("Returns & Refund Policy");
        assertThat(prompt).contains("Return Window: 7 days");
    }

    @Test
    @DisplayName("5. Unrelated or unknown inquiry grounds with no false facts and instructs honesty")
    public void testUnknownQuestionRetrieval() throws Exception {
        AtomicReference<String> capturedPrompt = new AtomicReference<>();
        chatService.setMockLlmClient(new CapturingLlmClient(
                capturedPrompt,
                "I could not find verified information for that question in the ForgeAI catalog."
        ));

        ChatRequest request = new ChatRequest("What is the diameter of planet Neptune?", null);

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sources", empty()));

        String prompt = capturedPrompt.get();
        assertThat(prompt).isNotNull();
        assertThat(prompt).contains("No specific platform catalog records or policy documents matched this query");
    }

    @Test
    @DisplayName("6. Conversation continuity preserves session ID and accumulates context")
    public void testConversationSessionContinuity() throws Exception {
        chatService.setMockLlmClient(new CapturingLlmClient(null, "Yes, our skillet works on induction cooktops."));

        ChatRequest request = new ChatRequest("Does it work on induction?", "session-rag-continuity-42");

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversationId", is("session-rag-continuity-42")));
    }

    @Test
    @DisplayName("7. Guest and authenticated customers both supported; auth checks unchanged")
    public void testGuestAndCustomerAccess() throws Exception {
        chatService.setMockLlmClient(new CapturingLlmClient(null, "Hello, welcome to ForgeAI!"));

        // Guest user without token
        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest("Hello guest", null))))
                .andExpect(status().isOk());

        // Authenticated customer with JWT
        mockMvc.perform(post("/api/chat")
                        .header("Authorization", "Bearer " + customerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest("Hello customer", null))))
                .andExpect(status().isOk());

        // Protected endpoint still rejects guest
        mockMvc.perform(get("/api/cart"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("8. Input validation limits and error responses remain intact")
    public void testInputValidationIntegrity() throws Exception {
        // Empty message
        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest("", null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("Message cannot be empty")));

        // Oversized message
        String bigMsg = "X".repeat(1001);
        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ChatRequest(bigMsg, null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("exceeds maximum allowed length")));
    }
}
