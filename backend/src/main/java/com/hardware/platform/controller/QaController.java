package com.hardware.platform.controller;

import com.hardware.platform.common.ApiResponse;
import com.hardware.platform.dto.QaRequest;
import com.hardware.platform.dto.QaResponse;
import com.hardware.platform.service.QaService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 受限模板问答接口：基于规则解析，仅回答数据库真实数据，不接大模型 API。
 */
@RestController
@RequestMapping("/api/qa")
public class QaController {

    private final QaService qaService;

    public QaController(QaService qaService) {
        this.qaService = qaService;
    }

    @PostMapping
    public ApiResponse<QaResponse> ask(@RequestBody QaRequest request) {
        return ApiResponse.ok(qaService.answer(request));
    }
}
