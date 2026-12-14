package com.forgeai.backend.dto;

import java.math.BigDecimal;

public class ProductSummaryDto {
    private Long id;
    private String name;
    private BigDecimal price;
    private Integer stockQuantity;
    private String category;
    private String brand;
    private String imageUrl;
    private String url;
    private Boolean inStock;
    private String stockStatus;

    public ProductSummaryDto() {
    }

    public ProductSummaryDto(Long id, String name, BigDecimal price, Integer stockQuantity, String category, String brand, String imageUrl) {
        this.id = id;
        this.name = name;
        this.price = price;
        this.stockQuantity = stockQuantity;
        this.category = category;
        this.brand = brand;
        this.imageUrl = imageUrl;
        this.url = id != null ? "/products/" + id : null;
        this.inStock = stockQuantity != null && stockQuantity > 0;
        this.stockStatus = (this.inStock) ? "In stock" : "Out of stock";
    }

    public ProductSummaryDto(Long id, String name, BigDecimal price, Integer stockQuantity, String category, String brand, String imageUrl, String url, Boolean inStock, String stockStatus) {
        this.id = id;
        this.name = name;
        this.price = price;
        this.stockQuantity = stockQuantity;
        this.category = category;
        this.brand = brand;
        this.imageUrl = imageUrl;
        this.url = url != null ? url : (id != null ? "/products/" + id : null);
        this.inStock = inStock != null ? inStock : (stockQuantity != null && stockQuantity > 0);
        this.stockStatus = stockStatus != null ? stockStatus : (Boolean.TRUE.equals(this.inStock) ? "In stock" : "Out of stock");
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
        if (this.url == null && id != null) {
            this.url = "/products/" + id;
        }
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public Integer getStockQuantity() {
        return stockQuantity;
    }

    public void setStockQuantity(Integer stockQuantity) {
        this.stockQuantity = stockQuantity;
        this.inStock = stockQuantity != null && stockQuantity > 0;
        this.stockStatus = Boolean.TRUE.equals(this.inStock) ? "In stock" : "Out of stock";
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getBrand() {
        return brand;
    }

    public void setBrand(String brand) {
        this.brand = brand;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }

    public String getUrl() {
        return url != null ? url : (id != null ? "/products/" + id : null);
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public Boolean getInStock() {
        return inStock != null ? inStock : (stockQuantity != null && stockQuantity > 0);
    }

    public void setInStock(Boolean inStock) {
        this.inStock = inStock;
    }

    public String getStockStatus() {
        return stockStatus != null ? stockStatus : (Boolean.TRUE.equals(getInStock()) ? "In stock" : "Out of stock");
    }

    public void setStockStatus(String stockStatus) {
        this.stockStatus = stockStatus;
    }
}
