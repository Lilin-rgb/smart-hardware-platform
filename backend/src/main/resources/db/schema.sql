-- =============================================================================
-- 智能硬件数据平台 — 第 1 阶段数据库初始化脚本（MySQL 8.0+）
-- 包含表：device（设备信息）、telemetry（遥测数据）、alert（告警记录，第 2 阶段启用）
-- =============================================================================

SET NAMES utf8mb4;

CREATE DATABASE IF NOT EXISTS `smart_hardware`
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_unicode_ci;

USE `smart_hardware`;

-- 1. 设备表：记录接入平台的硬件设备元数据与最近心跳时间
CREATE TABLE IF NOT EXISTS `device` (
  `id`         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `device_id`  VARCHAR(64)  NOT NULL COMMENT '设备唯一业务编号，如 DEV-001',
  `name`       VARCHAR(128) NOT NULL DEFAULT '' COMMENT '设备名称',
  `location`   VARCHAR(128) NOT NULL DEFAULT '' COMMENT '部署位置',
  `status`     VARCHAR(16)  NOT NULL DEFAULT 'offline' COMMENT '在线状态：online / offline',
  `last_seen`  DATETIME(3)  NULL DEFAULT NULL COMMENT '最近一次上报时间（服务端接收时间）',
  `created_at` DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  `updated_at` DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_device_id` (`device_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='硬件设备表';

-- 2. 遥测数据表：记录设备上报的温湿度时序数据
-- 说明：唯一索引 uk_device_recorded(device_id, recorded_at) 用于防止同一设备同一时间戳重复上报，
--       同时可加速按 device_id + 时间范围查询历史曲线。
CREATE TABLE IF NOT EXISTS `telemetry` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `device_id`   VARCHAR(64)  NOT NULL COMMENT '设备编号',
  `temperature` DECIMAL(5,2) NOT NULL COMMENT '温度（单位：℃，合法范围 -40~80）',
  `humidity`    DECIMAL(5,2) NOT NULL COMMENT '相对湿度（单位：%RH，合法范围 0~100）',
  `recorded_at` DATETIME(3)  NOT NULL COMMENT '设备采集时间戳（毫秒精度）',
  `created_at`  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '服务端入库时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_device_recorded` (`device_id`, `recorded_at`),
  KEY `idx_recorded_at` (`recorded_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='温湿度遥测数据表';

-- 3. 告警记录表：第 1 阶段仅建表，第 2 阶段实现阈值判定与告警推送逻辑
CREATE TABLE IF NOT EXISTS `alert` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `device_id`    VARCHAR(64)  NOT NULL COMMENT '触发告警的设备编号',
  `metric`       VARCHAR(32)  NOT NULL COMMENT '告警指标：temperature / humidity',
  `value`        DECIMAL(6,2) NOT NULL COMMENT '触发时的实际数值',
  `threshold`    DECIMAL(6,2) NOT NULL COMMENT '告警阈值',
  `level`        VARCHAR(16)  NOT NULL DEFAULT 'warning' COMMENT '告警级别：info / warning / critical',
  `message`      VARCHAR(255) NOT NULL DEFAULT '' COMMENT '告警描述',
  `status`       VARCHAR(16)  NOT NULL DEFAULT 'open' COMMENT '告警状态：open / resolved',
  `triggered_at` DATETIME(3)  NOT NULL COMMENT '触发时间',
  `resolved_at`  DATETIME(3)  NULL DEFAULT NULL COMMENT '恢复时间',
  `created_at`   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_alert_device_time` (`device_id`, `triggered_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='告警记录表（第2阶段启用）';

-- 预置一台默认模拟设备，便于看板首次打开即有可选设备
INSERT IGNORE INTO `device` (`device_id`, `name`, `location`, `status`)
VALUES ('DEV-001', '实验室 DHT11 节点 01', '工位桌面（模拟）', 'offline');
