package com.xianting.manage.converter;

import com.xianting.manage.dto.PromptEvaluationDto;
import com.xianting.manage.entity.PromptEvaluationQuestion;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** PromptEvaluationQuestion 实体 -> 评测数据 DTO 转换器 */
@Mapper(componentModel = "spring")
public interface PromptEvaluationConverter {

    /** agentPublicId 为跨表数据，由 Service 解析后经入参注入 */
    @Mapping(target = "agentId", source = "agentPublicId")
    @Mapping(target = "createdAt", source = "q.createAt")
    @Mapping(target = "updatedAt", source = "q.updateAt")
    PromptEvaluationDto toDto(PromptEvaluationQuestion q, String agentPublicId);
}
