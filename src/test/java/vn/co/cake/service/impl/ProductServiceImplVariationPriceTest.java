package vn.co.cake.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import vn.co.cake.controller.external.dto.VariationResponse;
import vn.co.cake.entity.Product;
import vn.co.cake.entity.Variation;
import vn.co.cake.exception.CommonServletException;
import vn.co.cake.repository.ProductRepository;
import vn.co.cake.repository.VariationRepository;
import vn.co.cake.request.VariationDiscountUpdateRequest;
import vn.co.cake.service.external.PancakePosService;
import vn.co.cake.utils.OrderPricingUtil;

@ExtendWith(MockitoExtension.class)
class ProductServiceImplVariationPriceTest {

    @Mock
    private ProductRepository productRepository;
    @Mock
    private PancakePosService pancakePosService;
    @Mock
    private VariationRepository variationRepository;

    @Test
    void syncKeepsEachVariationPercentAndLeavesProductPriceToTheExistingUpdate() throws Exception {
        Product product = new Product();
        product.setProductPancakeId("p1");
        product.setPrice(new BigDecimal("100000"));
        product.setDiscount(new BigDecimal("4"));
        product.setFinalPrice(new BigDecimal("96000"));

        Variation small = stored("s", "4");
        Variation medium = stored("m", "10");
        when(productRepository.findAll()).thenReturn(Collections.singletonList(product));
        when(variationRepository.findAll()).thenReturn(Arrays.asList(small, medium));

        service().syncProductPancake(new LinkedHashSet<>(Arrays.asList(
                pancake("s", 110000L),
                pancake("m", 150000L))));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Variation>> saved = ArgumentCaptor.forClass(List.class);
        verify(variationRepository).saveAll(saved.capture());
        Variation savedSmall = saved.getValue().get(0);
        Variation savedMedium = saved.getValue().get(1);
        assertEquals(110000L, savedSmall.getRetailPrice());
        assertEquals(new BigDecimal("4"), savedSmall.getDiscount());
        assertEquals(new BigDecimal("105600"), savedSmall.getFinalPrice());
        assertEquals(150000L, savedMedium.getRetailPrice());
        assertEquals(new BigDecimal("10"), savedMedium.getDiscount());
        assertEquals(new BigDecimal("135000"), savedMedium.getFinalPrice());
        assertEquals(new BigDecimal("110000"), product.getPrice());
        assertEquals(new BigDecimal("4"), product.getDiscount());
    }

    @Test
    void variationDiscountDoesNotRewriteTheProductPrice() throws Exception {
        Product product = new Product();
        product.setPrice(new BigDecimal("100000"));
        product.setDiscount(new BigDecimal("4"));
        product.setFinalPrice(new BigDecimal("96000"));
        Variation small = stored("s", "0");
        small.setId(1L);
        small.setRetailPrice(100000L);
        when(variationRepository.findAllById(Collections.singletonList(1L))).thenReturn(Collections.singletonList(small));

        service().updateVariationsDiscount(Collections.singletonList(1L), new BigDecimal("10"));

        assertEquals(new BigDecimal("90000"), small.getFinalPrice());
        assertEquals(new BigDecimal("100000"), product.getPrice());
        assertEquals(new BigDecimal("96000"), product.getFinalPrice());
    }

    @Test
    void productDiscountWritesTheSamePercentOntoEveryVariationAndCheckoutUsesThatVariation() throws Exception {
        Product product = new Product();
        product.setId(7L);
        product.setProductPancakeId("p1");
        product.setPrice(new BigDecimal("200000"));
        product.setDiscount(new BigDecimal("4"));
        product.setFinalPrice(new BigDecimal("192000"));
        Variation small = stored("s", "0");
        small.setPancakeProductId("p1");
        small.setRetailPrice(100000L);
        Variation blank = stored("blank", "0");
        blank.setPancakeProductId("p1");
        when(productRepository.findAllByIdIn(Collections.singletonList(7L))).thenReturn(Collections.singletonList(product));
        when(variationRepository.findAllByPancakeProductIdIn(Collections.singletonList("p1")))
                .thenReturn(Arrays.asList(small, blank));

        service().updateProductsDiscount(Collections.singletonList(7L), new BigDecimal("10"));

        assertEquals(new BigDecimal("180000"), product.getFinalPrice());
        assertEquals(new BigDecimal("90000"), small.getFinalPrice());
        assertNull(blank.getFinalPrice());
        assertEquals(new BigDecimal("90000"), OrderPricingUtil.resolveSellingUnitPrice(product, small));
    }

