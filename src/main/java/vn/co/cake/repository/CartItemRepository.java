package vn.co.cake.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import vn.co.cake.entity.CartItem;

import java.util.List;

public interface CartItemRepository extends JpaRepository<CartItem, Long> {

    @Query("select ci from CartItem ci join fetch ci.variation where ci.cart.cartId = :cartId order by ci.id")
    List<CartItem> findAllWithVariation(@Param("cartId") long cartId);

    @Query("select ci from CartItem ci where ci.cart.cartId = :cartId and ci.variation.id = :variationPk")
    CartItem findLine(@Param("cartId") long cartId, @Param("variationPk") long variationPk);

    @Query("select coalesce(sum(ci.quantity), 0) from CartItem ci where ci.cart.account.id = :accountId")
    long sumQuantityByAccount(@Param("accountId") Long accountId);

    @Query("select coalesce(sum(ci.quantity), 0) from CartItem ci where ci.cart.guestToken = :guestToken")
    long sumQuantityByGuest(@Param("guestToken") String guestToken);

    @Modifying
    @Query("delete from CartItem ci where ci.cart.cartId = :cartId")
    int deleteAllByCartId(@Param("cartId") long cartId);
}
