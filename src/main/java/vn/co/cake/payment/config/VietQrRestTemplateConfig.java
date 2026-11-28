package vn.co.cake.payment.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

@Configuration
public class VietQrRestTemplateConfig {

    @Bean("vietQrRestTemplate")
    public RestTemplate vietQrRestTemplate() {
        // Bắt buộc có timeout: gọi VietQR nằm trong transaction giữ khóa kho + connection DB.
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        factory.setReadTimeout(15_000);
        return new RestTemplate(factory);
    }
}
