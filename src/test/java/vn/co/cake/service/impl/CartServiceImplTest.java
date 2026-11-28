package vn.co.cake.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import vn.co.cake.dto.CartSummary;
import vn.co.cake.dto.OrderItem;
import vn.co.cake.entity.Cart;
import vn.co.cake.entity.CartItem;
import vn.co.cake.entity.Product;
import vn.co.cake.entity.Variation;
import vn.co.cake.exception.CommonServletException;
import vn.co.cake.repository.AccountRepository;
import vn.co.cake.repository.CartItemRepository;
import vn.co.cake.repository.CartRepository;
import vn.co.cake.repository.ProductRepository;
import vn.co.cake.repository.VariationRepository;
import vn.co.cake.service.CartOwner;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CartServiceImplTest {

    @Mock CartRepository cartRepository;
    @Mock CartItemRepository cartItemRepository;
    @Mock AccountRepository accountRepository;
    @Mock ProductRepository productRepository;
    @Mock VariationRepository variationRepository;

    CartServiceImpl service;
    Variation variation;
    Cart cart;

    @BeforeEach
    void setUp() {
        service = new CartServiceImpl(cartRepository, cartItemRepository, accountRepository,
                productRepository, variationRepository);
        variation = new Variation();
        variation.setId(10L);
        variation.setVariationId("V1");
        variation.setPancakeProductId("P1");
        cart = new Cart();
        cart.setCartId(5L);
        lenient().when(variationRepository.findFirstByVariationId("V1")).thenReturn(variation);
        lenient().when(productRepository.findFirstByProductPancakeIdAndDeletedIsFalse("P1")).thenReturn(new Product());
        lenient().when(cartRepository.findFirstByGuestToken("tok")).thenReturn(cart);
        lenient().when(cartRepository.save(any(Cart.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private static CartItem line(Variation v, int quantity) {
        CartItem item = new CartItem();
        item.setVariation(v);
        item.setQuantity(quantity);
        return item;
    }

    @Test
    void addItemAccumulatesQuantityOnExistingLine() throws Exception {
        CartItem existing = line(variation, 2);
        when(cartItemRepository.findLine(5L, 10L)).thenReturn(existing);

        service.addItem(CartOwner.ofGuest("tok"), "V1", 1);

        assertEquals(3, existing.getQuantity());
        verify(cartItemRepository).save(existing);
    }

    @Test
    void addItemClampsToMaximumQuantity() throws Exception {
        CartItem existing = line(variation, 29);
        when(cartItemRepository.findLine(5L, 10L)).thenReturn(existing);

        service.addItem(CartOwner.ofGuest("tok"), "V1", 5);

        assertEquals(CartServiceImpl.MAX_QUANTITY, existing.getQuantity());
    }

    @Test
    void addItemRejectsUnknownVariationWithoutTouchingCart() {
        assertThrows(CommonServletException.class, () -> service.addItem(CartOwner.ofGuest("tok"), "NOPE", 1));
        verify(cartItemRepository, never()).save(any());
    }

    @Test
    void setQuantityZeroRemovesLine() throws Exception {
        CartItem existing = line(variation, 2);
        when(cartItemRepository.findLine(5L, 10L)).thenReturn(existing);

        service.setQuantity(CartOwner.ofGuest("tok"), "V1", 0);

        verify(cartItemRepository).delete(existing);
    }

    @Test
    void mergeSumsDuplicatesMovesOthersAndDeletesGuestCart() throws Exception {
        Variation other = new Variation();
        other.setId(11L);
        Cart accountCart = new Cart();
        accountCart.setCartId(7L);
        when(cartRepository.findFirstByAccountIdOrderByCartIdAsc(1L)).thenReturn(accountCart);

        CartItem guestDup = line(variation, 20);
        guestDup.setCart(cart);
        CartItem guestOther = line(other, 1);
        guestOther.setCart(cart);
        when(cartItemRepository.findAllWithVariation(5L)).thenReturn(Arrays.asList(guestDup, guestOther));
        CartItem accountDup = line(variation, 15);
        when(cartItemRepository.findLine(7L, 10L)).thenReturn(accountDup);
        when(cartItemRepository.findLine(7L, 11L)).thenReturn(null);

        service.mergeGuestIntoAccount("tok", 1L);

        assertEquals(CartServiceImpl.MAX_QUANTITY, accountDup.getQuantity());
        verify(cartItemRepository).delete(guestDup);
        assertEquals(accountCart, guestOther.getCart());
        verify(cartRepository).delete(cart);
    }

    @Test
    void mergeIsNoopWhenGuestCartMissing() throws Exception {
        when(cartRepository.findFirstByGuestToken("gone")).thenReturn(null);

        service.mergeGuestIntoAccount("gone", 1L);

        verify(cartRepository, never()).delete(any(Cart.class));
        verify(cartItemRepository, never()).findAllWithVariation(anyLong());
    }

    @Test
    void summaryTotalsQuantityAndSubtotal() {
        OrderItem a = new OrderItem();
        a.setQuantity(2);
        a.setPrice(new BigDecimal("100000"));
        OrderItem b = new OrderItem();
        b.setQuantity(1);
        b.setPrice(new BigDecimal("50000"));

        CartSummary summary = CartSummary.of(Arrays.asList(a, b));

        assertEquals(3, summary.getTotalQuantity());
        assertEquals(new BigDecimal("250000"), summary.getSubtotal());
        assertEquals(0, CartSummary.of(Collections.emptyList()).getTotalQuantity());
    }
}
