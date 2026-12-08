package com.xianting.manage.converter;

import com.xianting.manage.dto.EvaluationRunDto;
import com.xianting.manage.entity.PromptEvaluationRun;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** 评测批次实体 → DTO 转换器（实体 createAt 映射为 DTO createdAt） */
@Mapper(componentModel = "spring")
public interface PromptEvaluationRunConverter {

    @Mapping(target = "createdAt", source = "createAt")
    EvaluationRunDto toDto(PromptEvaluationRun run);
}
