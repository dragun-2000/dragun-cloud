package vn.co.cake.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import vn.co.cake.entity.OrderSequence;

public interface OrderSequenceRepository extends JpaRepository<OrderSequence, Long> {
    OrderSequence findFirstByDate(String date);

    /**
     * Khóa advisory theo transaction: tuần tự hóa việc sinh mã đơn (đọc max_order -> +1 -> ghi),
     * tránh trùng mã khi 2 đơn đặt cùng lúc. Tự nhả khi transaction kết thúc.
     */
    @Query(value = "select cast(pg_advisory_xact_lock(7101001) as text)", nativeQuery = true)
    String lockForCodeGeneration();
}
