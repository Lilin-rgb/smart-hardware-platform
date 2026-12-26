package com.hardware.platform.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final int INVALID_JSON = 40001;
    private static final int INVALID_PARAMETER = 40002;
    private static final int INTERNAL_ERROR = 50000;

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiResponse<Void>> handleBizException(BizException ex) {
        return ResponseEntity.status(ex.getStatus()).body(ApiResponse.error(ex.getCode(), ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException ex) {
        // 只返回校验提示，避免泄露被拒绝的原始值。
        var error = ex.getBindingResult().getAllErrors().get(0);
        return ResponseEntity.badRequest().body(ApiResponse.error(INVALID_PARAMETER, error.getDefaultMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotReadable() {
        return ResponseEntity.badRequest().body(ApiResponse.error(INVALID_JSON, "请求体格式不正确"));
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, IllegalArgumentException.class})
    public ResponseEntity<ApiResponse<Void>> handleBadParam() {
        return ResponseEntity.badRequest().body(ApiResponse.error(INVALID_PARAMETER, "请求参数或时间范围不正确"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleOther(Exception ex) {
        if (ex instanceof ErrorResponse error && error.getStatusCode().is4xxClientError()) {
            return ResponseEntity.status(error.getStatusCode())
                    .body(ApiResponse.error(INVALID_PARAMETER, "请检查接口地址、请求方式和参数"));
        }
        log.error("系统未预期异常", ex);
        return ResponseEntity.internalServerError().body(ApiResponse.error(INTERNAL_ERROR, "服务器内部错误"));
    }
}
