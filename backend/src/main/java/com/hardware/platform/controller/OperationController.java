package com.hardware.platform.controller;

import com.hardware.platform.common.ApiResponse;
import com.hardware.platform.dto.OperationVO;
import com.hardware.platform.service.OperationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class OperationController {

    private final OperationService operations;

    public OperationController(OperationService operations) {
        this.operations = operations;
    }

    @GetMapping("/api/audit")
    public ApiResponse<List<OperationVO>> latest() {
        return ApiResponse.ok(operations.latest());
    }

    @GetMapping("/api/health")
    public ApiResponse<Void> health() {
        operations.checkSchema();
        return ApiResponse.ok();
    }
}
