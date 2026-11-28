package vn.co.cake.job;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.co.cake.service.CartService;

/** Hằng ngày 03:00: xóa giỏ khách (chưa đăng nhập) không hoạt động quá 30 ngày. */
@Component
@Slf4j
public class Job005 {

    private static final int GUEST_CART_TTL_DAYS = 30;

    private final CartService cartService;

    public Job005(CartService cartService) {
        this.cartService = cartService;
    }

    @Scheduled(cron = "0 0 3 * * ?")
    public void purgeStaleGuestCarts() {
        int removed = cartService.purgeStaleGuestCarts(GUEST_CART_TTL_DAYS);
        log.info("Job005: purged {} stale guest cart(s)", removed);
    }
}
