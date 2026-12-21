package thinkunderstar.aura.aurabackendserver.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 对话 token 消耗流水。
 *
 * <p>每次流式对话在流结束时由 Java 端扣费并落一条记录，request_id 唯一保证幂等：
 * 同一个 request_id 无论收到多少次 usage 事件都只扣一次。
 */
@Data
@TableName("chat_usage_records")
public class ChatUsageRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 本次对话请求 ID（Java 生成，UUID） */
    private String requestId;

    /** 用户 ID */
    private Long userId;

    /** Agent（会话）ID */
    private Long agentId;

    /** 输入 token 数 */
    private Long inputTokens;

    /** 输出 token 数 */
    private Long outputTokens;

    /** 本次是否联网搜索（1-是 0-否） */
    private Integer webSearch;

    /** 本次实际换算的积分消耗 */
    private Long pointsCost;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
