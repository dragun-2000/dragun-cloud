package vn.co.cake.service;

/**
 * Chủ sở hữu giỏ hàng: tài khoản đã đăng nhập HOẶC khách (cookie {@code cart_token}).
 * Mọi thao tác giỏ đều đi qua đối tượng này, không còn giỏ nằm trong HttpSession.
 */
public final class CartOwner {

    private final Long accountId;
    private final String guestToken;

    private CartOwner(Long accountId, String guestToken) {
        this.accountId = accountId;
        this.guestToken = guestToken;
    }

    public static CartOwner ofAccount(Long accountId) {
        return new CartOwner(accountId, null);
    }

    public static CartOwner ofGuest(String guestToken) {
        return new CartOwner(null, guestToken);
    }

    public boolean isAccount() {
        return accountId != null;
    }

    public Long getAccountId() {
        return accountId;
    }

    public String getGuestToken() {
        return guestToken;
    }

    /** Khóa advisory theo chủ giỏ: tuần tự hóa mọi thay đổi giỏ của cùng một chủ. */
    public String lockKey() {
        return isAccount() ? "cart:acc:" + accountId : "cart:guest:" + guestToken;
    }
}
