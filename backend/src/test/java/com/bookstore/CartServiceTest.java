package com.bookstore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.bookstore.common.BusinessException;
import com.bookstore.domain.BookEntity;
import com.bookstore.dto.CartDto;
import com.bookstore.repository.BookRepository;
import com.bookstore.service.CartService;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class CartServiceTest {
    @Mock
    private BookRepository bookRepository;
    private CartRepositoryStub cartRepoStub;
    private CartService cartService;

    @BeforeEach
    void setUp() {
        cartRepoStub = new CartRepositoryStub();
        cartService = new CartService(bookRepository, cartRepoStub.repository());
    }

    private BookEntity book(String id, String name, double price, Integer stock) {
        BookEntity b = new BookEntity();
        b.setId(id);
        b.setName(name);
        b.setAuthor("演示作者");
        b.setPrice(price);
        b.setStock(stock);
        return b;
    }

    @Test
    void calculatesSubtotalsAndTotalFromLivePrices() {
        when(bookRepository.findById("b1")).thenReturn(Optional.of(book("b1", "书一", 89.0, null)));
        when(bookRepository.findById("b2")).thenReturn(Optional.of(book("b2", "书二", 58.0, null)));

        CartDto cart = cartService.addItem(null, "b1", 2);
        String token = cart.cartToken();
        cart = cartService.addItem(token, "b1", 1);
        cart = cartService.addItem(token, "b2", 1);

        assertEquals(2, cart.items().size());
        assertEquals(4, cart.totalQuantity());
        assertEquals(3 * 89.0 + 58.0, cart.totalPrice(), 0.001);
        assertEquals(3 * 89.0, cart.items().get(0).subtotal(), 0.001);
        assertEquals(89.0, cart.items().get(0).unitPrice(), 0.001);
        assertEquals(null, cart.items().get(0).stock());
    }

    @Test
    void updateRemoveAndClearCart() {
        when(bookRepository.findById(anyString())).thenAnswer(inv -> {
            String id = inv.getArgument(0);
            return Optional.of(book(id, "书" + id, 10.0, null));
        });
        CartDto cart = cartService.addItem(null, "b1", 1);
        String token = cart.cartToken();
        cart = cartService.updateItem(token, "b1", 3);
        assertEquals(30.0, cart.totalPrice(), 0.001);
        cart = cartService.updateItem(token, "b1", 0); // quantity <= 0 removes item
        assertTrue(cart.items().isEmpty());
        assertEquals(0.0, cart.totalPrice(), 0.001);

        cartService.addItem(token, "b2", 2);
        cart = cartService.removeItem(token, "b2");
        assertTrue(cart.items().isEmpty());
        cartService.addItem(token, "b3", 1);
        assertTrue(cartService.clear(token).items().isEmpty());
    }

    @Test
    void rejectsUnknownBookAndInvalidQuantity() {
        when(bookRepository.findById("missing")).thenReturn(Optional.empty());
        BusinessException ex = assertThrows(BusinessException.class,
                () -> cartService.addItem(null, "missing", 1));
        assertEquals(404, ex.getStatus());
        assertEquals(400, assertThrows(BusinessException.class,
                () -> cartService.addItem(null, "b1", 0)).getStatus());
    }

    @Test
    void enforcesKnownStockWhenAddingAndUpdating() {
        when(bookRepository.findById("b1")).thenReturn(Optional.of(book("b1", "算法导论", 58.0, 3)));
        BusinessException tooMany = assertThrows(BusinessException.class,
                () -> cartService.addItem(null, "b1", 4));
        assertEquals(400, tooMany.getStatus());
        assertTrue(tooMany.getMessage().contains("库存只有 3 本"));

        CartDto cart = cartService.addItem(null, "b1", 2);
        String token = cart.cartToken();
        BusinessException addTooMany = assertThrows(BusinessException.class,
                () -> cartService.addItem(token, "b1", 2));
        assertEquals(400, addTooMany.getStatus());
        assertTrue(addTooMany.getMessage().contains("库存只有 3 本"));

        BusinessException updateTooMany = assertThrows(BusinessException.class,
                () -> cartService.updateItem(token, "b1", 4));
        assertEquals(400, updateTooMany.getStatus());
        assertTrue(updateTooMany.getMessage().contains("库存只有 3 本"));
        assertEquals(2, cartService.getCart(token).items().get(0).quantity());
    }

    @Test
    void rejectsOutOfStockBookWithHumanMessage() {
        when(bookRepository.findById("b0")).thenReturn(Optional.of(book("b0", "三体", 68.0, 0)));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> cartService.addItem(null, "b0", 1));
        assertEquals(400, ex.getStatus());
        assertTrue(ex.getMessage().contains("缺货"));
    }
}
