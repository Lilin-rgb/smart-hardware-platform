package com.hardware.platform.common;

/**
 * 业务异常：用于将可预期的校验错误或参数问题转换为统一 JSON 错误码返回。
 */
public class BizException extends RuntimeException {

    private final int code;

    public BizException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
