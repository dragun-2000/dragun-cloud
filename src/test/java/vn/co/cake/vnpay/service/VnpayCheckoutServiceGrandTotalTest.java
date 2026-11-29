package vn.co.cake.vnpay.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import vn.co.cake.entity.Order;
import vn.co.cake.payment.support.CheckoutQuote;

class VnpayCheckoutServiceGrandTotalTest {

    @Test
    void vnpayChargesTheSamePayableAsCodAndVietQr() {
        Order order = new Order();
        order.setTotalAmount(new BigDecimal("180000"));
        order.setVoucherDiscount(new BigDecimal("18000"));
        order.setShippingFee(new BigDecimal("30000"));

        long payable = CheckoutQuote.payable(order);

        assertEquals(192000L, payable);
        assertEquals(BigDecimal.valueOf(payable), VnpayCheckoutService.grandTotal(order));
    }
}
