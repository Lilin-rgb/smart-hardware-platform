package com.hardware.platform.service;

import com.hardware.platform.dto.TelemetryRequest;
import org.springframework.stereotype.Component;
import org.springframework.validation.SimpleErrors;

import java.util.Optional;

/** MQTT 不经过控制器，需在入库前复用 HTTP 的校验规则。 */
@Component
public class TelemetryValidator {

    public Optional<String> validate(TelemetryRequest payload) {
        if (payload == null) {
            return Optional.of("上报数据体为空");
        }
        SimpleErrors errors = new SimpleErrors(payload);
        payload.validate(errors);
        return errors.getAllErrors().stream().findFirst().map(error -> error.getDefaultMessage());
    }
}
