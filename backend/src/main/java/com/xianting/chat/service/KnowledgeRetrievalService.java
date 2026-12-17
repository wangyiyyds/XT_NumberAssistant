package com.xianting.chat.service;

import com.xianting.chat.dto.KnowledgeQueryResult;

/** 知识库检索：以 blocking 模式调用 Dify 工作流，返回拼接的参考上下文与检索来源。 */
public interface KnowledgeRetrievalService {

    KnowledgeQueryResult query(String query, Long agentId);
}
