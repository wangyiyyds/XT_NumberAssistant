package com.xianting.manage.repository;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.repository.IRepository;
import com.xianting.manage.entity.PromptEvaluationRun;

/** 评测批次仓储接口 */
public interface PromptEvaluationRunRepository extends IRepository<PromptEvaluationRun> {

    /** 查该智能体进行中的批次（并发防重用），不存在返回 null；脏数据多条时取 id 最小一条 */
    PromptEvaluationRun findRunningByAgentId(Long agentId);

    /** 按智能体分页查批次历史，id 降序（最新在前），供前端轮询进度 */
    Page<PromptEvaluationRun> pageByAgentId(long current, long size, Long agentId);

    /**
     * 单题出结果后原子递增进度：completed 恒 +1（含失败题），失败题额外 failed +1。
     * 用 setSql 走数据库自增，避免读-改-写竞态；执行器逐题调用，不包大事务。
     */
    void increaseProgress(Long runId, boolean questionFailed);
}
