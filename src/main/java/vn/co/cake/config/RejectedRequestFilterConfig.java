package vn.co.cake.config;

import java.io.IOException;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.web.filter.OncePerRequestFilter;

import lombok.extern.slf4j.Slf4j;

/**
 * Bắt RequestRejectedException do StrictHttpFirewall ném ra (URL chứa "//", ";", "%2e"... thường do bot quét web).
 *
 * <p>Firewall chạy trong FilterChainProxy, trước DispatcherServlet nên @ControllerAdvice không bắt được và Tomcat
 * in cả stack trace dài cho mỗi request. Filter này đứng ngoài cùng: trả 400 và chỉ ghi 1 dòng log ngắn.
 * Việc chặn request vẫn do firewall thực hiện, không nới lỏng bảo mật.
 */
@Slf4j
@Configuration
public class RejectedRequestFilterConfig {

    private static final int MAX_LOG_LEN = 200;

    @Bean
    public FilterRegistrationBean<RejectedRequestFilter> rejectedRequestFilter() {
        FilterRegistrationBean<RejectedRequestFilter> bean = new FilterRegistrationBean<>(new RejectedRequestFilter());
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return bean;
    }

    static class RejectedRequestFilter extends OncePerRequestFilter {

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            try {
                chain.doFilter(request, response);
            } catch (RequestRejectedException e) {
                log.warn("[RejectedRequest] ip={} method={} uri={} reason={}", clientIp(request), request.getMethod(),
                        clean(request.getRequestURI()), clean(e.getMessage()));
                if (!response.isCommitted()) {
                    response.sendError(HttpServletResponse.SC_BAD_REQUEST);
                }
            }
        }

        private static String clientIp(HttpServletRequest request) {
            String ip = request.getHeader("CF-Connecting-IP");
            if (ip == null || ip.isEmpty()) {
                ip = request.getHeader("X-Forwarded-For");
            }
            return clean(ip != null && !ip.isEmpty() ? ip : request.getRemoteAddr());
        }

        /** Bỏ ký tự xuống dòng (chống log injection) và cắt ngắn. */
        private static String clean(String s) {
            if (s == null) {
                return "";
            }
            String out = s.replaceAll("[\\r\\n\\t]", "_");
            return out.length() > MAX_LOG_LEN ? out.substring(0, MAX_LOG_LEN) + "..." : out;
        }
    }
}
