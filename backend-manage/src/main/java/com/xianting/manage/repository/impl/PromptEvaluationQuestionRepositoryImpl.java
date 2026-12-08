package com.xianting.manage.repository.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.repository.CrudRepository;
import com.xianting.manage.entity.PromptEvaluationQuestion;
import com.xianting.manage.mapper.PromptEvaluationQuestionMapper;
import com.xianting.manage.repository.PromptEvaluationQuestionRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public class PromptEvaluationQuestionRepositoryImpl
        extends CrudRepository<PromptEvaluationQuestionMapper, PromptEvaluationQuestion>
        implements PromptEvaluationQuestionRepository {

    @Override
    public Page<PromptEvaluationQuestion> pageByConditions(long current, long size, Long agentId, String keyword) {
        // 注意：t_prompt_golden_dataset 列名是驼峰式，QueryWrapper 里必须写真实列名
        // WHERE agentId = ? [AND (question LIKE ? OR expectedAnswer LIKE ?)] ORDER BY createAt DESC
        QueryWrapper<PromptEvaluationQuestion> qw = new QueryWrapper<>();
        qw.eq("agentId", agentId);
        if (keyword != null && !keyword.isBlank()) {
            String like = "%" + keyword.trim() + "%";
            qw.and(w -> w.like("question", like).or().like("expectedAnswer", like));
        }
        qw.orderByDesc("createAt");
        return getBaseMapper().selectPage(new Page<>(current, size), qw);
    }

    @Override
    public PromptEvaluationQuestion findByAgentIdAndQuestion(Long agentId, String question) {
        // 表无唯一键，历史数据可能重复，selectOne 会抛异常，改为取 id 最小一条
        QueryWrapper<PromptEvaluationQuestion> qw = new QueryWrapper<>();
        qw.eq("agentId", agentId).eq("question", question).orderByAsc("id").last("LIMIT 1");
        return getBaseMapper().selectOne(qw);
    }

    @Override
    public List<PromptEvaluationQuestion> listByAgentIdAndQuestions(Long agentId, Collection<String> questions) {
        if (questions == null || questions.isEmpty()) return List.of();
        QueryWrapper<PromptEvaluationQuestion> qw = new QueryWrapper<>();
        qw.eq("agentId", agentId).in("question", questions);
        return getBaseMapper().selectList(qw);
    }

    @Override
    public List<PromptEvaluationQuestion> listEnabledByAgentId(Long agentId) {
        QueryWrapper<PromptEvaluationQuestion> qw = new QueryWrapper<>();
        qw.eq("agentId", agentId).eq("enabled", true).orderByAsc("id");
        return getBaseMapper().selectList(qw);
    }
}
