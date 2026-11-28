package vn.co.cake.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.co.cake.entity.Cart;

import java.util.Date;

public interface CartRepository extends JpaRepository<Cart, Long> {

    Cart findFirstByAccountIdOrderByCartIdAsc(Long accountId);

    Cart findFirstByGuestToken(String guestToken);

    /** Khóa advisory theo transaction cho một chủ giỏ; tự nhả khi commit/rollback. */
    @Query(value = "select cast(pg_advisory_xact_lock(hashtext(:key)) as text)", nativeQuery = true)
    String lockOwner(@Param("key") String key);

    @Modifying
    @Query("delete from CartItem ci where ci.cart.cartId in "
            + "(select c.cartId from Cart c where c.account is null and c.updated < :before)")
    int deleteItemsOfStaleGuestCarts(@Param("before") Date before);

    @Modifying
    @Query("delete from Cart c where c.account is null and c.updated < :before")
    int deleteStaleGuestCarts(@Param("before") Date before);
}
