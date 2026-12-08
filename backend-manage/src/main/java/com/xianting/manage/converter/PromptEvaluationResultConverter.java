package com.xianting.manage.converter;

import com.xianting.manage.dto.EvaluationResultDto;
import com.xianting.manage.entity.PromptEvaluationResult;
import org.mapstruct.Mapper;

/** 评测单题结果实体 → DTO 转换器（字段同名自动映射） */
@Mapper(componentModel = "spring")
public interface PromptEvaluationResultConverter {

    EvaluationResultDto toDto(PromptEvaluationResult result);
}
