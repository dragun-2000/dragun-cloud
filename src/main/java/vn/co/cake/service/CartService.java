package vn.co.cake.service;

import vn.co.cake.dto.OrderItem;
import vn.co.cake.exception.CommonServletException;

import java.util.List;

/**
 * Nguồn sự thật duy nhất của giỏ hàng (DB). Khách và người đã đăng nhập dùng chung một bộ thao tác.
 */
public interface CartService {

    /** Các dòng giỏ hợp lệ (bỏ sản phẩm đã xóa), giá tính lại từ sản phẩm hiện tại. */
    List<OrderItem> getItems(CartOwner owner);

    /** Tổng số lượng (hiển thị badge giỏ ở header). */
    int countItems(CartOwner owner);

    /** Cộng dồn số lượng cho variation (tối đa 30/dòng). */
    void addItem(CartOwner owner, String variationId, int quantity) throws CommonServletException;

    /** Đặt số lượng cho variation; {@code quantity <= 0} nghĩa là xóa dòng. */
    void setQuantity(CartOwner owner, String variationId, int quantity) throws CommonServletException;

    void removeItem(CartOwner owner, String variationId) throws CommonServletException;

    /** Xóa toàn bộ dòng giỏ của tài khoản (sau khi đặt hàng thành công). */
    void clearCart(Long accountId);

    /**
     * Hợp nhất giỏ khách vào giỏ tài khoản khi đăng nhập: trùng variation thì cộng dồn (tối đa 30),
     * rồi xóa giỏ khách. Chạy lại nhiều lần cho cùng kết quả.
     */
    void mergeGuestIntoAccount(String guestToken, Long accountId) throws CommonServletException;

    /** Xóa giỏ khách không hoạt động quá {@code days} ngày. */
    int purgeStaleGuestCarts(int days);
}
