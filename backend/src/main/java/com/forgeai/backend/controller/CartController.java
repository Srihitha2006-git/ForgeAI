package com.forgeai.backend.controller;

import com.forgeai.backend.dto.*;
import com.forgeai.backend.exception.ProductNotFoundException;
import com.forgeai.backend.service.CartService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/cart")
public class CartController {

    private final CartService cartService;

    @Autowired
    public CartController(CartService cartService) {
        this.cartService = cartService;
    }

    private Long getAuthenticatedUserId(HttpServletRequest request) {
        Object attr = request.getAttribute("authenticatedUserId");
        if (attr instanceof Long) {
            return (Long) attr;
        }
        return null;
    }

    private Map<String, String> createErrorResponse(String message) {
        Map<String, String> errorMap = new HashMap<>();
        errorMap.put("error", message);
        return errorMap;
    }

    @GetMapping
    public ResponseEntity<?> getCart(HttpServletRequest request) {
        Long userId = getAuthenticatedUserId(request);
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(createErrorResponse("Unauthorized: User not authenticated."));
        }

        try {
            return ResponseEntity.ok(cartService.getCartForUser(userId));
        } catch (IllegalArgumentException e) {
            if ("User not found.".equals(e.getMessage())) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(createErrorResponse("User not found."));
            }
            return ResponseEntity.badRequest().body(createErrorResponse(e.getMessage()));
        }
    }

    @PostMapping("/items")
    public ResponseEntity<?> addItemToCart(@RequestBody AddToCartRequest req, HttpServletRequest request) {
        Long userId = getAuthenticatedUserId(request);
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(createErrorResponse("Unauthorized: User not authenticated."));
        }

        if (req == null || req.getProductId() == null) {
            return ResponseEntity.badRequest().body(createErrorResponse("Product ID is required."));
        }

        if (req.getQuantity() == null || req.getQuantity() < 1) {
            return ResponseEntity.badRequest().body(createErrorResponse("Quantity must be at least 1."));
        }

        try {
            return ResponseEntity.ok(cartService.addProductToCart(userId, req.getProductId(), req.getQuantity()));
        } catch (ProductNotFoundException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(createErrorResponse("Product not found."));
        } catch (IllegalArgumentException e) {
            if ("User not found.".equals(e.getMessage())) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(createErrorResponse("User not found."));
            }
            return ResponseEntity.badRequest().body(createErrorResponse(e.getMessage()));
        }
    }

    @PutMapping("/items/{itemId}")
    public ResponseEntity<?> updateCartItem(@PathVariable Long itemId, @RequestBody UpdateCartItemRequest req, HttpServletRequest request) {
        Long userId = getAuthenticatedUserId(request);
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(createErrorResponse("Unauthorized: User not authenticated."));
        }

        if (req == null || req.getQuantity() == null || req.getQuantity() < 1) {
            return ResponseEntity.badRequest().body(createErrorResponse("Quantity must be at least 1."));
        }

        try {
            return ResponseEntity.ok(cartService.updateCartItem(userId, itemId, req.getQuantity()));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(createErrorResponse(e.getMessage()));
        } catch (IllegalArgumentException e) {
            if ("Cart item not found.".equals(e.getMessage())) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(createErrorResponse("Cart item not found."));
            }
            return ResponseEntity.badRequest().body(createErrorResponse(e.getMessage()));
        }
    }

    @DeleteMapping("/items/{itemId}")
    public ResponseEntity<?> removeCartItem(@PathVariable Long itemId, HttpServletRequest request) {
        Long userId = getAuthenticatedUserId(request);
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(createErrorResponse("Unauthorized: User not authenticated."));
        }

        try {
            return ResponseEntity.ok(cartService.removeCartItem(userId, itemId));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(createErrorResponse(e.getMessage()));
        } catch (IllegalArgumentException e) {
            if ("Cart item not found.".equals(e.getMessage())) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(createErrorResponse("Cart item not found."));
            }
            return ResponseEntity.badRequest().body(createErrorResponse(e.getMessage()));
        }
    }

    @DeleteMapping
    public ResponseEntity<?> clearCart(HttpServletRequest request) {
        Long userId = getAuthenticatedUserId(request);
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(createErrorResponse("Unauthorized: User not authenticated."));
        }

        try {
            return ResponseEntity.ok(cartService.clearCart(userId));
        } catch (IllegalArgumentException e) {
            if ("User not found.".equals(e.getMessage())) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(createErrorResponse("User not found."));
            }
            return ResponseEntity.badRequest().body(createErrorResponse(e.getMessage()));
        }
    }
}
