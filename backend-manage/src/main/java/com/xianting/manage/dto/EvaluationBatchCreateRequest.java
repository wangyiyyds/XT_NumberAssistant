package com.xianting.manage.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 评测数据批量添加请求体。
 * 文件导入流程：前端先调 import 解析回显，过滤掉 evaluation=false 的异常行后提交 items。
 */
@Data
public class EvaluationBatchCreateRequest {

    /** 来源：manual-手动，file_upload-文件上传；null 时默认 file_upload */
    @Pattern(regexp = "manual|file_upload", message = "source 只能是 manual 或 file_upload")
    private String source;

    @Valid
    @NotEmpty(message = "items 不能为空")
    @Size(max = 1000, message = "单次批量添加不能超过1000条")
    private List<EvaluationCreateRequest> items;
}
