package com.forgeai.backend.dto;

import java.util.ArrayList;
import java.util.List;

public class ChatResponse {
    private String reply;
    private String conversationId;
    private List<String> sources = new ArrayList<>();
    private ShoppingActionDto action;
    private Integer cartCount;
    private Boolean cartUpdated;
    private Boolean requiresAuth;
    private List<ProductSummaryDto> suggestedProducts;
    private List<ProductSummaryDto> productLinks = new ArrayList<>();

    public ChatResponse() {
    }

    public ChatResponse(String reply, String conversationId) {
        this.reply = reply;
        this.conversationId = conversationId;
        this.sources = new ArrayList<>();
    }

    public ChatResponse(String reply, String conversationId, List<String> sources) {
        this.reply = reply;
        this.conversationId = conversationId;
        this.sources = sources != null ? sources : new ArrayList<>();
    }

    public ChatResponse(String reply, String conversationId, List<String> sources, ShoppingActionDto action) {
        this.reply = reply;
        this.conversationId = conversationId;
        this.sources = sources != null ? sources : new ArrayList<>();
        this.action = action;
        if (action != null) {
            this.cartCount = action.getCartCount();
            this.cartUpdated = (action.getStatus() == ShoppingActionDto.ActionStatus.SUCCESS);
            this.requiresAuth = (action.getStatus() == ShoppingActionDto.ActionStatus.AUTH_REQUIRED);
            this.suggestedProducts = action.getSuggestedProducts();
        }
    }

    public String getReply() {
        return reply;
    }

    public void setReply(String reply) {
        this.reply = reply;
    }

    public String getConversationId() {
        return conversationId;
    }

    public void setConversationId(String conversationId) {
        this.conversationId = conversationId;
    }

    public List<String> getSources() {
        return sources;
    }

    public void setSources(List<String> sources) {
        this.sources = sources != null ? sources : new ArrayList<>();
    }

    public ShoppingActionDto getAction() {
        return action;
    }

    public void setAction(ShoppingActionDto action) {
        this.action = action;
        if (action != null) {
            if (this.cartCount == null) {
                this.cartCount = action.getCartCount();
            }
            if (this.cartUpdated == null) {
                this.cartUpdated = (action.getStatus() == ShoppingActionDto.ActionStatus.SUCCESS);
            }
            if (this.requiresAuth == null) {
                this.requiresAuth = (action.getStatus() == ShoppingActionDto.ActionStatus.AUTH_REQUIRED);
            }
            if (this.suggestedProducts == null && action.getSuggestedProducts() != null) {
                this.suggestedProducts = action.getSuggestedProducts();
            }
        }
    }

    public Integer getCartCount() {
        return cartCount;
    }

    public void setCartCount(Integer cartCount) {
        this.cartCount = cartCount;
    }

    public Boolean getCartUpdated() {
        return cartUpdated;
    }

    public void setCartUpdated(Boolean cartUpdated) {
        this.cartUpdated = cartUpdated;
    }

    public Boolean getRequiresAuth() {
        return requiresAuth;
    }

    public void setRequiresAuth(Boolean requiresAuth) {
        this.requiresAuth = requiresAuth;
    }

    public List<ProductSummaryDto> getSuggestedProducts() {
        return suggestedProducts;
    }

    public void setSuggestedProducts(List<ProductSummaryDto> suggestedProducts) {
        this.suggestedProducts = suggestedProducts;
    }

    public List<ProductSummaryDto> getProductLinks() {
        return productLinks;
    }

    public void setProductLinks(List<ProductSummaryDto> productLinks) {
        this.productLinks = productLinks != null ? productLinks : new ArrayList<>();
    }
}
