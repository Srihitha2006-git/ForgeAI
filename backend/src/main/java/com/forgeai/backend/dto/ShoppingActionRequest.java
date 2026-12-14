package com.forgeai.backend.dto;

public class ShoppingActionRequest {
    private Long productId;
    private Integer quantity = 1;
    private String conversationId;
    private String requestId;
    private Boolean showCart = false;

    public ShoppingActionRequest() {
    }

    public ShoppingActionRequest(Long productId, Integer quantity) {
        this.productId = productId;
        this.quantity = quantity;
    }

    public Long getProductId() {
        return productId;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public String getConversationId() {
        return conversationId;
    }

    public void setConversationId(String conversationId) {
        this.conversationId = conversationId;
    }

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public Boolean getShowCart() {
        return showCart;
    }

    public void setShowCart(Boolean showCart) {
        this.showCart = showCart;
    }
}
