package com.forgeai.backend.controller;

import com.forgeai.backend.dto.ProductQaRequest;
import com.forgeai.backend.dto.ProductQaResponse;
import com.forgeai.backend.dto.UpdateInventoryRequest;
import com.forgeai.backend.entity.Product;
import com.forgeai.backend.exception.*;
import com.forgeai.backend.repository.ProductRepository;
import com.forgeai.backend.service.InventoryService;
import com.forgeai.backend.service.ProductQaService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final ProductRepository productRepository;
    private final InventoryService inventoryService;
    private final ProductQaService productQaService;

    @Autowired
    public ProductController(ProductRepository productRepository, InventoryService inventoryService, ProductQaService productQaService) {
        this.productRepository = productRepository;
        this.inventoryService = inventoryService;
        this.productQaService = productQaService;
    }

    public ProductController(ProductRepository productRepository, InventoryService inventoryService) {
        this(productRepository, inventoryService, null);
    }

    @PostMapping
    public ResponseEntity<?> createProduct(@RequestBody Product product) {
        if (product.getName() == null || product.getName().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(createErrorResponse("Product name is required."));
        }
        if (product.getPrice() == null) {
            return ResponseEntity.badRequest().body(createErrorResponse("Product price is required."));
        }
        if (product.getPrice().compareTo(BigDecimal.ZERO) < 0) {
            return ResponseEntity.badRequest().body(createErrorResponse("Product price cannot be negative."));
        }
        if (product.getStockQuantity() == null) {
            return ResponseEntity.badRequest().body(createErrorResponse("Product stock quantity is required."));
        }
        if (product.getStockQuantity() < 0) {
            return ResponseEntity.badRequest().body(createErrorResponse("Product stock quantity cannot be negative."));
        }
        if (product.getCategory() == null) {
            return ResponseEntity.badRequest().body(createErrorResponse("Product category is required."));
        }

        Product newProduct = new Product(
            product.getName().trim(),
            product.getDescription() != null ? product.getDescription().trim() : null,
            product.getPrice(),
            product.getStockQuantity(),
            product.getCategory(),
            product.getBrand() != null ? product.getBrand().trim() : null,
            product.getSku() != null ? product.getSku().trim() : null,
            product.getImageUrl() != null ? product.getImageUrl().trim() : null
        );
        if (product.getActive() != null) {
            newProduct.setActive(product.getActive());
        }

        Product savedProduct = productRepository.save(newProduct);
        inventoryService.getOrCreateInventory(savedProduct);

        return ResponseEntity.status(HttpStatus.CREATED).body(savedProduct);
    }

    @GetMapping
    public ResponseEntity<List<Product>> getAllProducts(
            @RequestParam(value = "activeOnly", required = false, defaultValue = "true") boolean activeOnly) {
        List<Product> products = activeOnly ? productRepository.findAllActive() : productRepository.findAll();
        return ResponseEntity.ok(products);
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getProductById(@PathVariable Long id) {
        Optional<Product> optionalProduct = productRepository.findById(id);
        if (optionalProduct.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(createErrorResponse("Product not found."));
        }
        return ResponseEntity.ok(optionalProduct.get());
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> updateProduct(@PathVariable Long id, @RequestBody Product product) {
        Optional<Product> optionalProduct = productRepository.findById(id);
        if (optionalProduct.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(createErrorResponse("Product not found."));
        }

        if (product.getName() == null || product.getName().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(createErrorResponse("Product name is required."));
        }
        if (product.getPrice() == null) {
            return ResponseEntity.badRequest().body(createErrorResponse("Product price is required."));
        }
        if (product.getPrice().compareTo(BigDecimal.ZERO) < 0) {
            return ResponseEntity.badRequest().body(createErrorResponse("Product price cannot be negative."));
        }
        if (product.getStockQuantity() == null) {
            return ResponseEntity.badRequest().body(createErrorResponse("Product stock quantity is required."));
        }
        if (product.getStockQuantity() < 0) {
            return ResponseEntity.badRequest().body(createErrorResponse("Product stock quantity cannot be negative."));
        }
        if (product.getCategory() == null) {
            return ResponseEntity.badRequest().body(createErrorResponse("Product category is required."));
        }

        Product existingProduct = optionalProduct.get();
        existingProduct.setName(product.getName().trim());
        existingProduct.setDescription(product.getDescription() != null ? product.getDescription().trim() : null);
        existingProduct.setPrice(product.getPrice());
        existingProduct.setCategory(product.getCategory());
        existingProduct.setBrand(product.getBrand() != null ? product.getBrand().trim() : null);
        existingProduct.setSku(product.getSku() != null ? product.getSku().trim() : null);
        existingProduct.setImageUrl(product.getImageUrl() != null ? product.getImageUrl().trim() : null);
        if (product.getActive() != null) {
            existingProduct.setActive(product.getActive());
        }

        // Sync stock through inventory service
        if (!existingProduct.getStockQuantity().equals(product.getStockQuantity())) {
            inventoryService.updateInventory(existingProduct.getId(), new UpdateInventoryRequest(null, product.getStockQuantity()));
        }

        Product updatedProduct = productRepository.save(existingProduct);
        return ResponseEntity.ok(updatedProduct);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteProduct(@PathVariable Long id) {
        Optional<Product> optionalProduct = productRepository.findById(id);
        if (optionalProduct.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(createErrorResponse("Product not found."));
        }
        productRepository.delete(optionalProduct.get());
        Map<String, String> response = new HashMap<>();
        response.put("message", "Product deleted successfully.");
        return ResponseEntity.ok(response);
    }

    @PostMapping(value = {"/{id}/qa", "/{id}/chat"})
    public ResponseEntity<?> askProductQuestion(
            @PathVariable Long id,
            @RequestBody(required = false) ProductQaRequest request,
            HttpServletRequest httpRequest) {
        if (request == null) {
            return ResponseEntity.badRequest().body(createErrorResponse("Invalid request body."));
        }

        String question = request.resolveQuestion();
        if (question == null || question.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(createErrorResponse("Question cannot be empty."));
        }

        if (productQaService == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(createErrorResponse("Product Q&A service is not available."));
        }

        String clientIp = resolveClientIp(httpRequest);

        try {
            ProductQaResponse response = productQaService.answerProductQuestion(
                    id, question, request.getConversationId(), clientIp);
            return ResponseEntity.ok(response);
        } catch (ProductNotFoundException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(createErrorResponse(e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(createErrorResponse(e.getMessage()));
        } catch (ChatRateLimitException e) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(createErrorResponse(e.getMessage()));
        } catch (AiConfigurationException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(createErrorResponse(e.getMessage()));
        } catch (AiTimeoutException e) {
            return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT).body(createErrorResponse(e.getMessage()));
        } catch (AiUpstreamException e) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(createErrorResponse(e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(createErrorResponse("An error occurred while answering your product question."));
        }
    }

    private String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String xfHeader = request.getHeader("X-Forwarded-For");
        if (xfHeader != null && !xfHeader.isEmpty()) {
            return xfHeader.split(",")[0].trim();
        }
        return request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
    }

    private Map<String, String> createErrorResponse(String message) {
        Map<String, String> errorMap = new HashMap<>();
        errorMap.put("error", message);
        return errorMap;
    }
}
