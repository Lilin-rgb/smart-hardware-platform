package com.hardware.platform.controller;

import com.hardware.platform.common.ApiResponse;
import com.hardware.platform.dto.LoginRequest;
import com.hardware.platform.dto.SessionVO;
import com.hardware.platform.service.SessionService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

@RestController
@RequestMapping("/api")
public class SessionController {

    public static final String ACCOUNT = "account";
    private final SessionService sessions;

    public SessionController(SessionService sessions) {
        this.sessions = sessions;
    }

    @PostMapping("/login")
    public ApiResponse<SessionVO> login(@Validated @RequestBody LoginRequest request, HttpServletRequest http) {
        SessionVO account = sessions.authenticate(request);
        // 换账号后不复用旧会话标识。
        if (http.getSession(false) != null) {
            http.getSession(false).invalidate();
        }
        http.getSession().setAttribute(ACCOUNT, account);
        return ApiResponse.ok(account);
    }

    @GetMapping("/session")
    public ApiResponse<SessionVO> current(@SessionAttribute(ACCOUNT) SessionVO account) {
        return ApiResponse.ok(account);
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(HttpServletRequest http) {
        http.getSession(false).invalidate();
        return ApiResponse.ok();
    }
}
