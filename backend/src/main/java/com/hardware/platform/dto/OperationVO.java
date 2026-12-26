package com.hardware.platform.dto;

import java.time.LocalDateTime;

public record OperationVO(String actor, String actionName, String resourcePath,
                          int resultCode, LocalDateTime performedAt) {
}
