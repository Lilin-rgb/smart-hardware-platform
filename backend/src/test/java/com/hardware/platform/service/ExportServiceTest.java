package com.hardware.platform.service;

import com.hardware.platform.entity.Telemetry;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ExportServiceTest {

    private final TelemetryService telemetry = mock(TelemetryService.class);
    private final ExportService exports = new ExportService(telemetry);

    @Test
    void preservesMillisecondsAndNumbersAndTreatsDeviceIdAsLiteral() throws IOException {
        var time = LocalDateTime.parse("2026-12-01T01:02:03.123");
        var sample = new Telemetry();
        sample.setDeviceId("=1+1");
        sample.setTemperature(new BigDecimal("23.15"));
        sample.setHumidity(new BigDecimal("71.20"));
        sample.setRecordedAt(time);
        sample.setCreatedAt(time.plusSeconds(1));
        when(telemetry.getHistory("=1+1", time, null, null)).thenReturn(List.of(sample));

        try (var book = new XSSFWorkbook(new ByteArrayInputStream(exports.export("=1+1", time, null)))) {
            var row = book.getSheetAt(0).getRow(1);
            assertThat(row.getCell(0).getCellType()).isEqualTo(CellType.STRING);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("=1+1");
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("2026-12-01 01:02:03.123");
            assertThat(row.getCell(2).getNumericCellValue()).isEqualTo(23.15);
            assertThat(row.getCell(3).getNumericCellValue()).isEqualTo(71.2);
            assertThat(row.getCell(4).getStringCellValue()).endsWith("04.123");
        }
    }

    @Test
    void emptyRangeStillHasHeaders() throws IOException {
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(exports.export("DEV", null, null)))) {
            assertThat(book.getSheetAt(0).getPhysicalNumberOfRows()).isEqualTo(1);
            assertThat(book.getSheetAt(0).getRow(0).getCell(0).getStringCellValue()).isEqualTo("设备编号");
        }
    }
}
