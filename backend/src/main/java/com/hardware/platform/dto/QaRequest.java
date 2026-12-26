package com.hardware.platform.dto;

import com.hardware.platform.common.RequestBean;
import org.springframework.validation.Errors;

public class QaRequest implements RequestBean {

    private String question;
    private String deviceId;

    public QaRequest() {
    }

    public QaRequest(String question) {
        this.question = question;
    }

    public QaRequest(String question, String deviceId) {
        this.question = question;
        this.deviceId = deviceId;
    }

    public String getQuestion() {
        return question;
    }

    public void setQuestion(String question) {
        this.question = question;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    @Override
    public void validate(Errors errors) {
        if (question == null || question.isBlank() || question.length() > InputLimits.QUESTION_LENGTH) {
            errors.reject("invalid", "问题不能为空且最多 256 个字符");
        }
        if (deviceId != null && !deviceId.isBlank()) {
            InputLimits.validateDeviceId(errors, deviceId);
        }
    }
}
