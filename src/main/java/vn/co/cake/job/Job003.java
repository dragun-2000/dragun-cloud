package vn.co.cake.job;

import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;

import lombok.extern.slf4j.Slf4j;
import vn.co.cake.service.external.PancakePosService;

/**
 * Đồng bộ trạng thái / tracking từ Pancake POS vào bảng orders mỗi giờ (màn admin).
 * Chỉ đơn đã có trạng thái Pancake còn mở (Mới, Đã xác nhận, Đã gửi hàng, Đang đóng hàng, Chờ chuyển hàng).
 * Lịch sử khách tự refresh khi mở /order-history.
 */
@Component
@Slf4j
public class Job003 {

    private final PancakePosService pancakePosService;

    public Job003(PancakePosService pancakePosService) {
        this.pancakePosService = pancakePosService;
    }

    @Scheduled(cron = "0 0 * * * ?")
    public void syncOrdersFromPancake() {
        log.info("Job003: Bắt đầu đồng bộ Pancake cho đơn còn trạng thái Pancake mở");
        try {
            int synced = pancakePosService.syncOrdersFromPancakeHourly();
            log.info("Job003: Hoàn tất đồng bộ Pancake, đã ghi {} đơn", synced);
        } catch (Exception e) {
            log.error("Job003: Lỗi đồng bộ Pancake: {}", e.getMessage(), e);
        }
    }
}
