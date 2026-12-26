package com.hardware.platform.controller;

import com.hardware.platform.common.ApiResponse;
import com.hardware.platform.dto.QaRequest;
import com.hardware.platform.dto.QaVO;
import com.hardware.platform.service.QaService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/qa")
public class QaController {

    private final QaService qaService;

    public QaController(QaService qaService) {
        this.qaService = qaService;
    }

    @PostMapping
    public ApiResponse<QaVO> ask(@Validated @RequestBody QaRequest request) {
        return ApiResponse.ok(qaService.answer(request));
    }
}
