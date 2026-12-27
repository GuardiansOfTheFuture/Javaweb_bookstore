package com.bookstore;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

import com.bookstore.domain.CartItemEntity;
import com.bookstore.repository.CartItemRepository;
import java.util.LinkedHashMap;
import java.util.Map;

/** In-memory CartItemRepository stand-in for pure unit tests (no Spring context). */
final class CartRepositoryStub {
    private final Map<String, CartItemEntity> rows = new LinkedHashMap<>();

    CartItemRepository repository() {
        CartItemRepository repo = mock(CartItemRepository.class);
        // lenient: helper stubs all methods, individual tests may use only a subset.
        lenient().when(repo.findByCartTokenOrderByCreatedAtAscIdAsc(anyString())).thenAnswer(inv -> {
            String token = inv.getArgument(0);
            return rows.values().stream().filter(r -> token.equals(r.getCartToken())).toList();
        });
        lenient().when(repo.findByCartTokenAndBookId(anyString(), anyString())).thenAnswer(inv ->
                rows.values().stream()
                        .filter(r -> inv.getArgument(0, String.class).equals(r.getCartToken())
                                && inv.getArgument(1, String.class).equals(r.getBookId()))
                        .findFirst());
        lenient().when(repo.save(any(CartItemEntity.class))).thenAnswer(inv -> {
            CartItemEntity row = inv.getArgument(0);
            rows.put(row.getId(), row);
            return row;
        });
        lenient().doAnswer(inv -> {
            rows.remove(inv.<CartItemEntity>getArgument(0).getId());
            return null;
        }).when(repo).delete(any(CartItemEntity.class));
        lenient().doAnswer(inv -> {
            String token = inv.getArgument(0);
            rows.values().removeIf(r -> token.equals(r.getCartToken()));
            return null;
        }).when(repo).deleteByCartToken(anyString());
        return repo;
    }
}
