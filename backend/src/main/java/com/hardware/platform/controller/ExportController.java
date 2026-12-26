package com.hardware.platform.controller;

import com.hardware.platform.common.DateTimeParser;
import com.hardware.platform.service.ExportService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

@RestController
public class ExportController {

    private static final MediaType XLSX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private final ExportService exports;

    public ExportController(ExportService exports) {
        this.exports = exports;
    }

    @GetMapping("/api/devices/{deviceId}/export.xlsx")
    public ResponseEntity<byte[]> export(
            @PathVariable("deviceId") String deviceId,
            @RequestParam(value = "start", required = false) String start,
            @RequestParam(value = "end", required = false) String end) throws IOException {
        byte[] workbook = exports.export(deviceId, DateTimeParser.parseFlexible(start), DateTimeParser.parseFlexible(end));
        return ResponseEntity.ok().contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=telemetry.xlsx")
                .body(workbook);
    }
}
