package vn.co.cake.payment.support;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import vn.co.cake.constants.OrderConstants;
import vn.co.cake.dto.OrderItem;
import vn.co.cake.entity.Voucher;
import vn.co.cake.payment.PaymentConstants;
import vn.co.cake.repository.VoucherRepository;
import vn.co.cake.service.OrderService;

@Component
public class PaymentOrderTotalCalculator {

    private final OrderService orderService;
    private final VoucherRepository voucherRepository;

    public PaymentOrderTotalCalculator(OrderService orderService, VoucherRepository voucherRepository) {
        this.orderService = orderService;
        this.voucherRepository = voucherRepository;
    }

    public CheckoutQuote quote(List<OrderItem> orderItems, String voucherCode) {
        BigDecimal subtotal = orderService.calculateItemsSubtotal(orderItems);
        return CheckoutQuote.of(subtotal, voucherPercent(voucherCode), shippingFeeAmount());
    }

    public long calculateGrandTotalVnd(List<OrderItem> orderItems, String voucherCode) {
        return quote(orderItems, voucherCode).getPayable();
    }

    public boolean isCodAllowed(List<OrderItem> orderItems, String voucherCode) {
        return calculateGrandTotalVnd(orderItems, voucherCode) <= PaymentConstants.COD_MAX_ORDER_TOTAL_VND;
    }

    private Integer voucherPercent(String voucherCode) {
        if (!StringUtils.hasText(voucherCode)) {
            return null;
        }
        Voucher voucher = voucherRepository.findFirstByCodeAndDeletedIsFalse(voucherCode.trim());
        return voucher == null ? null : voucher.getDiscountPercent();
    }

    private Integer shippingFeeAmount() {
        Voucher shippingFeeVoucher = voucherRepository.findFirstByCodeAndDeletedIsFalse(
                OrderConstants.VOUCHER_SHIPPING_FEE);
        return shippingFeeVoucher == null ? null : shippingFeeVoucher.getShippingFee();
    }
}
