package com.hardware.platform.dto;

import org.springframework.validation.Errors;

import java.math.BigDecimal;

/** 入库和阈值共用量程限制，长度与精度对应数据库字段。 */
public final class InputLimits {

    public static final int ID_LENGTH = 64;
    public static final int LABEL_LENGTH = 128;
    public static final int QUESTION_LENGTH = 256;
    public static final int SCALE = 2;
    static final BigDecimal TEMP_MIN = BigDecimal.valueOf(-40);
    static final BigDecimal TEMP_MAX = BigDecimal.valueOf(80);
    static final BigDecimal HUM_MIN = BigDecimal.ZERO;
    static final BigDecimal HUM_MAX = BigDecimal.valueOf(100);
    // 东八区 9999-12-31 23:59:59.999，避免 MySQL 日期溢出。
    static final long LAST_EPOCH_MS = 253_402_271_999_999L;

    private InputLimits() {
    }

    static void validateLabel(Errors errors, String name, String location) {
        if (name == null || name.isBlank() || name.length() > LABEL_LENGTH) {
            errors.reject("invalid", "设备名称不能为空且最多 128 个字符");
        }
        if (location != null && location.length() > LABEL_LENGTH) {
            errors.reject("invalid", "部署位置最多 128 个字符");
        }
    }

    static void validateDeviceId(Errors errors, String deviceId) {
        if (deviceId == null || deviceId.isBlank() || deviceId.length() > ID_LENGTH) {
            errors.reject("invalid", "设备编号不能为空且最多 64 个字符");
        }
    }

    static void validateReading(Errors errors, BigDecimal temperature, BigDecimal humidity) {
        if (temperature == null || temperature.compareTo(TEMP_MIN) < 0 || temperature.compareTo(TEMP_MAX) > 0) {
            errors.reject("invalid", "温度应在 -40 至 80 ℃ 范围内");
        }
        if (humidity == null || humidity.compareTo(HUM_MIN) < 0 || humidity.compareTo(HUM_MAX) > 0) {
            errors.reject("invalid", "湿度应在 0 至 100% 范围内");
        }
    }
}
