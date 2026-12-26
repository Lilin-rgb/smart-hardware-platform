package com.hardware.platform.dto;

import com.hardware.platform.common.RequestBean;
import org.springframework.validation.Errors;

import java.math.BigDecimal;

public record ThresholdRequest(BigDecimal tempMin, BigDecimal tempMax, BigDecimal humMin, BigDecimal humMax)
        implements RequestBean {

    @Override
    public void validate(Errors errors) {
        InputLimits.validateReading(errors, tempMin, humMin);
        InputLimits.validateReading(errors, tempMax, humMax);
        if (errors.hasErrors()) {
            return;
        }
        if (tempMin.scale() > InputLimits.SCALE || tempMax.scale() > InputLimits.SCALE
                || humMin.scale() > InputLimits.SCALE || humMax.scale() > InputLimits.SCALE) {
            errors.reject("invalid", "温湿度阈值最多保留两位小数");
        }
        if (tempMin.compareTo(tempMax) >= 0 || humMin.compareTo(humMax) >= 0) {
            errors.reject("invalid", "温度和湿度的下限都必须小于上限");
        }
    }
}
