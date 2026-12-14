package com.forgeai.backend.service.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Deterministic text-based knowledge retriever using normalized tokens,
 * weighted field scoring (title, brand/category, content), exact phrase matching,
 * and relevance thresholding.
 * 
 * Provides a clean, explainable, sub-millisecond retrieval foundation without
 * external vector DB dependencies.
 */
@Service
public class DeterministicKnowledgeRetriever implements KnowledgeRetriever {

    private static final Logger log = LoggerFactory.getLogger(DeterministicKnowledgeRetriever.class);

    private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^a-zA-Z0-9\\s]");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");

    private static final Set<String> STOP_WORDS = Set.of(
            "a", "about", "above", "after", "again", "against", "all", "am", "an", "and", "any", "are",
            "as", "at", "be", "because", "been", "before", "being", "below", "between", "both", "but",
            "by", "can", "could", "did", "do", "does", "doing", "down", "during", "each", "few", "for",
            "from", "further", "had", "has", "have", "having", "he", "her", "here", "hers", "herself",
            "him", "himself", "his", "how", "i", "if", "in", "into", "is", "it", "its", "itself", "just",
            "me", "more", "most", "my", "myself", "no", "nor", "not", "now", "of", "off", "on", "once",
            "only", "or", "other", "our", "ours", "ourselves", "out", "over", "own", "same", "she",
            "should", "so", "some", "such", "than", "that", "the", "their", "theirs", "them", "themselves",
            "then", "there", "these", "they", "this", "those", "through", "to", "too", "under", "until",
            "up", "very", "was", "we", "were", "what", "when", "where", "which", "while", "who", "whom",
            "why", "with", "would", "you", "your", "yours", "yourself", "yourselves", "tell", "much", "cost", "price", "show"
    );

    private final PlatformKnowledgeProvider platformKnowledgeProvider;
    private final int defaultMaxSnippets;
    private final double minScoreThreshold;

    @Autowired
    public DeterministicKnowledgeRetriever(
            PlatformKnowledgeProvider platformKnowledgeProvider,
            @Value("${ai.rag.max-snippets:4}") int defaultMaxSnippets,
            @Value("${ai.rag.min-score-threshold:0.20}") double minScoreThreshold) {
        this.platformKnowledgeProvider = platformKnowledgeProvider;
        this.defaultMaxSnippets = defaultMaxSnippets > 0 ? defaultMaxSnippets : 4;
        this.minScoreThreshold = minScoreThreshold >= 0.0 ? minScoreThreshold : 0.20;
    }

    @Override
    public List<KnowledgeItem> retrieve(String query) {
        return retrieve(query, this.defaultMaxSnippets);
    }

    @Override
    public List<KnowledgeItem> retrieve(String query, int maxResults) {
        if (query == null || query.trim().isEmpty() || maxResults <= 0) {
            return Collections.emptyList();
        }

        String normalizedQuery = normalizeText(query);
        List<String> queryTokens = extractMeaningfulTokens(normalizedQuery);

        if (queryTokens.isEmpty() && normalizedQuery.length() < 3) {
            return Collections.emptyList();
        }

        List<KnowledgeItem> allItems = platformKnowledgeProvider.getAllKnowledgeItems();
        if (allItems.isEmpty()) {
            return Collections.emptyList();
        }

        List<ScoredItem> scoredItems = new ArrayList<>();

        for (KnowledgeItem item : allItems) {
            double score = computeRelevanceScore(item, normalizedQuery, queryTokens);
            if (score >= minScoreThreshold) {
                // Clone item and attach computed score
                KnowledgeItem resultItem = new KnowledgeItem(
                        item.getId(),
                        item.getTitle(),
                        item.getSourceType(),
                        item.getContent(),
                        item.getMetadata()
                );
                resultItem.setScore(score);
                scoredItems.add(new ScoredItem(resultItem, score));
            }
        }

        // Sort by score descending and return bounded top-K
        return scoredItems.stream()
                .sorted(Comparator.comparingDouble((ScoredItem si) -> si.score).reversed())
                .limit(maxResults)
                .map(si -> si.item)
                .collect(Collectors.toList());
    }

    /**
     * Computes the relevance score of a knowledge item against the query.
     */
    public double computeRelevanceScore(KnowledgeItem item, String normalizedQuery, List<String> queryTokens) {
        String titleNormalized = normalizeText(item.getTitle());
        String contentNormalized = normalizeText(item.getContent());
        String keywordsNormalized = normalizeText(extractItemKeywords(item));

        double score = 0.0;

        // 1. Exact phrase matching boost
        if (!normalizedQuery.isEmpty() && normalizedQuery.length() >= 4) {
            if (titleNormalized.contains(normalizedQuery)) {
                score += 2.5;
            } else if (keywordsNormalized.contains(normalizedQuery)) {
                score += 2.0;
            } else if (contentNormalized.contains(normalizedQuery)) {
                score += 1.2;
            }
        }

        // 2. Token overlap and weighted term matching
        if (!queryTokens.isEmpty()) {
            double tokenMatchAccumulator = 0.0;
            int matchedTokensCount = 0;

            for (String token : queryTokens) {
                boolean matched = false;

                // Match in Title (3.0x weight)
                if (titleNormalized.contains(token)) {
                    tokenMatchAccumulator += 3.0;
                    matched = true;
                }

                // Match in Category / Brand / Keywords (2.0x weight)
                if (keywordsNormalized.contains(token)) {
                    tokenMatchAccumulator += 2.0;
                    matched = true;
                }

                // Match in Content (1.0x weight)
                if (contentNormalized.contains(token)) {
                    tokenMatchAccumulator += 1.0;
                    matched = true;
                }

                if (matched) {
                    matchedTokensCount++;
                }
            }

            // Normalization by total query tokens
            double coverageRatio = (double) matchedTokensCount / queryTokens.size();
            double normalizedTokenScore = (tokenMatchAccumulator / (queryTokens.size() * 3.0)) * (0.5 + 0.5 * coverageRatio);
            score += normalizedTokenScore;
        }

        return Math.round(score * 100.0) / 100.0;
    }

    private String extractItemKeywords(KnowledgeItem item) {
        StringBuilder sb = new StringBuilder();
        Map<String, Object> meta = item.getMetadata();
        if (meta != null) {
            if (meta.containsKey("category")) {
                sb.append(meta.get("category")).append(" ");
            }
            if (meta.containsKey("brand")) {
                sb.append(meta.get("brand")).append(" ");
            }
            if (meta.containsKey("keywords")) {
                sb.append(meta.get("keywords")).append(" ");
            }
            if (meta.containsKey("sku")) {
                sb.append(meta.get("sku")).append(" ");
            }
        }
        return sb.toString();
    }

    public static String normalizeText(String input) {
        if (input == null) {
            return "";
        }
        String clean = NON_ALPHANUMERIC.matcher(input.toLowerCase()).replaceAll(" ");
        return MULTI_SPACE.matcher(clean).replaceAll(" ").trim();
    }

    public static List<String> extractMeaningfulTokens(String normalizedText) {
        if (normalizedText == null || normalizedText.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String[] parts = normalizedText.split("\\s+");
        List<String> tokens = new ArrayList<>();
        for (String part : parts) {
            if (part.length() > 1 && !STOP_WORDS.contains(part)) {
                tokens.add(part);
            }
        }
        return tokens;
    }

    private static class ScoredItem {
        final KnowledgeItem item;
        final double score;

        ScoredItem(KnowledgeItem item, double score) {
            this.item = item;
            this.score = score;
        }
    }
}
