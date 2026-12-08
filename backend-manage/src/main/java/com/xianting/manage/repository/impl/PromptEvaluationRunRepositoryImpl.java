package com.xianting.manage.repository.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.repository.CrudRepository;
import com.xianting.manage.entity.PromptEvaluationRun;
import com.xianting.manage.mapper.PromptEvaluationRunMapper;
import com.xianting.manage.repository.PromptEvaluationRunRepository;
import org.springframework.stereotype.Repository;

@Repository
public class PromptEvaluationRunRepositoryImpl
        extends CrudRepository<PromptEvaluationRunMapper, PromptEvaluationRun>
        implements PromptEvaluationRunRepository {

    @Override
    public PromptEvaluationRun findRunningByAgentId(Long agentId) {
        // 正常最多一条 RUNNING，orderByAsc+LIMIT 1 兜底脏数据，防 selectOne 抛异常
        QueryWrapper<PromptEvaluationRun> qw = new QueryWrapper<>();
        qw.eq("agent_id", agentId).eq("status", "RUNNING").orderByAsc("id").last("LIMIT 1");
        return getBaseMapper().selectOne(qw);
    }

    @Override
    public Page<PromptEvaluationRun> pageByAgentId(long current, long size, Long agentId) {
        QueryWrapper<PromptEvaluationRun> qw = new QueryWrapper<>();
        qw.eq("agent_id", agentId).orderByDesc("id");
        return getBaseMapper().selectPage(new Page<>(current, size), qw);
    }

    @Override
    public void increaseProgress(Long runId, boolean questionFailed) {
        // completed 含失败题（进度 = completed/total），failed 单独累计供汇总展示
        UpdateWrapper<PromptEvaluationRun> uw = new UpdateWrapper<>();
        uw.eq("id", runId).setSql("completed = completed + 1");
        if (questionFailed) {
            uw.setSql("failed = failed + 1");
        }
        getBaseMapper().update(null, uw);
    }
}
