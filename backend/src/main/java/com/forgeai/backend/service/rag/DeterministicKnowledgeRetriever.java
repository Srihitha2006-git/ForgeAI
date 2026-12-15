package com.forgeai.backend.service.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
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

    private static final Set<String> HIGHEST_PRICE_TERMS = Set.of(
            "costly", "costliest", "expensive", "priciest", "highest", "maximum", "max", "top"
    );

    private static final Set<String> LOWEST_PRICE_TERMS = Set.of(
            "cheap", "cheapest", "lowest", "minimum", "min", "inexpensive", "budget", "affordable"
    );

    private static final Set<String> CATALOG_OVERVIEW_TERMS = Set.of(
            "product", "products", "catalog", "catalogue", "item", "items", "sell", "selling", "category", "categories", "inventory", "available"
    );

    private static final Set<String> GENERIC_PLATFORM_WORDS = Set.of(
            "product", "products", "item", "items", "platform", "store", "shop", "marketplace", "forgeai",
            "costly", "costliest", "expensive", "priciest", "highest", "maximum", "max", "top",
            "cheap", "cheapest", "lowest", "minimum", "min", "inexpensive", "budget", "affordable",
            "least", "best", "all", "list", "catalog", "catalogue", "available", "find", "give",
            "looking", "want", "need", "please", "one", "ones", "any"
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

        // 1. Detect price-ranking queries (e.g., "costly product", "most expensive", "cheapest item")
        boolean asksHighestPrice = containsAnyWord(normalizedQuery, HIGHEST_PRICE_TERMS)
                || normalizedQuery.contains("most expensive")
                || normalizedQuery.contains("highest price")
                || normalizedQuery.contains("highest cost");
        boolean asksLowestPrice = containsAnyWord(normalizedQuery, LOWEST_PRICE_TERMS)
                || normalizedQuery.contains("least expensive")
                || normalizedQuery.contains("lowest price")
                || normalizedQuery.contains("lowest cost");

        if (asksHighestPrice ^ asksLowestPrice) {
            List<KnowledgeItem> rankedByPrice = retrieveRankedByPrice(allItems, normalizedQuery, queryTokens, asksHighestPrice, maxResults);
            if (!rankedByPrice.isEmpty()) {
                return rankedByPrice;
            }
        }

        List<ScoredItem> scoredItems = new ArrayList<>();

        for (KnowledgeItem item : allItems) {
            double score = computeRelevanceScore(item, normalizedQuery, queryTokens);
            if (score >= minScoreThreshold) {
                // Clone item and attach computed score
                KnowledgeItem resultItem = cloneWithScore(item, score);
                scoredItems.add(new ScoredItem(resultItem, score));
            }
        }

        // Sort by score descending and return bounded top-K
        List<KnowledgeItem> matched = scoredItems.stream()
                .sorted(Comparator.comparingDouble((ScoredItem si) -> si.score).reversed())
                .limit(maxResults)
                .map(si -> si.item)
                .collect(Collectors.toList());

        // 2. Fallback for general catalog-browsing queries that didn't match a specific product name
        if (matched.isEmpty() && containsAnyWord(normalizedQuery, CATALOG_OVERVIEW_TERMS)) {
            return buildCatalogOverviewResults(allItems, maxResults);
        }

        return matched;
    }

    private List<KnowledgeItem> retrieveRankedByPrice(
            List<KnowledgeItem> allItems,
            String normalizedQuery,
            List<String> queryTokens,
            boolean descending,
            int maxResults) {
        List<KnowledgeItem> activeProducts = allItems.stream()
                .filter(item -> item.getSourceType() == KnowledgeItem.SourceType.PRODUCT)
                .filter(item -> !Boolean.FALSE.equals(item.getMetadata().get("active")))
                .filter(item -> extractPrice(item) != null)
                .collect(Collectors.toList());

        if (activeProducts.isEmpty()) {
            return Collections.emptyList();
        }

        // If user also specified a category/filter term (e.g. "most expensive chair"), narrow down when matches exist
        List<String> filterTokens = queryTokens.stream()
                .filter(t -> !GENERIC_PLATFORM_WORDS.contains(t))
                .collect(Collectors.toList());

        List<KnowledgeItem> candidates = activeProducts;
        if (!filterTokens.isEmpty()) {
            List<KnowledgeItem> filtered = activeProducts.stream()
                    .filter(item -> computeRelevanceScore(item, normalizedQuery, filterTokens) > 0.0)
                    .collect(Collectors.toList());
            if (!filtered.isEmpty()) {
                candidates = filtered;
            }
        }

        Comparator<KnowledgeItem> priceComparator = Comparator.comparing(this::extractPrice);
        if (descending) {
            priceComparator = priceComparator.reversed();
        }

        List<KnowledgeItem> sorted = candidates.stream()
                .sorted(priceComparator)
                .limit(maxResults)
                .collect(Collectors.toList());

        List<KnowledgeItem> results = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) {
            double score = Math.max(0.50, 1.0 - (i * 0.01));
            results.add(cloneWithScore(sorted.get(i), Math.round(score * 100.0) / 100.0));
        }
        return results;
    }

    private List<KnowledgeItem> buildCatalogOverviewResults(List<KnowledgeItem> allItems, int maxResults) {
        List<KnowledgeItem> activeProducts = allItems.stream()
                .filter(item -> item.getSourceType() == KnowledgeItem.SourceType.PRODUCT)
                .filter(item -> !Boolean.FALSE.equals(item.getMetadata().get("active")))
                .collect(Collectors.toList());

        if (activeProducts.isEmpty()) {
            return Collections.emptyList();
        }

        StringBuilder summary = new StringBuilder("ForgeAI Active Product Catalog Summary (")
                .append(activeProducts.size())
                .append(" active products):\n");
        for (KnowledgeItem p : activeProducts) {
            Object name = p.getMetadata().getOrDefault("name", p.getTitle());
            Object category = p.getMetadata().getOrDefault("category", "GENERAL");
            BigDecimal price = extractPrice(p);
            Object purchasable = p.getMetadata().get("purchasable");
            summary.append("- ").append(name)
                    .append(" | Category: ").append(category);
            if (price != null) {
                summary.append(" | Price: ₹").append(price);
            }
            if (Boolean.FALSE.equals(purchasable)) {
                summary.append(" | Out of stock");
            } else {
                summary.append(" | In stock");
            }
            summary.append("\n");
        }

        KnowledgeItem overviewItem = new KnowledgeItem(
                "catalog-overview",
                "ForgeAI Product Catalog Overview",
                KnowledgeItem.SourceType.PRODUCT,
                summary.toString().trim(),
                Map.of("type", "CATALOG_OVERVIEW")
        );
        overviewItem.setScore(0.95);

        List<KnowledgeItem> results = new ArrayList<>();
        results.add(overviewItem);
        for (int i = 0; i < activeProducts.size() && results.size() < maxResults; i++) {
            results.add(cloneWithScore(activeProducts.get(i), 0.90 - (i * 0.01)));
        }
        return results;
    }

    private BigDecimal extractPrice(KnowledgeItem item) {
        if (item == null || item.getMetadata() == null) {
            return null;
        }
        Object rawPrice = item.getMetadata().get("price");
        if (rawPrice instanceof BigDecimal bd) {
            return bd;
        }
        if (rawPrice instanceof Number num) {
            return BigDecimal.valueOf(num.doubleValue());
        }
        if (rawPrice instanceof String str && !str.isBlank()) {
            try {
                return new BigDecimal(str.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private boolean containsAnyWord(String normalizedQuery, Set<String> targetWords) {
        if (normalizedQuery == null || normalizedQuery.isEmpty()) {
            return false;
        }
        for (String word : normalizedQuery.split("\\s+")) {
            if (targetWords.contains(word)) {
                return true;
            }
        }
        return false;
    }

    private KnowledgeItem cloneWithScore(KnowledgeItem item, double score) {
        KnowledgeItem cloned = new KnowledgeItem(
                item.getId(),
                item.getTitle(),
                item.getSourceType(),
                item.getContent(),
                item.getMetadata()
        );
        cloned.setScore(score);
        return cloned;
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
