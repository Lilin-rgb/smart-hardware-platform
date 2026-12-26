package com.hardware.platform.service;

import com.hardware.platform.entity.Telemetry;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Service
public class ExportService {

    private static final String[] HEADERS = {"设备编号", "采集时间（北京）", "温度（℃）", "湿度（%RH）", "接收时间（北京）"};
    private static final int COLUMN_WIDTH = 28 * 256;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private final TelemetryService telemetry;

    public ExportService(TelemetryService telemetry) {
        this.telemetry = telemetry;
    }

    public byte[] export(String deviceId, LocalDateTime start, LocalDateTime end) throws IOException {
        var samples = telemetry.getHistory(deviceId.trim(), start, end, null);
        // 先完成有上限的工作簿，再发送响应，失败时仍可返回统一错误。
        try (var book = new SXSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("原始采样");
            var header = sheet.createRow(0);
            for (int column = 0; column < HEADERS.length; column++) {
                header.createCell(column).setCellValue(HEADERS[column]);
                sheet.setColumnWidth(column, COLUMN_WIDTH);
            }
            sheet.createFreezePane(0, 1);
            int index = 1;
            for (Telemetry sample : samples) {
                var row = sheet.createRow(index++);
                row.createCell(0).setCellValue(sample.getDeviceId());
                row.createCell(1).setCellValue(TIME.format(sample.getRecordedAt()));
                row.createCell(2).setCellValue(sample.getTemperature().doubleValue());
                row.createCell(3).setCellValue(sample.getHumidity().doubleValue());
                row.createCell(4).setCellValue(TIME.format(sample.getCreatedAt()));
            }
            book.write(output);
            return output.toByteArray();
        }
    }
}
