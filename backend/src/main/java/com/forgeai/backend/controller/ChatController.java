package com.forgeai.backend.controller;

import com.forgeai.backend.dto.*;
import com.forgeai.backend.entity.Product;
import com.forgeai.backend.exception.*;
import com.forgeai.backend.repository.ProductRepository;
import com.forgeai.backend.service.ChatService;
import com.forgeai.backend.service.ProductQaService;
import com.forgeai.backend.service.ShoppingActionService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/chat")
public class ChatController {

    private final ChatService chatService;
    private final ProductQaService productQaService;
    private final ShoppingActionService shoppingActionService;
    private final ProductRepository productRepository;
    private final int maxMessageLength;

    @Autowired
    public ChatController(
            ChatService chatService,
            ProductQaService productQaService,
            @Autowired(required = false) ShoppingActionService shoppingActionService,
            @Autowired(required = false) ProductRepository productRepository,
            @Value("${ai.chat.max-message-length:1000}") int maxMessageLength) {
        this.chatService = chatService;
        this.productQaService = productQaService;
        this.shoppingActionService = shoppingActionService;
        this.productRepository = productRepository;
        this.maxMessageLength = maxMessageLength > 0 ? maxMessageLength : 1000;
    }

    public ChatController(ChatService chatService, int maxMessageLength) {
        this(chatService, null, null, null, maxMessageLength);
    }

    private Long getAuthenticatedUserId(HttpServletRequest request) {
        if (request == null) return null;
        Object attr = request.getAttribute("authenticatedUserId");
        if (attr instanceof Long) {
            return (Long) attr;
        }
        return null;
    }

