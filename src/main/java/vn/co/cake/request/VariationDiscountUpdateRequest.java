package vn.co.cake.request;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
public class VariationDiscountUpdateRequest {
    private List<Line> variations;

    @Data
    public static class Line {
        private Long variationId;
        private BigDecimal discount;
    }
}
