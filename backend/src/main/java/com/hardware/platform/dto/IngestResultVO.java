package com.hardware.platform.dto;

import com.hardware.platform.entity.Telemetry;

public class IngestResultVO {

    public enum Status {
        ACCEPTED,
        DUPLICATE,
        INVALID
    }

    private final Status status;
    private final String reason;
    private final Telemetry telemetry;

    private IngestResultVO(Status status, String reason, Telemetry telemetry) {
        this.status = status;
        this.reason = reason;
        this.telemetry = telemetry;
    }

    public static IngestResultVO accepted(Telemetry telemetry) {
        return new IngestResultVO(Status.ACCEPTED, "ok", telemetry);
    }

    public static IngestResultVO duplicate(String reason) {
        return new IngestResultVO(Status.DUPLICATE, reason, null);
    }

    public static IngestResultVO invalid(String reason) {
        return new IngestResultVO(Status.INVALID, reason, null);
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
