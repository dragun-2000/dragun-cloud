package vn.co.cake.controller.store;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.co.cake.dto.CartSummary;
import vn.co.cake.exception.CommonServletException;
import vn.co.cake.response.CommonResponse;
import vn.co.cake.service.CartOwner;
import vn.co.cake.service.CartService;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.Collections;

/**
 * API giỏ hàng duy nhất cho khách và người đã đăng nhập. Mọi thao tác trả lại giỏ hiện tại
 * để client chỉ cần render lại theo dữ liệu server.
 */
@Slf4j
@RestController
@RequestMapping("/api/cart")
public class CartApiController {

    private final CartService cartService;
    private final CartOwnerResolver ownerResolver;

    public CartApiController(CartService cartService, CartOwnerResolver ownerResolver) {
        this.cartService = cartService;
        this.ownerResolver = ownerResolver;
    }

    @GetMapping
    public CartSummary get(HttpServletRequest request) {
        return ownerResolver.find(request)
                .map(owner -> CartSummary.of(cartService.getItems(owner)))
                .orElseGet(() -> CartSummary.of(Collections.emptyList()));
    }

    @PostMapping("/items")
    public ResponseEntity<?> add(@RequestBody LineRequest body, HttpServletRequest request, HttpServletResponse response) {
        if (!ownerResolver.find(request).filter(CartOwner::isAccount).isPresent()) {
            return error(HttpStatus.UNAUTHORIZED, "Vui lòng đăng nhập để thêm vào giỏ hàng.");
        }
        return mutate(request, response, owner -> cartService.addItem(owner, body.getVariationId(), body.getQuantity()));
    }

    @PutMapping("/items/{variationId}")
    public ResponseEntity<?> setQuantity(@PathVariable String variationId, @RequestBody LineRequest body,
                                         HttpServletRequest request, HttpServletResponse response) {
        return mutate(request, response, owner -> cartService.setQuantity(owner, variationId, body.getQuantity()));
    }

    @DeleteMapping("/items/{variationId}")
    public ResponseEntity<?> remove(@PathVariable String variationId,
                                    HttpServletRequest request, HttpServletResponse response) {
        return mutate(request, response, owner -> cartService.removeItem(owner, variationId));
    }

    private ResponseEntity<?> mutate(HttpServletRequest request, HttpServletResponse response, CartAction action) {
        CartOwner owner = ownerResolver.resolveForWrite(request, response);
        try {
            action.run(owner);
            return ResponseEntity.ok(CartSummary.of(cartService.getItems(owner)));
        } catch (CommonServletException ex) {
            return error(HttpStatus.BAD_REQUEST, ex.getMessage());
        } catch (Exception ex) {
            log.error("Cart update failed", ex);
            return error(HttpStatus.INTERNAL_SERVER_ERROR, "Không thể cập nhật giỏ hàng. Vui lòng thử lại.");
        }
    }

    private static ResponseEntity<CommonResponse> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(CommonResponse.builder()
                .result(status.getReasonPhrase())
                .message(message)
                .build());
    }

    @FunctionalInterface
    private interface CartAction {
        void run(CartOwner owner) throws Exception;
    }

    @Data
    public static class LineRequest {
        private String variationId;
        private int quantity;
    }
}
