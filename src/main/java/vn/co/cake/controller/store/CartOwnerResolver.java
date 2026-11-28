package vn.co.cake.controller.store;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import vn.co.cake.common.BaseConst;
import vn.co.cake.security.user.UserLoginInfo;
import vn.co.cake.service.CartOwner;

import javax.servlet.http.Cookie;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Xác định chủ giỏ của request: đã đăng nhập → tài khoản; chưa → khách theo cookie {@code cart_token}.
 * Đây là nơi duy nhất đọc/ghi cookie giỏ khách.
 */
@Component
public class CartOwnerResolver {

    public static final String GUEST_COOKIE = "cart_token";
    private static final Duration GUEST_COOKIE_TTL = Duration.ofDays(30);
    private static final Pattern TOKEN_FORMAT = Pattern.compile("^[0-9a-fA-F-]{36}$");

    /** Chủ giỏ hiện có; rỗng nếu là khách chưa từng có giỏ (không tạo cookie). */
    public Optional<CartOwner> find(HttpServletRequest request) {
        Long accountId = loggedInAccountId(request);
        if (accountId != null) {
            return Optional.of(CartOwner.ofAccount(accountId));
        }
        return Optional.ofNullable(readGuestToken(request)).map(CartOwner::ofGuest);
    }

    /** Chủ giỏ để ghi; khách chưa có cookie sẽ được cấp token mới. */
    public CartOwner resolveForWrite(HttpServletRequest request, HttpServletResponse response) {
        Long accountId = loggedInAccountId(request);
        if (accountId != null) {
            return CartOwner.ofAccount(accountId);
        }
        String token = readGuestToken(request);
        if (token == null) {
            token = UUID.randomUUID().toString();
            addGuestCookie(request, response, token, GUEST_COOKIE_TTL);
        }
        return CartOwner.ofGuest(token);
    }

    public static String readGuestToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (GUEST_COOKIE.equals(cookie.getName()) && cookie.getValue() != null
                    && TOKEN_FORMAT.matcher(cookie.getValue()).matches()) {
                return cookie.getValue();
            }
        }
        return null;
    }

    public static void expireGuestCookie(HttpServletRequest request, HttpServletResponse response) {
        addGuestCookie(request, response, "", Duration.ZERO);
    }

    private static void addGuestCookie(HttpServletRequest request, HttpServletResponse response,
                                       String value, Duration maxAge) {
        ResponseCookie cookie = ResponseCookie.from(GUEST_COOKIE, value)
                .httpOnly(true)
                .secure(request.isSecure())
                .sameSite("Lax")
                .path("/")
                .maxAge(maxAge)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private static Long loggedInAccountId(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return null;
        }
        Object info = session.getAttribute(BaseConst.USER_SESSION);
        return info instanceof UserLoginInfo ? ((UserLoginInfo) info).getId() : null;
    }
}
