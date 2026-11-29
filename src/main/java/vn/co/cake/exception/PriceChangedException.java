package vn.co.cake.exception;

/** Tiền hàng khách đang thấy không còn khớp giá trên server. */
public class PriceChangedException extends CommonServletException {

    public PriceChangedException() {
        super("Giá đơn hàng đã thay đổi. Vui lòng tải lại trang thanh toán.");
    }
}
