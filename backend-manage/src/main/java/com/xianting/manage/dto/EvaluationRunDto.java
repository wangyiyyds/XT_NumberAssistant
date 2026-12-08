package com.xianting.manage.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 评测批次列表行 DTO：含进度与汇总，供前端轮询展示 */
@Data
public class EvaluationRunDto {
    private Long id;
    /** 被评测提示词 publicId */
    private String promptPublicId;
    /** 版本标签快照，如 v1.0 */
    private String promptVersionTag;
    /** RUNNING / COMPLETED / FAILED */
    private String status;
    /** 题目总数 */
    private Integer total;
    /** 已出结果题目数（含失败题），进度 = completed/total */
    private Integer completed;
    /** 失败题目数 */
    private Integer failed;
    /** SCORED 题目均分，RUNNING 时为 null */
    private BigDecimal averageScore;
    /** 通过率百分数，RUNNING 时为 null */
    private BigDecimal passRate;
    /** 批次级失败原因 */
    private String errorMessage;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
    /** 对应实体 createAt */
    private LocalDateTime createdAt;
}
