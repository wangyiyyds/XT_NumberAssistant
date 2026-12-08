package com.xianting.manage.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 提示词评测批次：一次「发起评测」对应一行 run + N 行 result。
 * status 流转：RUNNING -> COMPLETED / FAILED；
 * completed/failed 由 EvaluationTaskRunner 逐题原子递增，前端轮询进度用。
 * 表列为 snake_case，但 createAt 是驼峰（与 t_prompt_golden_dataset 同风格），需显式 @TableField。
 */
@Data
@TableName("t_prompt_evaluation_run")
public class PromptEvaluationRun {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 归属智能体，FK -> t_agent.id */
    private Long agentId;
    /** 被评测的提示词版本，FK -> t_prompt.id */
    private Long promptId;
    /** 提示词 publicId 快照，提示词归档后历史批次仍可展示 */
    private String promptPublicId;
    /** 提示词版本标签快照，如 v1.0 */
    private String promptVersionTag;
    /** RUNNING / COMPLETED / FAILED */
    private String status;
    /** 题目总数（发起时按启用题目数固定） */
    private Integer total;
    /** 已出结果的题目数（含失败题），执行器原子递增 */
    private Integer completed;
    /** 失败题目数（completed 的子集），执行器原子递增 */
    private Integer failed;
    /** SCORED 题目均分，COMPLETED 时写入，否则为 null */
    private BigDecimal averageScore;
    /** 通过率百分数（score >= passScore 记通过），COMPLETED 时写入 */
    private BigDecimal passRate;
    /** 批次级失败原因（RUNNING 中断/汇总异常） */
    private String errorMessage;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    @TableField("createAt")
    private LocalDateTime createAt;
}
