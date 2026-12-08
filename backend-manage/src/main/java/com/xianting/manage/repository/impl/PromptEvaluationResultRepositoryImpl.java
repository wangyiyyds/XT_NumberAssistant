package com.xianting.manage.repository.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.repository.CrudRepository;
import com.xianting.manage.entity.PromptEvaluationResult;
import com.xianting.manage.mapper.PromptEvaluationResultMapper;
import com.xianting.manage.repository.PromptEvaluationResultRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class PromptEvaluationResultRepositoryImpl
        extends CrudRepository<PromptEvaluationResultMapper, PromptEvaluationResult>
        implements PromptEvaluationResultRepository {

    @Override
    public List<PromptEvaluationResult> listSummaryByRunId(Long runId) {
        // 只取汇总需要的列，judge_report 是 MEDIUMTEXT，全量拉取浪费
        QueryWrapper<PromptEvaluationResult> qw = new QueryWrapper<>();
        qw.select("id", "status", "score").eq("run_id", runId);
        return getBaseMapper().selectList(qw);
    }

    @Override
    public Page<PromptEvaluationResult> pageByRunId(long current, long size, Long runId) {
        QueryWrapper<PromptEvaluationResult> qw = new QueryWrapper<>();
        qw.eq("run_id", runId).orderByAsc("id");
        return getBaseMapper().selectPage(new Page<>(current, size), qw);
    }

    @Override
    public List<PromptEvaluationResult> listByRunId(Long runId) {
        QueryWrapper<PromptEvaluationResult> qw = new QueryWrapper<>();
        qw.eq("run_id", runId).orderByAsc("id");
        return getBaseMapper().selectList(qw);
    }
}
