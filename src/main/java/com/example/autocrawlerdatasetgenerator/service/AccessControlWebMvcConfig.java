package com.example.autocrawlerdatasetgenerator.service;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class AccessControlWebMvcConfig implements WebMvcConfigurer {
    private final AccessControlInterceptor accessControlInterceptor;

    public AccessControlWebMvcConfig(AccessControlInterceptor accessControlInterceptor) {
        this.accessControlInterceptor = accessControlInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(accessControlInterceptor)
                .addPathPatterns("/datasets", "/datasets/**", "/exports/**");
    }
}
