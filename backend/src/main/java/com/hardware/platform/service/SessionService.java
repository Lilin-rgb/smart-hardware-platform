package com.hardware.platform.service;

import com.hardware.platform.common.BizException;
import com.hardware.platform.dto.LoginRequest;
import com.hardware.platform.dto.SessionVO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Service
public class SessionService {

    private static final int MIN_PASSWORD_LENGTH = 12;
    private static final int BAD_CREDENTIALS = 40101;
    private final byte[] adminPassword;
    private final byte[] viewerPassword;

    public SessionService(@Value("${platform.admin-password}") String admin,
                          @Value("${platform.viewer-password}") String viewer) {
        if (admin.isBlank() || viewer.isBlank() || admin.length() < MIN_PASSWORD_LENGTH
                || viewer.length() < MIN_PASSWORD_LENGTH || admin.equals(viewer)) {
            throw new IllegalStateException("请分别设置 ADMIN_PASSWORD 和 VIEWER_PASSWORD，至少 12 位且不能相同");
        }
        adminPassword = admin.getBytes(StandardCharsets.UTF_8);
        viewerPassword = viewer.getBytes(StandardCharsets.UTF_8);
    }

    public SessionVO authenticate(LoginRequest request) {
        byte[] provided = request.password().getBytes(StandardCharsets.UTF_8);
        boolean admin = "admin".equals(request.username());
        if ((admin || "viewer".equals(request.username()))
                && MessageDigest.isEqual(admin ? adminPassword : viewerPassword, provided)) {
            return new SessionVO(request.username(), admin);
        }
        throw new BizException(HttpStatus.UNAUTHORIZED, BAD_CREDENTIALS, "账号或密码错误");
    }
}
