package vn.co.cake.dto;

import lombok.Value;

import java.math.BigDecimal;
import java.util.List;

/** Phản hồi chuẩn của /api/cart: server là nguồn sự thật, client chỉ render lại. */
@Value
public class CartSummary {
    List<OrderItem> items;
    int totalQuantity;
    BigDecimal subtotal;

    public static CartSummary of(List<OrderItem> items) {
        int quantity = 0;
        BigDecimal subtotal = BigDecimal.ZERO;
        for (OrderItem item : items) {
            quantity += item.getQuantity();
            subtotal = subtotal.add(item.getPrice().multiply(BigDecimal.valueOf(item.getQuantity())));
        }
        return new CartSummary(items, quantity, subtotal);
    }
}
