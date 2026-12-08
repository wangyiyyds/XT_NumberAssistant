package com.xianting.manage.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/** 发起评测请求体：不传 promptPublicId 时默认评测该智能体当前 ACTIVE 版本 */
@Data
public class StartEvaluationRequest {

    /** 目标提示词 publicId，对应 t_prompt.public_id VARCHAR(64)，可空 */
    @Size(max = 64, message = "提示词 publicId 长度不能超过64")
    private String promptPublicId;
}
