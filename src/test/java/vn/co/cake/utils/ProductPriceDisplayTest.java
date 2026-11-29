package vn.co.cake.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import vn.co.cake.entity.Product;
import vn.co.cake.entity.Variation;
import vn.co.cake.response.ProductResponse;

class ProductPriceDisplayTest {

    @Test
    void differentSellingPricesBecomeARange() {
        Product product = product(new BigDecimal("150000"), BigDecimal.ZERO);
        ProductResponse response = new ProductResponse(product);
        Variation low = variation(150000L, new BigDecimal("120000"), false);
        Variation high = variation(150000L, new BigDecimal("142500"), false);

        ProductPriceDisplay.apply(product, response, Arrays.asList(low, high));

        assertEquals("150,000VND", response.getPriceDisplay());
        assertEquals("120,000VND - 142,500VND", response.getDiscountPriceDisplay());
        assertTrue(response.isHasDiscount());
    }

    @Test
    void equalPricesStayASingleAmount() {
        Product product = product(new BigDecimal("600000"), new BigDecimal("5"));
        ProductResponse response = new ProductResponse(product);
        Variation first = variation(600000L, new BigDecimal("570000"), false);
        Variation deleted = variation(100000L, new BigDecimal("10000"), true);

        ProductPriceDisplay.apply(product, response, Arrays.asList(first, deleted));

        assertEquals("600,000VND", response.getPriceDisplay());
        assertEquals("570,000VND", response.getDiscountPriceDisplay());
        assertTrue(response.isHasDiscount());
    }

    @Test
    void noVariationKeepsTheProductPrice() {
        Product product = product(new BigDecimal("141000"), BigDecimal.ZERO);
        ProductResponse response = new ProductResponse(product);

        ProductPriceDisplay.apply(product, response, Arrays.asList());

        assertEquals("141,000VND", response.getPriceDisplay());
        assertEquals("141,000VND", response.getDiscountPriceDisplay());
        assertFalse(response.isHasDiscount());
    }

    private static Product product(BigDecimal price, BigDecimal discount) {
        Product product = new Product();
        product.setPrice(price);
        product.setDiscount(discount);
        product.setStockQuantity(1L);
        return product;
    }

    private static Variation variation(long retail, BigDecimal finalPrice, boolean deleted) {
        Variation variation = new Variation();
        variation.setRetailPrice(retail);
        variation.setFinalPrice(finalPrice);
        variation.setDeleted(deleted);
        return variation;
    }
}
