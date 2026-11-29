package vn.co.cake.security.user;

import vn.co.cake.common.BaseConst;
import vn.co.cake.common.RequestPathConst;
import vn.co.cake.enums.Authorities;
import vn.co.cake.security.service.ContextService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import vn.co.cake.controller.store.CartOwnerResolver;
import vn.co.cake.service.AccountService;
import vn.co.cake.service.CartService;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Objects;

/**
 * SuccessHandler
 */
@Slf4j
@Component
public class UserSuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    @Value("${cake.base.url}")
    protected String baseUrl;

    /** Đường nội bộ được phép quay lại sau đăng nhập. Null nếu không hợp lệ. */
    public static String allowedPostLoginPath(String path) {
        if (path == null || !path.startsWith("/") || path.startsWith("//")
                || path.contains("\\") || path.contains("\n") || path.contains("\r") || path.contains("://")) {
            return null;
        }
        if ("/payment-detail".equals(path) || "/cart-detail".equals(path) || path.startsWith("/products")) {
            return path;
        }
        return null;
    }

    private final ContextService contextService;
    private final AccountService accountService;
    private final CartService cartService;

    public UserSuccessHandler(ContextService contextService, AccountService accountService, CartService cartService) {
        this.contextService = contextService;
        this.accountService = accountService;
        this.cartService = cartService;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request,
                                        HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        contextService.removeSecurityContextByCookie(request);

        UserDetails simpleUser = (UserDetails) authentication.getPrincipal();
        UserLoginInfo userLoginInfo = new UserLoginInfo(simpleUser);
        redirectResponse(userLoginInfo, request, response);
    }

    /**
     * Send redirect response with result checking login success or not
     */
    private void redirectResponse(UserLoginInfo userLoginInfo, HttpServletRequest request, HttpServletResponse response) throws IOException {
        request.getSession().setAttribute(BaseConst.USER_SESSION, userLoginInfo);

        String requestUrl = request.getRequestURL().toString();
        boolean validate = validate(requestUrl, userLoginInfo.getAuthority());
        
        if (!validate) {
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.sendRedirect(baseUrl + RequestPathConst.SA001_LOGIN);
        } else {
            contextService.storeSecurityContext(request);
            mergeGuestCart(request, response, userLoginInfo.getId());

            String url = baseUrl + resolvePostLoginPath(request);

            accountService.updateLoginStatus(userLoginInfo.getId(), true);

            response.setStatus(HttpStatus.OK.value());
            response.sendRedirect(url);
        }
    }
    
    /** Gộp giỏ khách (cookie) vào giỏ tài khoản; lỗi gộp không được chặn đăng nhập. */
    private void mergeGuestCart(HttpServletRequest request, HttpServletResponse response, Long accountId) {
        String guestToken = CartOwnerResolver.readGuestToken(request);
        if (guestToken == null) {
            return;
        }
        try {
            cartService.mergeGuestIntoAccount(guestToken, accountId);
            CartOwnerResolver.expireGuestCookie(request, response);
        } catch (Exception ex) {
            log.error("Cannot merge guest cart into accountId={}", accountId, ex);
        }
    }

    /** Chỉ cho phép quay lại các trang cửa hàng đã whitelist; mặc định về trang chủ. */
    private String resolvePostLoginPath(HttpServletRequest request) {
        Object target = request.getSession().getAttribute(BaseConst.POST_LOGIN_REDIRECT);
        request.getSession().removeAttribute(BaseConst.POST_LOGIN_REDIRECT);
        if (target instanceof String && allowedPostLoginPath((String) target) != null) {
            return (String) target;
        }
        return RequestPathConst.HOME;
    }

    private boolean validate(String requestUrl, Authorities authorities) {
        if (Objects.isNull(requestUrl)) {
            return false;
        }
        if (!requestUrl.contains(RequestPathConst.SA) && authorities.equals(Authorities.ROLE_USER)) {
            return false;
        }
        if (!requestUrl.contains(RequestPathConst.AM) && (authorities.equals(Authorities.ROLE_STAFF) || authorities.equals(Authorities.ROLE_ADMIN))) {
            return false;
        }
        return true;
    }
}
