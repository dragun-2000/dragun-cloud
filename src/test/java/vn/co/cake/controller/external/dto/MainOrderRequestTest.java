package vn.co.cake.controller.external.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Collections;

import org.junit.jupiter.api.Test;

import vn.co.cake.entity.Order;
import vn.co.cake.entity.OrderItem;
import vn.co.cake.entity.PancakeProperties;
import vn.co.cake.entity.Variation;
import vn.co.cake.entity.Warehouse;

class MainOrderRequestTest {

    @Test
    void pancakeDiscountIsProductOnTheLineAndVoucherOnTheOrder() {
        Variation variation = new Variation();
        variation.setVariationId("var-1");
        variation.setPancakeProductId("prod-1");
        variation.setDisplayId("SP01");
        variation.setName("Ao dai");
        variation.setRetailPrice(100000L);

        OrderItem line = new OrderItem();
        line.setVariation(variation);
        line.setPrice(new BigDecimal("100000"));
        line.setFinalPrice(new BigDecimal("90000"));
        line.setDiscountPrice(new BigDecimal("10000"));
        line.setQuantity(2);

        Order order = new Order();
        order.setFullName("An");
        order.setPhone("0900000000");
        order.setShippingFee(new BigDecimal("30000"));
        order.setVoucherDiscount(new BigDecimal("18000"));
        order.setCode("DH01");

        MainOrderRequest request = new MainOrderRequest(order, properties(), warehouse(), Collections.singletonList(line));

        assertEquals(18000, request.getDiscount());
        assertEquals(30000, request.getShipping_fee());
        assertFalse(request.is_free_shipping());
        assertEquals(10000, request.getItems().get(0).getDiscount_each_product());
        assertFalse(request.getItems().get(0).is_discount_percent());
        assertEquals(100000, request.getItems().get(0).getVariation_info().getRetail_price());
    }

    @Test
    void freeShippingFlagFollowsZeroFee() {
        Order order = new Order();
        order.setShippingFee(BigDecimal.ZERO);
        order.setVoucherDiscount(BigDecimal.ZERO);

        MainOrderRequest request = new MainOrderRequest(order, properties(), warehouse(), Collections.emptyList());

        assertTrue(request.is_free_shipping());
        assertEquals(0, request.getShipping_fee());
        assertEquals(0, request.getDiscount());
    }

    private static PancakeProperties properties() {
        PancakeProperties properties = new PancakeProperties();
        properties.setShopId("12");
        properties.setPageId("page");
        properties.setSellerId("seller");
        properties.setWarehouseId("wh");
        return properties;
    }

    private static Warehouse warehouse() {
        Warehouse warehouse = new Warehouse();
        warehouse.setDistrictId("d");
        warehouse.setFullAddress("addr");
        warehouse.setName("Kho");
        warehouse.setPhoneNumber("090");
        warehouse.setProvinceId("p");
        return warehouse;
    }
}
