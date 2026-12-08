package com.xianting.manage.repository;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.repository.IRepository;
import com.xianting.manage.entity.PromptEvaluationQuestion;

import java.util.Collection;
import java.util.List;

/** 评测数据（黄金数据集）仓储接口 */
public interface PromptEvaluationQuestionRepository extends IRepository<PromptEvaluationQuestion> {

    /**
     * 按智能体分页检索评测数据，keyword 可选，
     * 同时模糊匹配 question 或 expectedAnswer，createAt 降序。
     */
    Page<PromptEvaluationQuestion> pageByConditions(long current, long size, Long agentId, String keyword);

    /** 按智能体 + question（业务自然键）查找，不存在返回 null；历史脏数据重复时取 id 最小一条 */
    PromptEvaluationQuestion findByAgentIdAndQuestion(Long agentId, String question);

    /** 按智能体 + question 集合批量查询已存在条目，批量添加 upsert 时避免 N+1 */
    List<PromptEvaluationQuestion> listByAgentIdAndQuestions(Long agentId, Collection<String> questions);

    /** 某智能体全部启用题目（enabled=true），id 升序，发起评测时预生成结果行用 */
    List<PromptEvaluationQuestion> listEnabledByAgentId(Long agentId);
}
