package vn.co.cake.controller.store;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;
import vn.co.cake.service.CartService;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * Gắn số lượng giỏ ({@code totalCartItems}) vào mọi trang render view để header luôn đúng,
 * thay cho việc từng controller tự tính từ session.
 */
@Slf4j
@Component
public class CartBadgeInterceptor implements HandlerInterceptor {

    private final CartService cartService;
    private final CartOwnerResolver ownerResolver;

    public CartBadgeInterceptor(CartService cartService, CartOwnerResolver ownerResolver) {
        this.cartService = cartService;
        this.ownerResolver = ownerResolver;
    }

    @Override
    public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler,
                           ModelAndView modelAndView) {
        if (modelAndView == null || !modelAndView.hasView() || modelAndView.getViewName() == null
                || modelAndView.getViewName().startsWith("redirect:")
                || modelAndView.getViewName().startsWith("forward:")) {
            return;
        }
        int total = 0;
        try {
            total = ownerResolver.find(request).map(cartService::countItems).orElse(0);
        } catch (Exception ex) {
            log.warn("Cannot count cart items: {}", ex.getMessage());
        }
        modelAndView.addObject("totalCartItems", total);
    }
}
