package com.xianting.manage.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 评测单题结果：发起批次时按启用题目批量预插（status=PENDING），执行器逐题更新。
 * status 流转：PENDING -> ANSWERED -> SCORED，任一环节异常 -> FAILED（score 保持 null，不记 0 分）。
 * judge_report 存评审模型输出的完整结构化 Markdown 报告。
 * 表列为 snake_case，但 createAt/updateAt 是驼峰，需显式 @TableField。
 */
@Data
@TableName("t_prompt_evaluation_result")
public class PromptEvaluationResult {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属批次，FK -> t_prompt_evaluation_run.id */
    private Long runId;
    /** 来源题目，FK -> t_prompt_golden_dataset.id */
    private Long questionId;
    /** 题目快照：黄金数据集后续修改不影响历史批次回看 */
    private String question;
    /** 期望答案快照（评审的 ground truth） */
    private String expectedAnswer;
    /** deepseek 实际答案（生成稿） */
    private String actualAnswer;
    /** 评审总分 0-100；FAILED/解析失败时为 null */
    private Integer score;
    /** 评级，按总分重算：优秀/良好/及格/不合格 */
    private String rating;
    /** 评审模型输出的完整报告原文（结构化 Markdown） */
    private String judgeReport;
    /** PENDING / ANSWERED / SCORED / FAILED */
    private String status;
    /** 单题失败原因（答题异常/无法评测/解析失败） */
    private String errorMessage;
    @TableField("createAt")
    private LocalDateTime createAt;
    @TableField("updateAt")
    private LocalDateTime updateAt;
}
