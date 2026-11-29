package vn.co.cake.payment.support;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import vn.co.cake.entity.Order;

class CheckoutQuoteTest {

    @Test
    void productDiscountVoucherAndShippingShareOnePayable() {
        // Giá bán 90.000 × 2 = 180.000; voucher 10%; ship dưới ngưỡng.
        CheckoutQuote quote = CheckoutQuote.of(new BigDecimal("180000"), 10, 30000);

        assertEquals(180000L, quote.getMerchandise());
        assertEquals(18000L, quote.getVoucherDiscount());
        assertEquals(30000, quote.getShippingFee());
        assertEquals(192000L, quote.getPayable());
    }

    @Test
    void payableOnOrderUsesStoredPartsAndTreatsMissingVoucherAsZero() {
        Order order = new Order();
        order.setTotalAmount(new BigDecimal("180000"));
        order.setShippingFee(new BigDecimal("30000"));

        assertEquals(210000L, CheckoutQuote.payable(order));

        order.setVoucherDiscount(new BigDecimal("18000"));
        assertEquals(192000L, CheckoutQuote.payable(order));
    }

    @Test
    void shippingIsFreeAtThresholdAndVoucherRoundsDown() {
        CheckoutQuote atThreshold = CheckoutQuote.of(new BigDecimal("2000000"), 10, 30000);
        assertEquals(0, atThreshold.getShippingFee());
        assertEquals(200000L, atThreshold.getVoucherDiscount());
        assertEquals(1800000L, atThreshold.getPayable());

        CheckoutQuote fraction = CheckoutQuote.of(new BigDecimal("1000.5"), null, null);
        assertEquals(1001L, fraction.getMerchandise());
        assertEquals(0, fraction.getShippingFee());
        assertEquals(1001L, fraction.getPayable());
    }
}
