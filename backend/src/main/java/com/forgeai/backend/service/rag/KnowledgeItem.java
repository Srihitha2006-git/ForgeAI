package com.forgeai.backend.service.rag;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Represents a discrete piece of verified platform knowledge retrieved from
 * ForgeAI's database (products, inventory) or official store policies.
 */
public class KnowledgeItem {

    public enum SourceType {
        PRODUCT,
        STORE_POLICY
    }

    private String id;
    private String title;
    private SourceType sourceType;
    private String content;
    private double score;
    private Map<String, Object> metadata;

    public KnowledgeItem() {
        this.metadata = new HashMap<>();
    }

    public KnowledgeItem(String id, String title, SourceType sourceType, String content, Map<String, Object> metadata) {
        this.id = id;
        this.title = title;
        this.sourceType = sourceType;
        this.content = content;
        this.metadata = metadata != null ? new HashMap<>(metadata) : new HashMap<>();
        this.score = 0.0;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public SourceType getSourceType() {
        return sourceType;
    }

    public void setSourceType(SourceType sourceType) {
        this.sourceType = sourceType;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public double getScore() {
        return score;
    }

    public void setScore(double score) {
        this.score = score;
    }

    public Map<String, Object> getMetadata() {
        return metadata != null ? Collections.unmodifiableMap(metadata) : Collections.emptyMap();
    }

    public void setMetadata(Map<String, Object> metadata) {
        this.metadata = metadata != null ? new HashMap<>(metadata) : new HashMap<>();
    }

    public void addMetadata(String key, Object value) {
        if (this.metadata == null) {
            this.metadata = new HashMap<>();
        }
        this.metadata.put(key, value);
    }
}
