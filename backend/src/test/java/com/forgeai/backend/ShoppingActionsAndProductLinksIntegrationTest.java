package com.forgeai.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.backend.config.JwtUtil;
import com.forgeai.backend.dto.ChatMessageDto;
import com.forgeai.backend.dto.ChatRequest;
import com.forgeai.backend.dto.ShoppingActionRequest;
import com.forgeai.backend.entity.*;
import com.forgeai.backend.repository.CartItemRepository;
import com.forgeai.backend.repository.CartRepository;
import com.forgeai.backend.repository.ProductRepository;
import com.forgeai.backend.repository.UserRepository;
import com.forgeai.backend.service.CartService;
import com.forgeai.backend.service.ChatService;
import com.forgeai.backend.service.ShoppingActionService;
import com.forgeai.backend.service.ai.LlmClient;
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
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
public class ShoppingActionsAndProductLinksIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ChatService chatService;

    @Autowired
    private ShoppingActionService shoppingActionService;

    @Autowired
    private CartService cartService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private CartRepository cartRepository;

    @Autowired
    private CartItemRepository cartItemRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    private User testCustomer;
    private String customerJwt;
    private Product cookwareProduct;
    private Product fryingPanProduct;
    private Product outOfStockProduct;

    @BeforeEach
    public void setup() {
        chatService.clearConversations();
        shoppingActionService.clearAllContext();

        testCustomer = userRepository.findByEmail("phase5_shopper@forgeai.com").orElseGet(() -> {
            User u = new User();
            u.setName("Phase 5 Shopper");
            u.setEmail("phase5_shopper@forgeai.com");
            u.setPassword(passwordEncoder.encode("Password123!"));
            u.setRole(Role.CUSTOMER);
            return userRepository.save(u);
        });

        customerJwt = JwtUtil.generateToken(testCustomer.getId(), testCustomer.getEmail(), testCustomer.getRole().name());

        // Clear existing cart for clean tests
        cartRepository.findByUser(testCustomer).ifPresent(cart -> {
            cart.getItems().clear();
            cartRepository.save(cart);
        });

        // Ensure cookware and frying pan test products exist
        cookwareProduct = productRepository.findAll().stream()
                .filter(p -> p.getName().toLowerCase().contains("cookware set"))
                .findFirst()
                .orElseGet(() -> {
                    Product p = new Product();
                    p.setName("Stainless Steel Cookware Set");
                    p.setDescription("Premium cookware set");
                    p.setPrice(new BigDecimal("189.99"));
                    p.setStockQuantity(25);
                    p.setActive(true);
                    p.setCategory(ProductCategory.KITCHEN_UTENSILS);
                    p.setBrand("ChefMaster");
                    p.setSku("TEST-SS-COOK-01");
                    return productRepository.save(p);
                });

        fryingPanProduct = productRepository.findAll().stream()
                .filter(p -> p.getName().toLowerCase().contains("frying pan"))
                .findFirst()
                .orElseGet(() -> {
                    Product p = new Product();
                    p.setName("Non-Stick Frying Pan");
                    p.setDescription("Heavy-duty frying pan");
                    p.setPrice(new BigDecimal("34.99"));
                    p.setStockQuantity(40);
                    p.setActive(true);
                    p.setCategory(ProductCategory.KITCHEN_UTENSILS);
                    p.setBrand("PanPerfect");
                    p.setSku("TEST-NS-FRY-01");
                    return productRepository.save(p);
                });

        outOfStockProduct = productRepository.findAll().stream()
                .filter(p -> p.getStockQuantity() == 0 && Boolean.TRUE.equals(p.getActive()))
                .findFirst()
                .orElseGet(() -> {
                    Product p = new Product();
                    p.setName("Limited Edition Espresso Machine");
                    p.setDescription("Sold out machine");
                    p.setPrice(new BigDecimal("499.99"));
                    p.setStockQuantity(0);
                    p.setActive(true);
                    p.setCategory(ProductCategory.KITCHEN_UTENSILS);
                    p.setBrand("BrewCraft");
                    p.setSku("TEST-OOS-ESP-01");
                    return productRepository.save(p);
                });
    }

    @AfterEach
    public void tearDown() {
        chatService.clearConversations();
        shoppingActionService.clearAllContext();
        cartRepository.findByUser(testCustomer).ifPresent(cart -> {
            cart.getItems().clear();
            cartRepository.save(cart);
        });
    }

    @Test
    @DisplayName("1. Add unambiguous product by name mutates database cart and returns confirmed action")
    void testAddUnambiguousProductByName() throws Exception {
        ChatRequest req = new ChatRequest();
        req.setMessage("Add the stainless steel cookware set to my cart.");

        mockMvc.perform(post("/api/chat")
                        .header("Authorization", "Bearer " + customerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action.status", is("SUCCESS")))
                .andExpect(jsonPath("$.action.productName", containsString("Cookware Set")))
                .andExpect(jsonPath("$.action.quantity", is(1)))
                .andExpect(jsonPath("$.cartUpdated", is(true)))
                .andExpect(jsonPath("$.cartCount", greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.reply", containsString("Added 1 ×")));

        // Verify direct database persistence
        Cart cart = cartRepository.findByUser(testCustomer).orElseThrow();
        assertThat(cart.getItems()).isNotEmpty();
        assertThat(cart.getItems().stream().anyMatch(i -> i.getProduct().getId().equals(cookwareProduct.getId()))).isTrue();
    }

    @Test
    @DisplayName("2. Add product using 'this product' when product context ID is provided")
    void testAddProductWithContext() throws Exception {
        ChatRequest req = new ChatRequest();
        req.setMessage("Add this product to my cart.");
        req.setProductId(fryingPanProduct.getId());

        mockMvc.perform(post("/api/chat")
                        .header("Authorization", "Bearer " + customerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action.status", is("SUCCESS")))
                .andExpect(jsonPath("$.action.productId", is(fryingPanProduct.getId().intValue())))
                .andExpect(jsonPath("$.action.productName", is(fryingPanProduct.getName())))
                .andExpect(jsonPath("$.cartUpdated", is(true)));

        Cart cart = cartRepository.findByUser(testCustomer).orElseThrow();
        assertThat(cart.getItems().stream().anyMatch(i -> i.getProduct().getId().equals(fryingPanProduct.getId()))).isTrue();
    }

    @Test
    @DisplayName("3. Add specified quantity parsed from natural language (e.g. 'two frying pans')")
    void testAddSpecifiedQuantity() throws Exception {
        ChatRequest req = new ChatRequest();
        req.setMessage("Add two frying pans to my cart.");

        mockMvc.perform(post("/api/chat")
                        .header("Authorization", "Bearer " + customerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action.status", is("SUCCESS")))
                .andExpect(jsonPath("$.action.quantity", is(2)))
                .andExpect(jsonPath("$.reply", containsString("2 ×")));

        Cart cart = cartRepository.findByUser(testCustomer).orElseThrow();
        Optional<CartItem> item = cart.getItems().stream()
                .filter(i -> i.getProduct().getId().equals(fryingPanProduct.getId()))
                .findFirst();
        assertThat(item).isPresent();
        assertThat(item.get().getQuantity()).isEqualTo(2);
    }

    @Test
    @DisplayName("4. Ambiguous product request asks clarifying question and provides matching candidates")
    void testAmbiguousProductRequest() throws Exception {
        ChatRequest req = new ChatRequest();
        req.setMessage("Add a chair to my cart.");

        mockMvc.perform(post("/api/chat")
                        .header("Authorization", "Bearer " + customerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action.status", is("AMBIGUOUS")))
                .andExpect(jsonPath("$.suggestedProducts", hasSize(greaterThanOrEqualTo(2))))
                .andExpect(jsonPath("$.cartUpdated", is(false)));

        // Verify cart is NOT mutated
        Cart cart = cartRepository.findByUser(testCustomer).orElse(null);
        if (cart != null) {
            assertThat(cart.getItems()).isEmpty();
        }
    }

    @Test
    @DisplayName("5. Missing or invalid product responds politely without mutating cart")
    void testMissingProduct() throws Exception {
        ChatRequest req = new ChatRequest();
        req.setMessage("Add a quantum flying carpet to my cart.");

        mockMvc.perform(post("/api/chat")
                        .header("Authorization", "Bearer " + customerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action.status", is("NOT_FOUND")))
                .andExpect(jsonPath("$.reply", containsString("couldn't find any product matching")));

        Cart cart = cartRepository.findByUser(testCustomer).orElse(null);
        if (cart != null) {
            assertThat(cart.getItems()).isEmpty();
        }
    }

    @Test
    @DisplayName("6. Out-of-stock product rejection")
    void testOutOfStockProduct() throws Exception {
        ChatRequest req = new ChatRequest();
        req.setMessage("Add the " + outOfStockProduct.getName() + " to my cart.");

        mockMvc.perform(post("/api/chat")
                        .header("Authorization", "Bearer " + customerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action.status", is("OUT_OF_STOCK")))
                .andExpect(jsonPath("$.reply", containsString("out of stock")));

        Cart cart = cartRepository.findByUser(testCustomer).orElse(null);
        if (cart != null) {
            assertThat(cart.getItems()).isEmpty();
        }
    }

    @Test
    @DisplayName("7. Guest user request requires authentication according to security rules")
    void testGuestUserRequiresAuth() throws Exception {
        ChatRequest req = new ChatRequest();
        req.setMessage("Add the stainless steel cookware set to my cart.");

        // Unauthenticated call without Bearer token
        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action.status", is("AUTH_REQUIRED")))
                .andExpect(jsonPath("$.requiresAuth", is(true)))
                .andExpect(jsonPath("$.reply", containsString("Please log in")));
    }

    @Test
    @DisplayName("8. 'Add this item and show me my cart' sets showCart flag")
    void testAddAndShowCart() throws Exception {
        ChatRequest req = new ChatRequest();
        req.setMessage("Add this item and show me my cart.");
        req.setProductId(fryingPanProduct.getId());

        mockMvc.perform(post("/api/chat")
                        .header("Authorization", "Bearer " + customerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action.status", is("SUCCESS")))
                .andExpect(jsonPath("$.action.showCart", is(true)))
                .andExpect(jsonPath("$.reply", containsString("Opening your cart now")));
    }

    @Test
    @DisplayName("9. Asking for existing product's link returns verified clickable link with real ID, price, and stock")
    void testClickableProductLinkForExistingProduct() throws Exception {
        ChatRequest req = new ChatRequest();
        req.setMessage("Can you provide the link for the Non-Stick Frying Pan?");

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productLinks", hasSize(1)))
                .andExpect(jsonPath("$.productLinks[0].id", is(fryingPanProduct.getId().intValue())))
                .andExpect(jsonPath("$.productLinks[0].name", is(fryingPanProduct.getName())))
                .andExpect(jsonPath("$.productLinks[0].url", is("/products/" + fryingPanProduct.getId())))
                .andExpect(jsonPath("$.productLinks[0].stockStatus", is("In stock")))
                .andExpect(jsonPath("$.reply", containsString("I found the Non-Stick Frying Pan")))
                .andExpect(jsonPath("$.reply", containsString("/products/" + fryingPanProduct.getId())));
    }

    @Test
    @DisplayName("10. Asking for link when multiple products match returns individual verified links for each")
    void testMultipleMatchingProductLinks() throws Exception {
        ChatRequest req = new ChatRequest();
        req.setMessage("Give me the link for the office chair.");

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productLinks", hasSize(greaterThanOrEqualTo(2))))
                .andExpect(jsonPath("$.productLinks[0].url", startsWith("/products/")))
                .andExpect(jsonPath("$.productLinks[1].url", startsWith("/products/")))
                .andExpect(jsonPath("$.reply", containsString("I found multiple matching products")));
    }

    @Test
    @DisplayName("11. Asking for unknown product link explains clearly without fabricating URLs")
    void testUnknownProductLinkDoesNotFabricate() throws Exception {
        ChatRequest req = new ChatRequest();
        req.setMessage("Can you provide the link for the Holographic Teleporter?");

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productLinks", hasSize(0)))
                .andExpect(jsonPath("$.reply", containsString("couldn't find any product matching")));
    }

    @Test
    @DisplayName("12. Idempotent action request does not duplicate cart count on immediate retry")
    void testActionDeduplication() throws Exception {
        String clientRequestId = "req-dedup-" + System.currentTimeMillis();

        ChatRequest req1 = new ChatRequest();
        req1.setMessage("Add the stainless steel cookware set to my cart.");
        req1.setRequestId(clientRequestId);

        mockMvc.perform(post("/api/chat")
                        .header("Authorization", "Bearer " + customerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action.status", is("SUCCESS")));

        // Immediate retry with same requestId
        mockMvc.perform(post("/api/chat")
                        .header("Authorization", "Bearer " + customerJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.action.status", is("SUCCESS")));

        // Quantity in cart must still be 1, not 2
        Cart cart = cartRepository.findByUser(testCustomer).orElseThrow();
        CartItem item = cart.getItems().stream()
                .filter(i -> i.getProduct().getId().equals(cookwareProduct.getId()))
                .findFirst()
                .orElseThrow();
        assertThat(item.getQuantity()).isEqualTo(1);
    }
}
