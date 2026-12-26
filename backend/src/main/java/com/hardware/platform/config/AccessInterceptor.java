package com.hardware.platform.config;

import com.hardware.platform.common.BizException;
import com.hardware.platform.controller.SessionController;
import com.hardware.platform.dto.SessionVO;
import com.hardware.platform.service.OperationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

@Component
public class AccessInterceptor implements HandlerInterceptor {

    private static final String ACTOR = AccessInterceptor.class.getName() + ".actor";
    private static final String LOGIN = "/api/login";
    private static final String LOGOUT = "/api/logout";
    private static final String AUDIT = "/api/audit";
    private static final int EXPIRED_SESSION = 40102;
    private static final int ACCESS_DENIED = 40301;

    private final OperationService operations;

    public AccessInterceptor(OperationService operations) {
        this.operations = operations;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        response.setHeader("Cache-Control", "no-store");
        String route = routeOf(request);
        String method = request.getMethod();
        if (("/api/telemetry".equals(route) && "POST".equals(method)) || "/api/health".equals(route)) {
            return true;
        }
        boolean read = "GET".equals(method) || "HEAD".equals(method);
        if (!LOGIN.equals(route)) {
            SessionVO account = accountOf(request);
            // 优先检查会话，过期的写请求和读请求均返回 401。
            if (account == null) {
                throw new BizException(HttpStatus.UNAUTHORIZED, EXPIRED_SESSION, "会话已过期，请重新登录");
            }
            request.setAttribute(ACTOR, account.user());
            boolean write = !read && !LOGOUT.equals(route) && !"/api/qa".equals(route);
            if (!account.admin() && (write || AUDIT.equals(route))) {
                reject(request, "当前账号没有操作权限");
            }
        }
        if (!read && !"XMLHttpRequest".equals(request.getHeader("X-Requested-With"))) {
            reject(request, "缺少同源请求标识，请刷新页面");
        }
        return true;
    }

    private void reject(HttpServletRequest request, String reason) {
        // 在前置拦截中终止时，Spring 不会执行当前拦截器的完成回调。
        record(request, HttpStatus.FORBIDDEN.value());
        throw new BizException(HttpStatus.FORBIDDEN, ACCESS_DENIED, reason);
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        record(request, response.getStatus());
    }

    private void record(HttpServletRequest request, int status) {
        String route = routeOf(request);
        String action = switch (request.getMethod() + " " + route) {
            case "POST " + LOGIN -> "登录";
            case "POST " + LOGOUT -> "退出登录";
            case "POST /api/devices" -> "新增设备";
            case "PUT /api/devices/{deviceId}" -> "编辑设备";
            case "DELETE /api/devices/{deviceId}" -> "删除设备";
            case "PUT /api/devices/{deviceId}/thresholds" -> "修改阈值";
            case "DELETE /api/devices/{deviceId}/thresholds" -> "恢复默认阈值";
            case "POST /api/alerts/{id}/ack" -> "确认告警";
            case "POST /api/alerts/{id}/resolve" -> "解决告警";
            case "GET /api/devices/{deviceId}/export.xlsx" -> "导出数据";
            default -> null;
        };
        if (action == null) {
            return;
        }
        String actor = (String) request.getAttribute(ACTOR);
        if (LOGIN.equals(route) && status == HttpStatus.OK.value()) {
            SessionVO account = accountOf(request);
            actor = account == null ? null : account.user();
        }
        operations.record(actor == null ? "未登录" : actor, action, request.getRequestURI(), status);
    }

    private static SessionVO accountOf(HttpServletRequest request) {
        var session = request.getSession(false);
        return session == null ? null : (SessionVO) session.getAttribute(SessionController.ACCOUNT);
    }

    private static String routeOf(HttpServletRequest request) {
        return (String) request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    }
}
