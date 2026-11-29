package vn.co.cake.payment.support;

import lombok.Value;
import vn.co.cake.constants.OrderConstants;
import vn.co.cake.entity.Order;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Tiền hàng, voucher và phí ship của một lần thanh toán. {@code payable} là số khách phải trả. */
@Value
public class CheckoutQuote {
    long merchandise;
    long voucherDiscount;
    int shippingFee;

    public long getPayable() {
        return merchandise - voucherDiscount + shippingFee;
    }

    /** Số phải trả của đơn đã lưu. Voucher null được coi là 0, đơn cũ không đổi. */
    public static long payable(Order order) {
        return amount(order.getTotalAmount()) - amount(order.getVoucherDiscount()) + amount(order.getShippingFee());
    }

    /**
     * @param voucherPercent phần trăm mã giảm giá, bỏ qua khi null hoặc không dương
     * @param shippingFee    phí ship cấu hình; cộng khi tiền hàng dưới ngưỡng
     */
    public static CheckoutQuote of(BigDecimal subtotal, Integer voucherPercent, Integer shippingFee) {
        long merchandise = amount(subtotal);
        long voucherDiscount = 0;
        if (voucherPercent != null && voucherPercent > 0) {
            voucherDiscount = BigDecimal.valueOf(merchandise)
                    .multiply(BigDecimal.valueOf(voucherPercent.longValue()))
                    .divide(BigDecimal.valueOf(100), 0, RoundingMode.FLOOR)
                    .longValue();
        }
        int ship = 0;
        if (shippingFee != null && merchandise < OrderConstants.FREE_SHIPPING_THRESHOLD) {
            ship = shippingFee;
        }
        return new CheckoutQuote(merchandise, voucherDiscount, ship);
    }

    private static long amount(BigDecimal value) {
        if (value == null) {
            return 0L;
        }
        return value.setScale(0, RoundingMode.HALF_UP).longValue();
    }
}
