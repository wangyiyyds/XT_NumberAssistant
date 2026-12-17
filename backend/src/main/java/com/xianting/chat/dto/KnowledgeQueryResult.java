package com.xianting.chat.dto;

import lombok.Data;

import java.util.List;

/** 知识库检索结果：sources 为 Dify 返回的原始 chunk 列表，拼接方式由调用方决定。 */
@Data
public class KnowledgeQueryResult {
    private List<RetrievedSource> sources;
}
