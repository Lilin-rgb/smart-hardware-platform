package com.hardware.platform.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.validation.Validator;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AccessInterceptor access;

    public WebConfig(AccessInterceptor access) {
        this.access = access;
    }

    @Override
    public Validator getValidator() {
        return new RequestValidator();
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 页面通过同源代理访问，禁止通配跨域放行自定义请求头。
        registry.addInterceptor(access).addPathPatterns("/api/**");
    }
}
