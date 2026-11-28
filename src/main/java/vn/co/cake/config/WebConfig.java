package vn.co.cake.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.co.cake.controller.store.CartBadgeInterceptor;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.i18n.LocaleChangeInterceptor;
import org.springframework.web.servlet.i18n.SessionLocaleResolver;

import java.util.Locale;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final CartBadgeInterceptor cartBadgeInterceptor;

    public WebConfig(CartBadgeInterceptor cartBadgeInterceptor) {
        this.cartBadgeInterceptor = cartBadgeInterceptor;
    }

    @Bean
    public LocaleResolver localeResolver() {
        SessionLocaleResolver resolver = new SessionLocaleResolver();
        resolver.setDefaultLocale(Locale.ENGLISH);
        return resolver;
    }

    @Bean
    public LocaleChangeInterceptor localeChangeInterceptor() {
        LocaleChangeInterceptor interceptor = new LocaleChangeInterceptor();
        interceptor.setParamName("lang");
        return interceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(localeChangeInterceptor());
        registry.addInterceptor(cartBadgeInterceptor).excludePathPatterns("/api/**", "/AM/**");
        // Trang/API theo từng người dùng: cấm Cloudflare/trình duyệt cache (giỏ hàng, thanh toán, trạng thái đơn).
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                response.setHeader("Cache-Control", "no-store, no-cache, must-revalidate, max-age=0");
                response.setHeader("Pragma", "no-cache");
                return true;
            }
        }).addPathPatterns("/cart-detail", "/api/cart/**",
                "/payment-detail", "/payment/**", "/api/payment/**", "/api/vnpay/**",
                "/order-history", "/vnpay/**", "/SA/**");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOrigins(
                        "http://localhost:5173",
                        "https://www.phodem.click",
                        "https://dragun.cloud",
                        "https://debase.vn",
                        "https://thiyen.vn",
                        "https://botnguhacmeden.thiyen.vn",
                        "https://botngusachongdau.thiyen.vn"
                )
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/external-images/**")
                .addResourceLocations("file:/C:/data/external-images/")
                // Cache static file 30 ngày
                .setCachePeriod(2592000); // 30 * 24 * 60 * 60

        // Các static khác (JS, CSS, fonts, ...) lấy từ classpath
        registry.addResourceHandler("/**")
                .addResourceLocations("classpath:/static/");
    }
}