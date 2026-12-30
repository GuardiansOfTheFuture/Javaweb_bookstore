package com.bookstore.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;

/** 落库购物车行；book_id 为软引用（无外键），后台删除图书不会阻塞。 */
@Entity
@Table(name = "cart_item", uniqueConstraints = @UniqueConstraint(
        name = "cart_item_token_book_UQ", columnNames = {"cart_token", "book_id"}),
        indexes = {
                // 废弃购物车全局清理按整车 max(updated_at) 分组判定，无此索引每次加购机会式清理全表扫
                @Index(name = "cart_item_updated_at_idx", columnList = "updated_at")
        })
public class CartItemEntity {
    @Id
    @Column(name = "id", length = 40, nullable = false)
    private String id;

    @Column(name = "cart_token", length = 100, nullable = false)
    private String cartToken;

    @Column(name = "book_id", length = 40, nullable = false)
    private String bookId;

    @Column(name = "quantity", nullable = false)
    private int quantity;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getCartToken() { return cartToken; }
    public void setCartToken(String cartToken) { this.cartToken = cartToken; }
    public String getBookId() { return bookId; }
    public void setBookId(String bookId) { this.bookId = bookId; }
    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
