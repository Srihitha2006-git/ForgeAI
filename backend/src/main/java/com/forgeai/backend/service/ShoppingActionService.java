package com.forgeai.backend.service;

import com.forgeai.backend.dto.CartResponse;
import com.forgeai.backend.dto.ProductSummaryDto;
import com.forgeai.backend.dto.ShoppingActionDto;
import com.forgeai.backend.entity.CartItem;
import com.forgeai.backend.entity.Product;
import com.forgeai.backend.repository.CartItemRepository;
import com.forgeai.backend.repository.CartRepository;
import com.forgeai.backend.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class ShoppingActionService {

    private static final Logger log = LoggerFactory.getLogger(ShoppingActionService.class);

    private final ProductRepository productRepository;
    private final CartService cartService;
    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;

    // In-memory conversation context tracking
    private final ConcurrentHashMap<String, Long> lastDiscussedProductMap = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, List<Long>> lastAmbiguousCandidatesMap = new ConcurrentHashMap<>();

    // In-memory idempotency deduplication cache: actionKey -> ShoppingActionDto
    private final ConcurrentHashMap<String, ShoppingActionDto> idempotencyCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> idempotencyTimestamps = new ConcurrentHashMap<>();

    @Autowired
    public ShoppingActionService(ProductRepository productRepository,
                                 CartService cartService,
                                 CartRepository cartRepository,
                                 CartItemRepository cartItemRepository) {
        this.productRepository = productRepository;
        this.cartService = cartService;
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
    }

    public void recordProductDiscussion(String conversationId, Long productId) {
        if (conversationId != null && productId != null) {
            lastDiscussedProductMap.put(conversationId, productId);
        }
    }

    public Long getLastDiscussedProduct(String conversationId) {
        if (conversationId == null) return null;
        return lastDiscussedProductMap.get(conversationId);
    }

    public void clearConversationContext(String conversationId) {
        if (conversationId != null) {
            lastDiscussedProductMap.remove(conversationId);
            lastAmbiguousCandidatesMap.remove(conversationId);
        }
    }

    public void clearAllContext() {
        lastDiscussedProductMap.clear();
        lastAmbiguousCandidatesMap.clear();
        idempotencyCache.clear();
        idempotencyTimestamps.clear();
    }

    /**
     * Checks if the natural language message expresses an intent to add a product to cart.
     */
    public boolean isAddToCartIntent(String rawMessage) {
        if (rawMessage == null) return false;
        String msg = rawMessage.trim().toLowerCase();

        // 1. Common add to cart patterns
        if (msg.matches(".*\\b(add|put|place|insert|move)\\b.*\\b(to|in|into)\\b.*\\b(cart|basket|bag)\\b.*")) {
            return true;
        }
        if (msg.matches(".*\\b(add to cart|add to my cart|add into cart|put in cart|put in my cart|put into cart)\\b.*")) {
            return true;
        }
        if (msg.matches(".*\\b(add this|add this product|add this item|put this in|add it to)\\b.*\\b(cart|basket|bag)?.*")) {
            return true;
        }
        if (msg.matches("^\\s*add\\s+.*\\s+(to|in|into)\\s+(my\\s+|the\\s+)?(cart|basket|bag).*")) {
            return true;
        }
        if (msg.matches(".*\\badd\\s+(\\d+|one|two|three|four|five|six|seven|eight|nine|ten)\\b.*\\b(to|in)\\b.*\\bcart\\b.*")) {
            return true;
        }
        if (msg.matches(".*\\bput\\s+(the\\s+)?(cheapest|lowest\\s+priced|most\\s+expensive)\\b.*\\b(cart|basket|bag)\\b.*")) {
            return true;
        }
        if (msg.matches("^\\s*(add to cart|add this to cart|add it to cart|buy this|add product)\\s*$")) {
            return true;
        }

        return false;
    }

    /**
     * Checks if the natural language message expresses an intent to get a product link, details page, or location.
     */
    public boolean isProductLinkIntent(String rawMessage) {
        if (rawMessage == null) return false;
        String msg = rawMessage.trim().toLowerCase();

        if (msg.matches(".*\\b(link|url|product link|item link)\\b.*")) {
            return true;
        }
        if (msg.matches(".*\\b(where can i find|where is|how do i find|show me the link|give me the link|provide the link)\\b.*")) {
            return true;
        }
        if (msg.matches(".*\\b(link for|link to|link of|url of|url for)\\b.*")) {
            return true;
        }
        if (msg.matches(".*\\b(view product|show product|product page)\\b.*")) {
            return true;
        }

        return false;
    }

    /**
     * Checks if the user asked to view or open their cart along with their request.
     */
    public boolean isShowCartRequested(String rawMessage) {
        if (rawMessage == null) return false;
        String msg = rawMessage.trim().toLowerCase();
        return msg.contains("show me my cart")
                || msg.contains("show my cart")
                || msg.contains("view my cart")
                || msg.contains("view cart")
                || msg.contains("open my cart")
                || msg.contains("open cart")
                || msg.contains("go to cart")
                || msg.contains("take me to cart");
    }

    /**
     * Extracts requested quantity from natural language text.
     */
    public int extractQuantity(String message) {
        if (message == null) return 1;
        String lower = message.toLowerCase();

        // Look for digit after add/put/buy
        Matcher qtyPrefixMatcher = Pattern.compile("\\b(?:add|put|buy)\\s+(\\d+)\\b").matcher(lower);
        if (qtyPrefixMatcher.find()) {
            try {
                int q = Integer.parseInt(qtyPrefixMatcher.group(1));
                if (q > 0) return q;
            } catch (NumberFormatException ignored) {}
        }

        // Look for digits followed by unit/item words
        Matcher unitMatcher = Pattern.compile("\\b(\\d+)\\s*(?:x|qty|pieces?|units?|items?|pans?|cookware|chairs?|sets?|pots?|knives|knife)?\\b").matcher(lower);
        while (unitMatcher.find()) {
            try {
                int q = Integer.parseInt(unitMatcher.group(1));
                // Avoid matching 10 from "10-piece" or 12 from "12-inch" if it was not quantity
                String match = unitMatcher.group(0);
                if (!lower.contains(q + "-piece") && !lower.contains(q + "-inch") && !lower.contains(q + " piece") && !lower.contains(q + " inch")) {
                    if (q > 0 && q <= 100) return q;
                }
            } catch (NumberFormatException ignored) {}
        }

        // Number words
        if (lower.matches(".*\\b(a couple of|a pair of|two)\\b.*")) return 2;
        if (lower.matches(".*\\bthree\\b.*")) return 3;
        if (lower.matches(".*\\bfour\\b.*")) return 4;
        if (lower.matches(".*\\bfive\\b.*")) return 5;
        if (lower.matches(".*\\bsix\\b.*")) return 6;
        if (lower.matches(".*\\bseven\\b.*")) return 7;
        if (lower.matches(".*\\beight\\b.*")) return 8;
        if (lower.matches(".*\\bnine\\b.*")) return 9;
        if (lower.matches(".*\\bten\\b.*")) return 10;
        if (lower.matches(".*\\b(one|a|an)\\b.*")) return 1;

        return 1;
    }

    public static class ResolutionResult {
        public enum Type {
            FOUND,
            AMBIGUOUS,
            NOT_FOUND,
            NEED_CONTEXT
        }

        private final Type type;
        private final Product product;
        private final List<Product> candidates;
        private final String query;

        private ResolutionResult(Type type, Product product, List<Product> candidates, String query) {
            this.type = type;
            this.product = product;
            this.candidates = candidates != null ? candidates : Collections.emptyList();
            this.query = query;
        }

        public static ResolutionResult found(Product product) {
            return new ResolutionResult(Type.FOUND, product, Collections.singletonList(product), null);
        }

        public static ResolutionResult ambiguous(List<Product> candidates, String query) {
            return new ResolutionResult(Type.AMBIGUOUS, null, candidates, query);
        }

        public static ResolutionResult notFound(String query) {
            return new ResolutionResult(Type.NOT_FOUND, null, Collections.emptyList(), query);
        }

        public static ResolutionResult needContext() {
            return new ResolutionResult(Type.NEED_CONTEXT, null, Collections.emptyList(), null);
        }

        public Type getType() {
            return type;
        }

        public Product getProduct() {
            return product;
        }

        public List<Product> getCandidates() {
            return candidates;
        }

        public String getQuery() {
            return query;
        }
    }

    /**
     * Resolves the requested product from the natural-language command, active product ID, or conversation history.
     */
    public ResolutionResult resolveProduct(String message, Long contextProductId, String conversationId) {
        String lower = (message != null ? message.toLowerCase() : "").trim();

        // 1. Check if user is referencing an ambiguous candidate from a previous turn (e.g. "the ergonomic one", "1", "2")
        if (conversationId != null && lastAmbiguousCandidatesMap.containsKey(conversationId)) {
            List<Long> prevCandidateIds = lastAmbiguousCandidatesMap.get(conversationId);
            List<Product> candidateProducts = productRepository.findAllById(prevCandidateIds);

            // Check if user replied with number "1", "2", "#1", "#2"
            Matcher numChoice = Pattern.compile("(?:^|\\s)(?:#|no\\.?\\s*)?([1-9])(?:\\s|$)").matcher(lower);
            if (numChoice.find()) {
                int idx = Integer.parseInt(numChoice.group(1)) - 1;
                if (idx >= 0 && idx < candidateProducts.size()) {
                    lastAmbiguousCandidatesMap.remove(conversationId);
                    return ResolutionResult.found(candidateProducts.get(idx));
                }
            }

            // Check keyword match against previous candidates
            for (Product cp : candidateProducts) {
                String cpLower = cp.getName().toLowerCase();
                String[] words = lower.replaceAll("[^a-z0-9\\s]", " ").split("\\s+");
                boolean matchesCandidate = false;
                for (String w : words) {
                    if (w.length() > 2 && cpLower.contains(w) && !w.equals("the") && !w.equals("one") && !w.equals("add") && !w.equals("cart")) {
                        matchesCandidate = true;
                        break;
                    }
                }
                if (matchesCandidate) {
                    lastAmbiguousCandidatesMap.remove(conversationId);
                    return ResolutionResult.found(cp);
                }
            }
        }

        // 2. Check for contextual reference: "this product", "this item", "this", "it"
        boolean isContextual = lower.matches(".*\\b(this product|this item|this one|this|it)\\b.*")
                || lower.matches("^\\s*(add to cart|add this to cart|add it to cart|buy this)\\s*$");

        if (isContextual && !hasExplicitProductKeywords(lower)) {
            Long targetId = contextProductId;
            if (targetId == null && conversationId != null) {
                targetId = lastDiscussedProductMap.get(conversationId);
            }
            if (targetId != null) {
                Optional<Product> opt = productRepository.findById(targetId);
                if (opt.isPresent()) {
                    return ResolutionResult.found(opt.get());
                }
            }
            return ResolutionResult.needContext();
        }

        // 3. Superlative queries: "cheapest <term>", "lowest price <term>", "most expensive <term>"
        boolean isCheapest = lower.matches(".*\\b(cheapest|lowest\\s+price|lowest\\s+priced|least\\s+expensive)\\b.*");
        boolean isMostExpensive = lower.matches(".*\\b(most\\s+expensive|highest\\s+price|highest\\s+priced|priciest)\\b.*");

        if (isCheapest || isMostExpensive) {
            String superlativeTerm = extractSuperlativeTarget(lower);
            List<Product> matches = findMatchingProductsForTerm(superlativeTerm);
            if (matches.isEmpty()) {
                // If specific term had no direct matches, search broader category
                matches = findBroaderMatches(superlativeTerm);
            }

            if (!matches.isEmpty()) {
                if (isCheapest) {
                    matches.sort(Comparator.comparing(Product::getPrice));
                } else {
                    matches.sort(Comparator.comparing(Product::getPrice).reversed());
                }
                return ResolutionResult.found(matches.get(0));
            } else {
                return ResolutionResult.notFound(superlativeTerm);
            }
        }

        // 4. Direct product name extraction and matching
        String cleanQuery = cleanProductQuery(lower);
        if (cleanQuery.isEmpty()) {
            if (contextProductId != null) {
                Optional<Product> opt = productRepository.findById(contextProductId);
                if (opt.isPresent()) return ResolutionResult.found(opt.get());
            }
            if (conversationId != null && lastDiscussedProductMap.containsKey(conversationId)) {
                Optional<Product> opt = productRepository.findById(lastDiscussedProductMap.get(conversationId));
                if (opt.isPresent()) return ResolutionResult.found(opt.get());
            }
            return ResolutionResult.needContext();
        }

        List<Product> allProducts = productRepository.findAll();

        // Check for exact name match (ignoring case)
        for (Product p : allProducts) {
            if (p.getName().equalsIgnoreCase(cleanQuery)) {
                return ResolutionResult.found(p);
            }
        }

        // Score products against clean query
        List<ScoredProduct> scored = new ArrayList<>();
        for (Product p : allProducts) {
            double score = computeMatchScore(cleanQuery, p);
            if (score > 0.35) {
                scored.add(new ScoredProduct(p, score));
            }
        }

        scored.sort((a, b) -> Double.compare(b.score, a.score));

        if (scored.isEmpty()) {
            return ResolutionResult.notFound(cleanQuery);
        }

        // Check if top match is dominant
        ScoredProduct top = scored.get(0);
        if (scored.size() == 1) {
            return ResolutionResult.found(top.product);
        }

        if (top.score >= 0.99 && (scored.size() == 1 || (top.score - scored.get(1).score) >= 0.15)) {
            return ResolutionResult.found(top.product);
        }

        // If top match is significantly better than second match
        if (scored.size() > 1 && top.score >= 0.70 && (top.score - scored.get(1).score) >= 0.20) {
            return ResolutionResult.found(top.product);
        }

        // Multiple similar candidates -> Ambiguous!
        List<Product> ambiguousList = scored.stream()
                .filter(sp -> sp.score >= (top.score - 0.20))
                .limit(4)
                .map(sp -> sp.product)
                .collect(Collectors.toList());

        if (conversationId != null) {
            lastAmbiguousCandidatesMap.put(conversationId,
                    ambiguousList.stream().map(Product::getId).collect(Collectors.toList()));
        }

        return ResolutionResult.ambiguous(ambiguousList, cleanQuery);
    }

    private boolean hasExplicitProductKeywords(String lower) {
        // If message has specific words beyond "this product", e.g., "cookware", "chair", "pan"
        return lower.contains("cookware") || lower.contains("pan") || lower.contains("chair")
                || lower.contains("knife") || lower.contains("table") || lower.contains("desk")
                || lower.contains("cutlery") || lower.contains("cooker") || lower.contains("cabinet")
                || lower.contains("saucepan");
    }

    private String extractSuperlativeTarget(String lower) {
        String cleaned = lower
                .replaceAll(".*\\b(cheapest|lowest\\s+price|lowest\\s+priced|least\\s+expensive|most\\s+expensive|highest\\s+price|highest\\s+priced|priciest)\\b", "")
                .replaceAll("\\b(to|in|into)\\b.*\\b(cart|basket|bag)\\b.*", "")
                .replaceAll("\\b(available|in\\s+store|you\\s+have|one|item|product)\\b", "")
                .replaceAll("[^a-z0-9\\s]", " ")
                .trim();
        return cleaned.isEmpty() ? "item" : cleaned;
    }

    private List<Product> findMatchingProductsForTerm(String term) {
        if (term == null || term.trim().isEmpty() || "item".equals(term) || "product".equals(term)) {
            return productRepository.findAll();
        }
        String singularTerm = singularize(term.trim().toLowerCase());
        List<Product> all = productRepository.findAll();
        return all.stream()
                .filter(p -> {
                    String name = p.getName().toLowerCase();
                    String desc = p.getDescription() != null ? p.getDescription().toLowerCase() : "";
                    String cat = p.getCategory() != null ? p.getCategory().name().toLowerCase() : "";
                    return name.contains(term) || name.contains(singularTerm)
                            || desc.contains(term) || desc.contains(singularTerm)
                            || cat.contains(term) || cat.contains(singularTerm);
                })
                .collect(Collectors.toList());
    }

    private List<Product> findBroaderMatches(String term) {
        String singular = singularize(term);
        // Map related terms (e.g. saucepan -> cookware, pan)
        List<String> related = new ArrayList<>();
        if (singular.contains("saucepan") || singular.contains("pot") || singular.contains("skillet")) {
            related.add("pan");
            related.add("cookware");
        } else if (singular.contains("seat") || singular.contains("stool")) {
            related.add("chair");
        }

        List<Product> all = productRepository.findAll();
        for (String rel : related) {
            List<Product> found = all.stream()
                    .filter(p -> p.getName().toLowerCase().contains(rel))
                    .collect(Collectors.toList());
            if (!found.isEmpty()) return found;
        }
        return Collections.emptyList();
    }

    public String cleanProductQuery(String lower) {
        return lower
                .replaceAll("\\b(can\\s+you\\s+)?(please\\s+)?(provide|give\\s+me|show\\s+me|send\\s+me|what\\s+is)?\\s*(the\\s+)?(link|url|product\\s+link|item\\s+link|page|details)\\s*(for|to|of)?\\b", "")
                .replaceAll("\\b(where\\s+can\\s+i\\s+find|where\\s+is|how\\s+do\\s+i\\s+find)\\b", "")
                .replaceAll("\\b(please\\s+)?(add|put|place|insert|move|buy)\\b", "")
                .replaceAll("\\b(to|in|into)\\b\\s+(my\\s+|the\\s+)?(cart|basket|bag)\\b.*", "")
                .replaceAll("\\b(and\\s+show\\s+me\\s+my\\s+cart|and\\s+show\\s+my\\s+cart|and\\s+open\\s+my\\s+cart|and\\s+view\\s+my\\s+cart)\\b", "")
                .replaceAll("\\b(\\d+|one|two|three|four|five|six|seven|eight|nine|ten|a|an|the|of)\\b", "")
                .replaceAll("\\b(qty|pieces?|units?|items?)\\b", "")
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private double computeMatchScore(String query, Product product) {
        String pName = product.getName().toLowerCase();
        String pClean = pName.replaceAll("[^a-z0-9\\s]", " ").replaceAll("\\s+", " ").trim();
        String qClean = query.replaceAll("[^a-z0-9\\s]", " ").replaceAll("\\s+", " ").trim();
        String pBrand = product.getBrand() != null ? product.getBrand().toLowerCase() : "";
        String singularQuery = singularize(qClean);
        String singularPClean = singularize(pClean);

        if (pName.equalsIgnoreCase(query) || pClean.equalsIgnoreCase(qClean) || singularPClean.equalsIgnoreCase(singularQuery)) {
            return 1.0;
        }

        if (pClean.contains(qClean) || pClean.contains(singularQuery) || qClean.contains(pClean) || singularQuery.contains(singularPClean)) {
            return 0.85;
        }

        String[] queryTokens = query.split("\\s+");
        int matchCount = 0;
        for (String qt : queryTokens) {
            String sqt = singularize(qt);
            if (pName.contains(qt) || pName.contains(sqt) || pBrand.contains(qt)) {
                matchCount++;
            }
        }

        if (queryTokens.length > 0) {
            double tokenScore = (double) matchCount / queryTokens.length;
            if (matchCount == queryTokens.length) {
                return 0.90;
            }
            return tokenScore * 0.75;
        }

        return 0.0;
    }

    private String singularize(String word) {
        if (word == null) return "";
        String w = word.trim().toLowerCase();
        if (w.endsWith("ies")) return w.substring(0, w.length() - 3) + "y";
        if (w.endsWith("es") && !w.endsWith("ches") && !w.endsWith("shes")) return w.substring(0, w.length() - 1);
        if (w.endsWith("s") && !w.endsWith("ss")) return w.substring(0, w.length() - 1);
        return w;
    }

    private static class ScoredProduct {
        final Product product;
        final double score;

        ScoredProduct(Product product, double score) {
            this.product = product;
            this.score = score;
        }
    }

    /**
     * Executes the shopping add-to-cart action with full security and business rule validation.
     */
    public ShoppingActionDto executeAddToCart(Long authenticatedUserId,
                                              Product product,
                                              int requestedQuantity,
                                              boolean showCart,
                                              String requestId,
                                              String conversationId) {
        // 1. Idempotency & Deduplication check
        String idempotencyKey = (requestId != null && !requestId.trim().isEmpty())
                ? requestId.trim()
                : (authenticatedUserId != null ? authenticatedUserId : 0) + ":" + product.getId() + ":" + requestedQuantity;

        long now = System.currentTimeMillis();
        if (idempotencyCache.containsKey(idempotencyKey)) {
            Long timestamp = idempotencyTimestamps.get(idempotencyKey);
            if (timestamp != null && (now - timestamp) < 10000L) { // 10-second deduplication window
                log.info("Returning cached shopping action for deduplication key {}", idempotencyKey);
                return idempotencyCache.get(idempotencyKey);
            }
        }

        ShoppingActionDto action = new ShoppingActionDto();
        action.setActionType(ShoppingActionDto.ActionType.ADD_TO_CART);
        action.setProductId(product.getId());
        action.setProductName(product.getName());
        action.setQuantity(requestedQuantity);
        action.setPrice(product.getPrice());
        action.setShowCart(showCart);

        // 2. Authentication check
        if (authenticatedUserId == null) {
            action.setStatus(ShoppingActionDto.ActionStatus.AUTH_REQUIRED);
            action.setMessage("Please log in to your ForgeAI account to add " + product.getName() + " to your cart.");
            return action;
        }

        // 3. Product active check
        if (product.getActive() == null || !product.getActive()) {
            action.setStatus(ShoppingActionDto.ActionStatus.ERROR);
            action.setMessage("The product '" + product.getName() + "' is currently inactive and cannot be added to your cart.");
            return action;
        }

        // 4. Stock validation
        int availableStock = product.getStockQuantity() != null ? product.getStockQuantity() : 0;
        if (availableStock <= 0) {
            action.setStatus(ShoppingActionDto.ActionStatus.OUT_OF_STOCK);
            action.setMessage("Sorry, '" + product.getName() + "' is currently out of stock.");
            return action;
        }

        if (requestedQuantity <= 0) {
            action.setStatus(ShoppingActionDto.ActionStatus.ERROR);
            action.setMessage("Quantity must be at least 1.");
            return action;
        }

        // Check target quantity including existing cart count
        int currentInCart = 0;
        Optional<com.forgeai.backend.entity.Cart> userCart = cartRepository.findByUserId(authenticatedUserId);
        if (userCart.isPresent()) {
            Optional<CartItem> item = cartItemRepository.findByCartIdAndProductId(userCart.get().getId(), product.getId());
            if (item.isPresent()) {
                currentInCart = item.get().getQuantity();
            }
        }

        int targetQuantity = currentInCart + requestedQuantity;
        if (targetQuantity > availableStock) {
            action.setStatus(ShoppingActionDto.ActionStatus.INSUFFICIENT_STOCK);
            action.setMessage("Requested quantity (" + requestedQuantity + ") exceeds available stock for '" + product.getName()
                    + "'. Only " + availableStock + " units are available"
                    + (currentInCart > 0 ? " (" + currentInCart + " already in your cart)" : "") + ".");
            return action;
        }

        // 5. Execute addition through CartService
        try {
            CartResponse cartResponse = cartService.addProductToCart(authenticatedUserId, product.getId(), requestedQuantity);
            int totalCartCount = cartResponse.getItems().stream()
                    .mapToInt(com.forgeai.backend.dto.CartItemResponse::getQuantity)
                    .sum();

            action.setStatus(ShoppingActionDto.ActionStatus.SUCCESS);
            action.setCartCount(totalCartCount);

            String confirmation = "Added " + requestedQuantity + " × " + product.getName() + " to your cart.";
            if (showCart) {
                confirmation += " Opening your cart now.";
            }
            action.setMessage(confirmation);

            if (conversationId != null) {
                recordProductDiscussion(conversationId, product.getId());
            }

            // Cache for deduplication
            idempotencyCache.put(idempotencyKey, action);
            idempotencyTimestamps.put(idempotencyKey, now);

            return action;
        } catch (Exception e) {
            log.error("Failed to add product {} to cart for user {}: {}", product.getId(), authenticatedUserId, e.getMessage());
            action.setStatus(ShoppingActionDto.ActionStatus.ERROR);
            action.setMessage("Failed to add product to cart: " + e.getMessage());
            return action;
        }
    }

    public ProductSummaryDto toProductSummary(Product p) {
        boolean inStock = p.getStockQuantity() != null && p.getStockQuantity() > 0;
        String stockStatus = inStock ? "In stock" : "Out of stock";
        return new ProductSummaryDto(
                p.getId(),
                p.getName(),
                p.getPrice(),
                p.getStockQuantity(),
                p.getCategory() != null ? p.getCategory().name() : "GENERAL",
                p.getBrand(),
                p.getImageUrl(),
                "/products/" + p.getId(),
                inStock,
                stockStatus
        );
    }
}
