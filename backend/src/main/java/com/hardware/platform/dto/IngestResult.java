package com.hardware.platform.dto;

import com.hardware.platform.entity.Telemetry;

/**
 * 数据入库处理结果：明确区分「正常入库」「重复去重」「校验丢弃」三种状态，
 * 便于 MQTT 订阅日志、HTTP 接口响应和单元测试精确断言。
 */
public class IngestResult {

    public enum Status {
        ACCEPTED,
        DUPLICATE,
        INVALID
    }

    private final Status status;
    private final String reason;
    private final Telemetry telemetry;

    private IngestResult(Status status, String reason, Telemetry telemetry) {
        this.status = status;
        this.reason = reason;
        this.telemetry = telemetry;
    }

    public static IngestResult accepted(Telemetry telemetry) {
        return new IngestResult(Status.ACCEPTED, "ok", telemetry);
    }

    public static IngestResult duplicate(String reason) {
        return new IngestResult(Status.DUPLICATE, reason, null);
    }

    public static IngestResult invalid(String reason) {
        return new IngestResult(Status.INVALID, reason, null);
    }

    public Status getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public Telemetry getTelemetry() {
        return telemetry;
    }
}
