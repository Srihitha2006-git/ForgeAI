package com.forgeai.backend.dto;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public class ShoppingActionDto {

    public enum ActionType {
        ADD_TO_CART,
        VIEW_CART,
        UNKNOWN
    }

    public enum ActionStatus {
        SUCCESS,
        AMBIGUOUS,
        OUT_OF_STOCK,
        INSUFFICIENT_STOCK,
        NOT_FOUND,
        AUTH_REQUIRED,
        ERROR
    }

    private ActionType actionType;
    private ActionStatus status;
    private Long productId;
    private String productName;
    private Integer quantity;
    private BigDecimal price;
    private Integer cartCount;
    private Boolean showCart;
    private String message;
    private List<ProductSummaryDto> suggestedProducts = new ArrayList<>();

    public ShoppingActionDto() {
    }

    public ShoppingActionDto(ActionType actionType, ActionStatus status, String message) {
        this.actionType = actionType;
        this.status = status;
        this.message = message;
    }

    public ActionType getActionType() {
        return actionType;
    }

    public void setActionType(ActionType actionType) {
        this.actionType = actionType;
    }

    public ActionStatus getStatus() {
        return status;
    }

    public void setStatus(ActionStatus status) {
        this.status = status;
    }

    public Long getProductId() {
        return productId;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
    }

    public String getProductName() {
        return productName;
    }

    public void setProductName(String productName) {
        this.productName = productName;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public Integer getCartCount() {
        return cartCount;
    }

    public void setCartCount(Integer cartCount) {
        this.cartCount = cartCount;
    }

    public Boolean getShowCart() {
        return showCart;
    }

    public void setShowCart(Boolean showCart) {
        this.showCart = showCart;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public List<ProductSummaryDto> getSuggestedProducts() {
        return suggestedProducts;
    }

    public void setSuggestedProducts(List<ProductSummaryDto> suggestedProducts) {
        this.suggestedProducts = suggestedProducts != null ? suggestedProducts : new ArrayList<>();
    }
}
