package com.xianting.manage.dto;

import lombok.Data;

/** 评测数据批量添加结果汇总 */
@Data
public class EvaluationBatchAddResultDto {
    /** 提交条目数 */
    private int total;
    /** 新插入条数 */
    private int inserted;
    /** 命中同智能体下相同 question 而被更新的条数 */
    private int updated;
}
