package com.hardware.platform.common;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 时间解析工具类：
 * 为了同时方便前端（ISO-8601 / 毫秒时间戳）和命令行 curl 调试（yyyy-MM-dd HH:mm:ss），
 * 统一将查询参数中的时间转换为平台默认时区（Asia/Shanghai）的 LocalDateTime。
 */
public final class DateTimeParser {

    public static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Shanghai");

    private static final DateTimeFormatter SPACE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter SPACE_MS_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private DateTimeParser() {
    }

    /**
     * 将毫秒时间戳转为东八区 LocalDateTime。
     */
    public static LocalDateTime fromEpochMillis(long epochMillis) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), DEFAULT_ZONE);
    }

    /**
     * 宽松解析时间参数，支持：
     * 1. 13 位毫秒时间戳或 10 位秒级时间戳
     * 2. ISO-8601 带时区格式（如 2026-11-29T21:30:00Z、2026-11-29T21:30:00+08:00）
     * 3. ISO-8601 本地格式（如 2026-11-29T21:30:00）
     * 4. 常见空格格式（如 2026-11-29 21:30:00）
     */
    public static LocalDateTime parseFlexible(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();

        // 1. 纯数字按时间戳解析
        if (trimmed.matches("^\\d{10,13}$")) {
            long num = Long.parseLong(trimmed);
            if (trimmed.length() == 10) {
                num = num * 1000L;
            }
            return fromEpochMillis(num);
        }

        // 2. 带时区偏移的 ISO-8601
        try {
            return OffsetDateTime.parse(trimmed).atZoneSameInstant(DEFAULT_ZONE).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            // 继续尝试其他格式
        }

        // 3. 本地 ISO-8601
        try {
            return LocalDateTime.parse(trimmed, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (DateTimeParseException ignored) {
        }

        // 4. 空格分隔格式
        try {
            return LocalDateTime.parse(trimmed, SPACE_FORMATTER);
        } catch (DateTimeParseException ignored) {
        }

        try {
            return LocalDateTime.parse(trimmed, SPACE_MS_FORMATTER);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("无法解析时间参数: " + raw);
        }
    }
}
