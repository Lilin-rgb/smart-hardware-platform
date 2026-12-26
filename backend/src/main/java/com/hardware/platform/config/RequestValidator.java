package com.hardware.platform.config;

import com.hardware.platform.common.RequestBean;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;

public final class RequestValidator implements Validator {

    @Override
    public boolean supports(Class<?> type) {
        return RequestBean.class.isAssignableFrom(type);
    }

    @Override
    public void validate(Object target, Errors errors) {
        ((RequestBean) target).validate(errors);
    }
}
