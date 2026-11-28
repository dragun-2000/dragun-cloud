package vn.co.cake.entity;

import lombok.Getter;
import lombok.Setter;

import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.FetchType;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.JoinColumn;
import javax.persistence.ManyToOne;
import javax.persistence.Table;

/**
 * Giỏ hàng lưu trong DB. Đúng một trong hai: {@code account} (đã đăng nhập) hoặc {@code guestToken} (khách).
 * Dòng hàng nằm ở {@link CartItem}, truy vấn qua repository (không map collection để tránh dữ liệu cũ).
 */
@Getter
@Setter
@Entity
@Table(name = "carts")
public class Cart extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "cart_id")
    private long cartId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "account_id")
    private Account account;

    @Column(name = "guest_token", length = 64)
    private String guestToken;
}
