-- =====================================================================
-- Aura 充值/积分模块建表脚本
-- 执行前请备份数据。MySQL 8.0+
-- =====================================================================

-- 1. users 表增加积分字段（若已存在可跳过）
ALTER TABLE `users`
    ADD COLUMN `points` BIGINT NOT NULL DEFAULT 0 COMMENT '积分余额，充值所得' AFTER `avatar`;

-- 2. 充值订单表
CREATE TABLE IF NOT EXISTS `payment_orders` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `order_no`    VARCHAR(64)  NOT NULL COMMENT '商户订单号(out_trade_no)',
    `user_id`     BIGINT       NOT NULL COMMENT '充值用户ID',
    `amount`      DECIMAL(10,2) NOT NULL COMMENT '充值金额(元)',
    `points`      BIGINT       NOT NULL COMMENT '应得积分',
    `trade_no`    VARCHAR(64)  DEFAULT NULL COMMENT '支付宝交易号',
    `status`      TINYINT      NOT NULL DEFAULT 0 COMMENT '0-待支付 1-已支付(已入账) 2-已关闭',
    `create_time` DATETIME     DEFAULT NULL COMMENT '创建时间',
    `update_time` DATETIME     DEFAULT NULL COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_order_no` (`order_no`),
    KEY `idx_user_id` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='充值订单表';
