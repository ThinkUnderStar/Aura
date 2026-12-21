-- =====================================================================
-- Aura 对话 token 计费模块建表脚本
-- 依赖：payment.sql 中 users 表的 points 字段（若未执行请先执行 payment.sql）
-- 执行前请备份数据。MySQL 8.0+
-- =====================================================================

-- 1. messages 表增加本条消息消耗积分字段（若已存在可跳过）
ALTER TABLE `messages`
    ADD COLUMN `points_cost` BIGINT NOT NULL DEFAULT 0 COMMENT '本条assistant消息消耗的积分' AFTER `create_time`;

-- 2. 对话 token 消耗流水表
-- request_id 唯一索引保证一条流式对话只扣一次费（幂等）
CREATE TABLE IF NOT EXISTS `chat_usage_records` (
    `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `request_id`    VARCHAR(64)  NOT NULL COMMENT '本次对话请求ID(UUID)，幂等键',
    `user_id`       BIGINT       NOT NULL COMMENT '用户ID',
    `agent_id`      BIGINT       NOT NULL COMMENT 'Agent(会话)ID',
    `input_tokens`  BIGINT       NOT NULL DEFAULT 0 COMMENT '输入token数',
    `output_tokens` BIGINT       NOT NULL DEFAULT 0 COMMENT '输出token数',
    `web_search`    INT          NOT NULL DEFAULT 0 COMMENT '是否联网: 1-是 0-否',
    `points_cost`   BIGINT       NOT NULL DEFAULT 0 COMMENT '本次实际换算的积分消耗',
    `create_time`   DATETIME     DEFAULT NULL COMMENT '创建时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_request_id` (`request_id`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_agent_id` (`agent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='对话token消耗流水表';