    @PostMapping
    public ResponseEntity<?> chat(@RequestBody(required = false) ChatRequest request, HttpServletRequest httpRequest) {
        // Validate request body is provided
        if (request == null) {
            return ResponseEntity.badRequest().body(createErrorResponse("Invalid request body."));
        }

        // Validate message is non-empty
        if (request.getMessage() == null || request.getMessage().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(createErrorResponse("Message cannot be empty."));
        }

        String userMessage = request.getMessage().trim();

        // Validate message length does not exceed maximum
        if (userMessage.length() > maxMessageLength) {
            return ResponseEntity.badRequest().body(
                    createErrorResponse("Message exceeds maximum allowed length of " + maxMessageLength + " characters.")
            );
        }

        // Determine client key for rate limiting
        String clientIp = resolveClientIp(httpRequest);
        Long authenticatedUserId = getAuthenticatedUserId(httpRequest);

        // If product ID is provided:
        if (request.getProductId() != null) {
            // Check if this is an add-to-cart intent
            if (shoppingActionService != null && shoppingActionService.isAddToCartIntent(userMessage)) {
                try {
                    ChatResponse response = chatService.processChat(
                            userMessage, request.getConversationId(), clientIp, authenticatedUserId, request.getProductId(), request.getRequestId());
                    return ResponseEntity.ok(response);
                } catch (Exception e) {
                    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                            .body(createErrorResponse("An error occurred while processing your cart action: " + e.getMessage()));
                }
            }

            // Otherwise route to Product Q&A
            if (productQaService == null) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                        .body(createErrorResponse("Product Q&A service is not available."));
            }
            try {
                ProductQaResponse response = productQaService.answerProductQuestion(
                        request.getProductId(), userMessage, request.getConversationId(), clientIp);
                return ResponseEntity.ok(response);
            } catch (ProductNotFoundException e) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(createErrorResponse(e.getMessage()));
            } catch (IllegalArgumentException e) {
                return ResponseEntity.badRequest().body(createErrorResponse(e.getMessage()));
            } catch (AiConfigurationException e) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(createErrorResponse(e.getMessage()));
            } catch (ChatRateLimitException e) {
                return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(createErrorResponse(e.getMessage()));
            } catch (AiTimeoutException e) {
                return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT).body(createErrorResponse(e.getMessage()));
            } catch (AiUpstreamException e) {
                return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(createErrorResponse(e.getMessage()));
            } catch (Exception e) {
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                        .body(createErrorResponse("An error occurred while answering your product question."));
            }
        }

        try {
            ChatResponse response = chatService.processChat(
                    userMessage, request.getConversationId(), clientIp, authenticatedUserId, request.getProductId(), request.getRequestId());
            return ResponseEntity.ok(response);
        } catch (AiConfigurationException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(createErrorResponse(e.getMessage()));
        } catch (ChatRateLimitException e) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(createErrorResponse(e.getMessage()));
        } catch (AiTimeoutException e) {
            return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT).body(createErrorResponse(e.getMessage()));
        } catch (AiUpstreamException e) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(createErrorResponse(e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(createErrorResponse("An error occurred while processing your chat request."));
        }
    }

    @PostMapping("/product/{id}")
    public ResponseEntity<?> productChat(
            @PathVariable Long id,
            @RequestBody(required = false) ProductQaRequest request,
            HttpServletRequest httpRequest) {
        if (request == null) {
            return ResponseEntity.badRequest().body(createErrorResponse("Invalid request body."));
        }

        String question = request.resolveQuestion();
        if (question == null || question.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(createErrorResponse("Question cannot be empty."));
        }

        if (question.length() > maxMessageLength) {
            return ResponseEntity.badRequest().body(
                    createErrorResponse("Question exceeds maximum allowed length of " + maxMessageLength + " characters.")
            );
        }

        String clientIp = resolveClientIp(httpRequest);
        Long authenticatedUserId = getAuthenticatedUserId(httpRequest);

        // Check if question is an add to cart intent
        if (shoppingActionService != null && shoppingActionService.isAddToCartIntent(question)) {
            try {
                ChatResponse response = chatService.processChat(
                        question, request.getConversationId(), clientIp, authenticatedUserId, id, null);
                return ResponseEntity.ok(response);
            } catch (Exception e) {
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                        .body(createErrorResponse("An error occurred while processing your cart action: " + e.getMessage()));
            }
        }

        if (productQaService == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(createErrorResponse("Product Q&A service is not available."));
        }

        try {
            ProductQaResponse response = productQaService.answerProductQuestion(
                    id, question, request.getConversationId(), clientIp);
            return ResponseEntity.ok(response);
        } catch (ProductNotFoundException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(createErrorResponse(e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(createErrorResponse(e.getMessage()));
        } catch (AiConfigurationException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(createErrorResponse(e.getMessage()));
        } catch (ChatRateLimitException e) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(createErrorResponse(e.getMessage()));
        } catch (AiTimeoutException e) {
            return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT).body(createErrorResponse(e.getMessage()));
        } catch (AiUpstreamException e) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(createErrorResponse(e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(createErrorResponse("An error occurred while answering your product question."));
        }
    }

    @PostMapping("/action")
    public ResponseEntity<?> executeAction(@RequestBody(required = false) ShoppingActionRequest actionReq, HttpServletRequest httpRequest) {
        if (actionReq == null || actionReq.getProductId() == null) {
            return ResponseEntity.badRequest().body(createErrorResponse("Product ID is required."));
        }
        if (shoppingActionService == null || productRepository == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(createErrorResponse("Shopping action service is unavailable."));
        }

        Long userId = getAuthenticatedUserId(httpRequest);
        Product product = productRepository.findById(actionReq.getProductId()).orElse(null);
        if (product == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(createErrorResponse("Product not found."));
        }

        int quantity = (actionReq.getQuantity() != null && actionReq.getQuantity() > 0) ? actionReq.getQuantity() : 1;
        boolean showCart = Boolean.TRUE.equals(actionReq.getShowCart());

        ShoppingActionDto result = shoppingActionService.executeAddToCart(
                userId, product, quantity, showCart, actionReq.getRequestId(), actionReq.getConversationId());

        return ResponseEntity.ok(result);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> handleUnreadableBody(HttpMessageNotReadableException ex) {
        return ResponseEntity.badRequest().body(createErrorResponse("Invalid request body."));
    }

    private String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String xfHeader = request.getHeader("X-Forwarded-For");
        if (xfHeader != null && !xfHeader.isEmpty()) {
            return xfHeader.split(",")[0].trim();
        }
        return request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
    }

    private Map<String, String> createErrorResponse(String message) {
        Map<String, String> errorMap = new HashMap<>();
        errorMap.put("error", message);
        return errorMap;
    }
}
