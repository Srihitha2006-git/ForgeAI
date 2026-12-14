package com.forgeai.backend.service.rag;

import java.util.List;

/**
 * Interface defining the contract for retrieving relevant platform knowledge items
 * based on a user query.
 * 
 * This clean abstraction allows switching from deterministic keyword/term retrieval
 * to vector embeddings retrieval in future enhancements without breaking the chat pipeline.
 */
public interface KnowledgeRetriever {

    /**
     * Retrieve up to maxResults knowledge items relevant to the specified query.
     *
     * @param query      The natural language user query.
     * @param maxResults Maximum number of knowledge items to return.
     * @return List of relevant KnowledgeItems ranked by relevance score.
     */
    List<KnowledgeItem> retrieve(String query, int maxResults);

    /**
     * Retrieve knowledge items using default configured retrieval limits.
     *
     * @param query The natural language user query.
     * @return List of relevant KnowledgeItems ranked by relevance score.
     */
    List<KnowledgeItem> retrieve(String query);
}
