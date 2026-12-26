package com.hardware.platform.common;

import org.springframework.validation.Errors;

public interface RequestBean {

    void validate(Errors errors);
}
