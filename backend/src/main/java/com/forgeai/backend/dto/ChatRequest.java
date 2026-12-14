package com.forgeai.backend.dto;

public class ChatRequest {
    private String message;
    private String conversationId;

    private Long productId;
    private String question;
    private String requestId;

    public ChatRequest() {
    }

    public ChatRequest(String message, String conversationId) {
        this.message = message;
        this.conversationId = conversationId;
    }

    public ChatRequest(String message, String conversationId, Long productId) {
        this.message = message;
        this.conversationId = conversationId;
        this.productId = productId;
    }

    public String getMessage() {
        if (message != null && !message.trim().isEmpty()) {
            return message;
        }
        return question;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public String getQuestion() {
        return question != null ? question : message;
    }

    public void setQuestion(String question) {
        this.question = question;
    }

    public String getConversationId() {
        return conversationId;
    }

    public void setConversationId(String conversationId) {
        this.conversationId = conversationId;
    }

    public Long getProductId() {
        return productId;
    }

    public void setProductId(Long productId) {
        this.productId = productId;
    }

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }
}
