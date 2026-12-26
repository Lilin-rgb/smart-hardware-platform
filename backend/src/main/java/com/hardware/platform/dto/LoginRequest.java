package com.hardware.platform.dto;

import com.hardware.platform.common.RequestBean;
import org.springframework.validation.Errors;

public record LoginRequest(String username, String password) implements RequestBean {

    @Override
    public void validate(Errors errors) {
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            errors.reject("required", "请输入账号和密码");
        }
    }

    @Override
    public String toString() {
        return "登录请求";
    }
}
