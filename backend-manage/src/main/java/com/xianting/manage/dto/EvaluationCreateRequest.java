package com.xianting.manage.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 评测数据（黄金数据集）单条添加请求体，也作为批量添加的条目 */
@Data
public class EvaluationCreateRequest {

    /** 对应 t_prompt_golden_dataset.question TEXT，必填 */
    @NotBlank(message = "问题必填")
    private String question;

    /** 对应 t_prompt_golden_dataset.expectedAnswer TEXT，可空 */
    private String expectedAnswer;

    /** 对应 t_prompt_golden_dataset.category VARCHAR(64) */
    @Size(max = 64, message = "分类长度不能超过64")
    private String category;

    /** 是否参与评测，null 时新增默认 true */
    private Boolean enabled;
}
