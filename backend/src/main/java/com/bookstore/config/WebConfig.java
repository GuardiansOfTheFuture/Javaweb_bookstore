package com.bookstore.config;

import java.util.Arrays;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {
    private final AuthInterceptor authInterceptor;
    private final String corsOrigins;

    public WebConfig(AuthInterceptor authInterceptor,
                     @Value("${bookstore.cors-origins:http://localhost:5173,http://127.0.0.1:5173}")
                     String corsOrigins) {
        this.authInterceptor = authInterceptor;
        this.corsOrigins = corsOrigins;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor).addPathPatterns("/api/**");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        String[] origins = Arrays.stream(corsOrigins.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).toArray(String[]::new);
        registry.addMapping("/api/**")
                .allowedOrigins(origins)
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("Authorization", "Content-Type", "X-Cart-Token", "Idempotency-Key")
                .exposedHeaders("Content-Disposition", "X-Export-Truncated")
                .allowCredentials(true)
                .maxAge(3600);
    }
}
