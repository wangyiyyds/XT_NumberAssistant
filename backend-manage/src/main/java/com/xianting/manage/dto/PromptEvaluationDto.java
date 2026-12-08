package com.xianting.manage.dto;

import lombok.Data;

import java.time.LocalDateTime;

/** 评测数据（黄金数据集）列表行 DTO */
@Data
public class PromptEvaluationDto {
    private Long id;
    /** 归属智能体 publicId（跨表数据，由 Service 解析后注入） */
    private String agentId;
    private String question;
    private String expectedAnswer;
    private String category;
    /** manual-手动，file_upload-文件上传 */
    private String source;
    /** 是否参与评测 */
    private Boolean enabled;
    /** 对应实体 createAt，命名与前端 EvalDataItem 对齐 */
    private LocalDateTime createdAt;
    /** 对应实体 updateAt */
    private LocalDateTime updatedAt;
}
