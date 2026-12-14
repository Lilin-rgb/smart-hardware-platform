package com.hardware.platform.dto;

/**
 * 受限模板问答请求体（对应 POST /api/qa）。
 */
public class QaRequest {

    private String question;

    /**
     * 可选：前端当前选中的设备编号，当问题未显式指明设备时作为默认上下文。
     */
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
}