    @Test
    void detailDiscountChangesOnlyTheChosenVariation() throws Exception {
        Product product = new Product();
        product.setId(7L);
        product.setProductPancakeId("p1");
        product.setPrice(new BigDecimal("200000"));
        product.setDiscount(new BigDecimal("10"));
        product.setFinalPrice(new BigDecimal("180000"));
        Variation small = stored("s", "10");
        small.setId(1L);
        small.setPancakeProductId("p1");
        small.setRetailPrice(100000L);
        small.setFinalPrice(new BigDecimal("90000"));
        Variation other = stored("other", "10");
        other.setId(2L);
        other.setPancakeProductId("other-product");
        when(productRepository.findFirstByIdAndDeletedIsFalse(7L)).thenReturn(product);
        when(variationRepository.findAllById(Collections.singletonList(1L))).thenReturn(Collections.singletonList(small));

        VariationDiscountUpdateRequest.Line line = new VariationDiscountUpdateRequest.Line();
        line.setVariationId(1L);
        line.setDiscount(new BigDecimal("4"));
        service().updateProductVariationsDiscount(7L, Collections.singletonList(line));

        assertEquals(new BigDecimal("96000"), small.getFinalPrice());
        assertEquals(new BigDecimal("180000"), product.getFinalPrice());
        assertEquals(new BigDecimal("96000"), OrderPricingUtil.resolveSellingUnitPrice(product, small));

        other.setRetailPrice(100000L);
        VariationDiscountUpdateRequest.Line foreign = new VariationDiscountUpdateRequest.Line();
        foreign.setVariationId(2L);
        foreign.setDiscount(new BigDecimal("4"));
        when(variationRepository.findAllById(Collections.singletonList(2L))).thenReturn(Collections.singletonList(other));
        assertThrows(CommonServletException.class,
                () -> service().updateProductVariationsDiscount(7L, Collections.singletonList(foreign)));
    }

    @Test
    void resetClearsVariationPercentAndRestoresListPrice() {
        Variation small = stored("s", "10");
        small.setRetailPrice(100000L);
        small.setFinalPrice(new BigDecimal("90000"));
        Variation blank = stored("blank", "10");
        when(productRepository.findAll()).thenReturn(Collections.emptyList());
        when(variationRepository.findAll()).thenReturn(Arrays.asList(small, blank));

        service().resetProductDiscountPrice();

        assertEquals(BigDecimal.ZERO, small.getDiscount());
        assertEquals(new BigDecimal("100000"), small.getFinalPrice());
        assertEquals(BigDecimal.ZERO, blank.getDiscount());
        assertNull(blank.getFinalPrice());
    }

    private ProductServiceImpl service() {
        return new ProductServiceImpl(productRepository, pancakePosService, variationRepository);
    }

    private static Variation stored(String variationId, String discount) {
        Variation variation = new Variation();
        variation.setVariationId(variationId);
        variation.setDiscount(new BigDecimal(discount));
        return variation;
    }

    private static VariationResponse pancake(String id, long retail) {
        VariationResponse.Product pancakeProduct = new VariationResponse.Product();
        pancakeProduct.setDisplay_id("CODE");
        pancakeProduct.setName("Ao dai");
        VariationResponse response = new VariationResponse();
        response.setId(id);
        response.setProduct_id("p1");
        response.setProduct(pancakeProduct);
        response.setDisplay_id(id);
        response.setRetail_price(retail);
        response.setRemain_quantity(1L);
        response.setFields(Collections.emptyList());
        response.setVariations_warehouses(Collections.emptyList());
        response.setImages(Collections.emptyList());
        return response;
    }
}
