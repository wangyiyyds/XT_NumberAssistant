package com.xianting.manage.dto;

import lombok.Data;

/** 评测单题结果行 DTO：含答案对照、评审分数与报告原文 */
@Data
public class EvaluationResultDto {
    private Long id;
    private Long runId;
    /** 来源题目 id（黄金数据集条目） */
    private Long questionId;
    /** 题目快照 */
    private String question;
    /** 期望答案快照（评审 ground truth） */
    private String expectedAnswer;
    /** deepseek 实际答案（生成稿） */
    private String actualAnswer;
    /** 评审总分 0-100；失败题为 null */
    private Integer score;
    /** 评级：优秀/良好/及格/不合格；失败题为 null */
    private String rating;
    /** 评审报告全文（结构化 Markdown），FAILED 题也可能有（解析失败保留原文） */
    private String judgeReport;
    /** PENDING / ANSWERED / SCORED / FAILED */
    private String status;
    /** 单题失败原因 */
    private String errorMessage;
}
