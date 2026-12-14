package com.forgeai.backend.service.rag;

import java.util.List;

/**
 * Interface providing platform knowledge documents (products, store policies).
 * Enables clean decoupling, easy testing without reflection or class instrumentation,
 * and future extensibility.
 */
public interface PlatformKnowledgeProvider {

    /**
     * Get all currently indexed platform knowledge items.
     */
    List<KnowledgeItem> getAllKnowledgeItems();

    /**
     * Invalidate and rebuild the platform knowledge index.
     */
    void refreshIndex();
}
