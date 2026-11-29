package vn.co.cake.utils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

import vn.co.cake.entity.Product;
import vn.co.cake.entity.Variation;
import vn.co.cake.response.ProductResponse;

/** Nhãn giá cửa hàng: một mức, hoặc khoảng thấp nhất đến cao nhất khi variation khác giá. */
public final class ProductPriceDisplay {

    private ProductPriceDisplay() {
    }

    public static void apply(Product product, ProductResponse response, List<Variation> variations) {
        if (product == null || response == null || variations == null || variations.isEmpty()) {
            return;
        }
        List<BigDecimal> listPrices = new ArrayList<>();
        List<BigDecimal> sellPrices = new ArrayList<>();
        boolean discounted = false;
        for (Variation variation : variations) {
            if (variation == null || variation.isDeleted()) {
                continue;
            }
            BigDecimal list = scale(OrderPricingUtil.resolveListUnitPrice(product, variation));
            BigDecimal sell = scale(OrderPricingUtil.resolveSellingUnitPrice(product, variation));
            if (list.compareTo(BigDecimal.ZERO) <= 0 || sell.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            listPrices.add(list);
            sellPrices.add(sell);
            if (sell.compareTo(list) < 0) {
                discounted = true;
            }
        }
        if (listPrices.isEmpty()) {
            return;
        }
        response.setPriceDisplay(range(listPrices));
        response.setDiscountPriceDisplay(range(sellPrices));
        response.setHasDiscount(discounted);
    }

    private static BigDecimal scale(BigDecimal value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        return value.setScale(0, RoundingMode.HALF_UP);
    }

    private static String range(List<BigDecimal> prices) {
        BigDecimal min = prices.get(0);
        BigDecimal max = prices.get(0);
        for (BigDecimal price : prices) {
            if (price.compareTo(min) < 0) {
                min = price;
            }
            if (price.compareTo(max) > 0) {
                max = price;
            }
        }
        String low = BigDecimalUtil.formatMoney(min) + "VND";
        if (min.compareTo(max) == 0) {
            return low;
        }
        return low + " - " + BigDecimalUtil.formatMoney(max) + "VND";
    }
}
