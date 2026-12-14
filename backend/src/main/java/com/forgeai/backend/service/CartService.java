package com.forgeai.backend.service;

import com.forgeai.backend.dto.CartItemResponse;
import com.forgeai.backend.dto.CartResponse;
import com.forgeai.backend.entity.Cart;
import com.forgeai.backend.entity.CartItem;
import com.forgeai.backend.entity.Product;
import com.forgeai.backend.entity.User;
import com.forgeai.backend.exception.ProductNotFoundException;
import com.forgeai.backend.repository.CartItemRepository;
import com.forgeai.backend.repository.CartRepository;
import com.forgeai.backend.repository.ProductRepository;
import com.forgeai.backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Service
public class CartService {

    private final UserRepository userRepository;
    private final ProductRepository productRepository;
    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;

    @Autowired
    public CartService(UserRepository userRepository,
                       ProductRepository productRepository,
                       CartRepository cartRepository,
                       CartItemRepository cartItemRepository) {
        this.userRepository = userRepository;
        this.productRepository = productRepository;
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
    }

    public Cart getOrCreateCartForUser(User user) {
        return cartRepository.findByUser(user)
                .orElseGet(() -> cartRepository.save(new Cart(user)));
    }

    public CartResponse convertToCartResponse(Cart cart) {
        List<CartItemResponse> itemResponses = cart.getItems().stream().map(item -> {
            BigDecimal price = item.getProduct().getPrice();
            BigDecimal subtotal = price.multiply(BigDecimal.valueOf(item.getQuantity()));
            return new CartItemResponse(
                item.getId(),
                item.getProduct(),
                item.getQuantity(),
                subtotal
            );
        }).toList();

        BigDecimal subtotal = itemResponses.stream()
            .map(CartItemResponse::getSubtotal)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        return new CartResponse(
            cart.getId(),
            itemResponses,
            subtotal,
            subtotal // Total = Subtotal
        );
    }

    @Transactional(readOnly = true)
    public CartResponse getCartForUser(Long userId) {
        if (userId == null) {
            throw new IllegalArgumentException("User ID is required.");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found."));
        Cart cart = getOrCreateCartForUser(user);
        return convertToCartResponse(cart);
    }

    @Transactional
    public CartResponse addProductToCart(Long userId, Long productId, Integer quantity) {
        if (userId == null) {
            throw new IllegalArgumentException("User ID is required.");
        }
        if (productId == null) {
            throw new IllegalArgumentException("Product ID is required.");
        }
        if (quantity == null || quantity < 1) {
            throw new IllegalArgumentException("Quantity must be at least 1.");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found."));

        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ProductNotFoundException("Product not found with id: " + productId));

        if (product.getActive() == null || !product.getActive()) {
            throw new IllegalArgumentException("Product is inactive.");
        }

        if (product.getStockQuantity() == null || product.getStockQuantity() <= 0) {
            throw new IllegalArgumentException("Product is out of stock.");
        }

        Cart cart = getOrCreateCartForUser(user);

        Optional<CartItem> optionalCartItem = cartItemRepository.findByCartIdAndProductId(cart.getId(), product.getId());

        int currentQuantityInCart = optionalCartItem.map(CartItem::getQuantity).orElse(0);
        int targetQuantity = currentQuantityInCart + quantity;

        if (targetQuantity > product.getStockQuantity()) {
            throw new IllegalArgumentException("Requested quantity exceeds available stock.");
        }

        CartItem cartItem;
        if (optionalCartItem.isPresent()) {
            cartItem = optionalCartItem.get();
            cartItem.setQuantity(targetQuantity);
        } else {
            cartItem = new CartItem(cart, product, targetQuantity);
            cart.getItems().add(cartItem);
        }

        cartItemRepository.save(cartItem);
        cartRepository.save(cart);

        return convertToCartResponse(cart);
    }

    @Transactional
    public CartResponse updateCartItem(Long userId, Long itemId, Integer quantity) {
        if (userId == null) {
            throw new IllegalArgumentException("User ID is required.");
        }
        if (quantity == null || quantity < 1) {
            throw new IllegalArgumentException("Quantity must be at least 1.");
        }

        CartItem cartItem = cartItemRepository.findById(itemId)
                .orElseThrow(() -> new IllegalArgumentException("Cart item not found."));

        Cart cart = cartItem.getCart();
        if (!cart.getUser().getId().equals(userId)) {
            throw new SecurityException("Unauthorized access.");
        }

        Product product = cartItem.getProduct();
        if (quantity > product.getStockQuantity()) {
            throw new IllegalArgumentException("Requested quantity exceeds available stock.");
        }

        cartItem.setQuantity(quantity);
        cartItemRepository.save(cartItem);

        Cart updatedCart = cartRepository.findById(cart.getId()).orElse(cart);
        return convertToCartResponse(updatedCart);
    }

    @Transactional
    public CartResponse removeCartItem(Long userId, Long itemId) {
        if (userId == null) {
            throw new IllegalArgumentException("User ID is required.");
        }

        CartItem cartItem = cartItemRepository.findById(itemId)
                .orElseThrow(() -> new IllegalArgumentException("Cart item not found."));

        Cart cart = cartItem.getCart();
        if (!cart.getUser().getId().equals(userId)) {
            throw new SecurityException("Unauthorized access.");
        }

        cart.getItems().remove(cartItem);
        cartItemRepository.delete(cartItem);
        cartRepository.save(cart);

        return convertToCartResponse(cart);
    }

    @Transactional
    public CartResponse clearCart(Long userId) {
        if (userId == null) {
            throw new IllegalArgumentException("User ID is required.");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found."));

        Cart cart = getOrCreateCartForUser(user);
        cart.getItems().clear();
        cartRepository.save(cart);

        return convertToCartResponse(cart);
    }

    @Transactional(readOnly = true)
    public int getCartItemCount(Long userId) {
        if (userId == null) {
            return 0;
        }
        return userRepository.findById(userId)
                .flatMap(cartRepository::findByUser)
                .map(cart -> cart.getItems().stream().mapToInt(CartItem::getQuantity).sum())
                .orElse(0);
    }
}
