package com.forgeai.backend.dto;

import java.util.ArrayList;
import java.util.List;

public class ProductQaResponse {
    private Long productId;
    private String productName;
    private String answer;
    private String reply; // Alias for answer to support generic chat consumers
    private String conversationId;
    private List<String> sources = new ArrayList<>();

    public ProductQaResponse() {
    }

    public ProductQaResponse(Long productId, String productName, String answer, String conversationId, List<String> sources) {
        this.productId = productId;
        this.productName = productName;
        this.answer = answer;
        this.reply = answer;
        this.conversationId = conversationId;
        this.sources = sources != null ? sources : new ArrayList<>();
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

    public String getAnswer() {
        return answer;
    }

    public void setAnswer(String answer) {
        this.answer = answer;
        this.reply = answer;
    }

    public String getReply() {
        return reply != null ? reply : answer;
    }

    public void setReply(String reply) {
        this.reply = reply;
        if (this.answer == null) {
            this.answer = reply;
        }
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
}
