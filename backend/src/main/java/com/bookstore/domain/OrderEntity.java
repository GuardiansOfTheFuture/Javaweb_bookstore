package com.bookstore.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

@Entity
@Table(name = "orders")
public class OrderEntity {
    @Id
    @Column(name = "id", length = 40, nullable = false)
    private String id;

    @Column(name = "ordertime", nullable = false)
    private LocalDateTime ordertime;

    /** Sum of orderitem.price (each item price = unit price * quantity), matching legacy schema semantics. */
    @Column(name = "price", nullable = false)
    private double price;

    /** false = 待发货, true = 已发货. */
    @Column(name = "state")
    private Boolean state;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private UserEntity user;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public LocalDateTime getOrdertime() { return ordertime; }
    public void setOrdertime(LocalDateTime ordertime) { this.ordertime = ordertime; }
    public double getPrice() { return price; }
    public void setPrice(double price) { this.price = price; }
    public Boolean getState() { return state; }
    public void setState(Boolean state) { this.state = state; }
    public UserEntity getUser() { return user; }
    public void setUser(UserEntity user) { this.user = user; }
    public String getUserId() { return user == null ? null : user.getId(); }
}
