package com.xianting.manage.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 停用/启用评测数据的请求体 */
@Data
public class SetEvaluationEnabledRequest {

    /** 不接受 null：停用与启用语义相反，缺省无合理默认值 */
    @NotNull(message = "enabled 必填")
    private Boolean enabled;
}
