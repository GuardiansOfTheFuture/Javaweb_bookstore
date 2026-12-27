package com.bookstore.service;

import com.bookstore.common.BusinessException;
import com.bookstore.common.Money;
import com.bookstore.domain.BookEntity;
import com.bookstore.dto.CartDto;
import com.bookstore.dto.CartDto.CartItemDto;
import com.bookstore.repository.BookRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Server-side anonymous cart keyed by an opaque cartToken kept in localStorage.
 * Works before login so the flow 浏览 -> 详情 -> 加购物车 -> 登录 -> 下单 stays intact.
 * All prices are always read live from the book table; no price is cached or invented.
 * Note: carts live in memory and are lost on restart; production should use Redis/DB.
 */
@Service
public class CartService {
    private static final long TTL_MS = 7L * 24 * 3600 * 1000;
    private static final int MAX_QUANTITY_PER_BOOK = 99;

    private final BookRepository bookRepository;
    private final Map<String, Bucket> carts = new LinkedHashMap<>();

    public CartService(BookRepository bookRepository) {
        this.bookRepository = bookRepository;
    }

    public synchronized CartDto getCart(String token) {
        String effective = ensureToken(token);
        Bucket bucket = carts.get(effective);
        if (bucket == null) {
            return CartDto.empty(effective);
        }
        if (isExpired(bucket)) {
            carts.remove(effective);
            return CartDto.empty(effective);
        }
        bucket.lastAccess = System.currentTimeMillis();
        return buildCart(effective, bucket.items);
    }

    public synchronized CartDto addItem(String token, String bookId, int quantity) {
        if (quantity < 1 || quantity > MAX_QUANTITY_PER_BOOK) {
            throw BusinessException.badRequest("数量需在 1 到 99 之间");
        }
        BookEntity book = bookRepository.findById(bookId)
                .orElseThrow(() -> BusinessException.notFound("这本书不存在或已下架"));
        String effective = ensureToken(token);
        Bucket bucket = carts.computeIfAbsent(effective, k -> new Bucket());
        purgeExpired();
        int current = bucket.items.getOrDefault(book.getId(), 0);
        int next = Math.min(MAX_QUANTITY_PER_BOOK, current + quantity);
        bucket.items.put(book.getId(), next);
        bucket.lastAccess = System.currentTimeMillis();
        return buildCart(effective, bucket.items);
    }

    public synchronized CartDto updateItem(String token, String bookId, int quantity) {
        String effective = ensureToken(token);
        Bucket bucket = carts.get(effective);
        if (bucket != null && isExpired(bucket)) {
            carts.remove(effective);
            bucket = null;
        }
        if (bucket != null) {
            if (quantity <= 0) {
                bucket.items.remove(bookId);
            } else {
                bucket.items.put(bookId, Math.min(quantity, MAX_QUANTITY_PER_BOOK));
            }
            bucket.lastAccess = System.currentTimeMillis();
        }
        return buildCart(effective, bucket == null ? Map.of() : bucket.items);
    }

    public synchronized CartDto removeItem(String token, String bookId) {
        String effective = ensureToken(token);
        Bucket bucket = carts.get(effective);
        if (bucket != null && isExpired(bucket)) {
            carts.remove(effective);
            bucket = null;
        }
        if (bucket != null) {
            bucket.items.remove(bookId);
            bucket.lastAccess = System.currentTimeMillis();
        }
        return buildCart(effective, bucket == null ? Map.of() : bucket.items);
    }

    public synchronized CartDto clear(String token) {
        String effective = ensureToken(token);
        carts.remove(effective);
        return CartDto.empty(effective);
    }

    /** Used by OrderService inside a transaction; returns a snapshot of line items. */
    public synchronized Map<String, Integer> snapshot(String token) {
        Bucket bucket = carts.get(token);
        if (bucket == null || isExpired(bucket)) {
            return Map.of();
        }
        return Map.copyOf(bucket.items);
    }

    private CartDto buildCart(String token, Map<String, Integer> quantities) {
        List<CartItemDto> items = new ArrayList<>();
        double total = 0.0;
        int totalQty = 0;
        for (Map.Entry<String, Integer> entry : quantities.entrySet()) {
            BookEntity book = bookRepository.findById(entry.getKey()).orElse(null);
            if (book == null) {
                continue;
            }
            int qty = entry.getValue();
            double subtotal = Money.subtotal(book.getPrice(), qty);
            items.add(new CartItemDto(book.getId(), book.getName(), book.getAuthor(),
                    book.getPrice(), book.getImage(), qty, subtotal));
            total = Money.round2(total + subtotal);
            totalQty += qty;
        }
        return new CartDto(token, items, totalQty, total);
    }

    private String ensureToken(String token) {
        return token == null || token.isBlank() ? UUID.randomUUID().toString() : token.trim();
    }

    private boolean isExpired(Bucket bucket) {
        return System.currentTimeMillis() - bucket.lastAccess > TTL_MS;
    }

    private void purgeExpired() {
        carts.entrySet().removeIf(e -> isExpired(e.getValue()));
    }

    private static final class Bucket {
        final Map<String, Integer> items = new LinkedHashMap<>();
        long lastAccess = System.currentTimeMillis();
    }
}
