-- =============================================================================
-- 智能硬件数据平台 — 数据库初始化脚本（MySQL 8.0+）
-- 在当前连接指定的数据库执行，兼容已有表和数据。

SET NAMES utf8mb4;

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

-- 3. 告警记录表：记录温湿度阈值超限告警及处理状态流转（TRIGGERED -> ACKED -> RESOLVED）
CREATE TABLE IF NOT EXISTS `alert` (
  `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `device_id`    VARCHAR(64)  NOT NULL COMMENT '触发告警的设备编号',
  `metric`       VARCHAR(32)  NOT NULL COMMENT '告警指标：temperature / humidity',
  `value`        DECIMAL(6,2) NOT NULL COMMENT '触发时的实际数值',
  `threshold`    DECIMAL(6,2) NOT NULL COMMENT '告警阈值',
  `level`        VARCHAR(16)  NOT NULL DEFAULT 'warning' COMMENT '告警级别：warning / critical',
  `message`      VARCHAR(255) NOT NULL DEFAULT '' COMMENT '告警描述',
  `status`       VARCHAR(16)  NOT NULL DEFAULT 'TRIGGERED' COMMENT '告警状态：TRIGGERED / ACKED / RESOLVED',
  `triggered_at` DATETIME(3)  NOT NULL COMMENT '触发时间',
  `resolved_at`  DATETIME(3)  NULL DEFAULT NULL COMMENT '恢复/解决时间',
  `created_at`   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_alert_device_time` (`device_id`, `triggered_at`),
  KEY `idx_alert_status` (`status`, `triggered_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='告警记录表';

-- 4. 异常检测记录表：记录统计异常（固定 3σ 主方法 + 纯 Java 二维孤立森林）检出结果
-- 说明：独立于 alert 阈值告警表，避免将单点统计离群发现与人工阈值工单状态机（防抖/冷却/确认解决）混用。
CREATE TABLE IF NOT EXISTS `anomaly_record` (
  `id`            BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `telemetry_id`  BIGINT        NULL DEFAULT NULL COMMENT '关联遥测记录ID（telemetry.id）',
  `device_id`     VARCHAR(64)   NOT NULL COMMENT '设备编号',
  `metric`        VARCHAR(32)   NOT NULL COMMENT '异常维度：temperature / humidity / temp_humidity',
  `method`        VARCHAR(32)   NOT NULL COMMENT '检出方法：THREE_SIGMA / ISOLATION_FOREST / BOTH',
  `temperature`   DECIMAL(5,2)  NOT NULL COMMENT '异常点温度（℃）',
  `humidity`      DECIMAL(5,2)  NOT NULL COMMENT '异常点相对湿度（%RH）',
  `z_score`       DECIMAL(8,3)  NULL DEFAULT NULL COMMENT '固定 3σ 最大 |Z-score|',
  `iforest_score` DECIMAL(6,4)  NULL DEFAULT NULL COMMENT '二维孤立森林异常分数（0~1，越高越孤立）',
  `reason`        VARCHAR(512)  NOT NULL DEFAULT '' COMMENT '异常判定可解释说明（均值/标准差/边界或孤立分数）',
  `recorded_at`   DATETIME(3)   NOT NULL COMMENT '对应遥测采集时间',
  `detected_at`   DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '异常检出入库时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_anomaly_device_recorded` (`device_id`, `recorded_at`),
  KEY `idx_anomaly_device_time` (`device_id`, `recorded_at`),
  KEY `idx_anomaly_method` (`method`, `recorded_at`),
  KEY `idx_anomaly_recorded_at` (`recorded_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='统计异常检测记录表';

-- 删除设备时同步清除配置，避免同名设备复用旧阈值。
CREATE TABLE IF NOT EXISTS device_threshold (
  device_id VARCHAR(64) NOT NULL PRIMARY KEY,
  temp_min DECIMAL(5,2) NOT NULL,
  temp_max DECIMAL(5,2) NOT NULL,
  hum_min DECIMAL(5,2) NOT NULL,
  hum_max DECIMAL(5,2) NOT NULL,
  CONSTRAINT fk_threshold_device FOREIGN KEY (device_id) REFERENCES device(device_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='设备告警阈值';

-- 不保存请求正文，避免把登录凭据或问答内容写入日志。
CREATE TABLE IF NOT EXISTS operation_log (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  actor VARCHAR(64) NOT NULL,
  action_name VARCHAR(12) NOT NULL,
  resource_path VARCHAR(512) NOT NULL,
  result_code INT NOT NULL,
  performed_at DATETIME(3) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='平台操作日志';
