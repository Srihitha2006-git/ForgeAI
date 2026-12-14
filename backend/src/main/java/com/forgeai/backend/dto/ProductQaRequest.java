package com.forgeai.backend.dto;

public class ProductQaRequest {
    private Long productId;
    private String question;
    private String message;
    private String conversationId;

    public ProductQaRequest() {
    }

    public ProductQaRequest(String question) {
        this.question = question;
    }

    public ProductQaRequest(String question, String conversationId) {
        this.question = question;
        this.conversationId = conversationId;
    }

    public ProductQaRequest(Long productId, String question, String conversationId) {
        this.productId = productId;
        this.question = question;
        this.conversationId = conversationId;
    }

    public Long getProductId() {
        return productId;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
    }

    public String getQuestion() {
        return question;
    }

    public void setQuestion(String question) {
        this.question = question;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    /**
     * Resolves user query from either 'question' or 'message' field.
     */
    public String resolveQuestion() {
        if (question != null && !question.trim().isEmpty()) {
            return question.trim();
        }
        if (message != null && !message.trim().isEmpty()) {
            return message.trim();
        }
        return null;
    }

    public String getConversationId() {
        return conversationId;
    }

    public void setConversationId(String conversationId) {
        this.conversationId = conversationId;
    }
}
