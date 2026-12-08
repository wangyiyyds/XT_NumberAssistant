package com.xianting.manage.repository;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.repository.IRepository;
import com.xianting.manage.entity.PromptEvaluationResult;

import java.util.List;

/** 评测单题结果仓储接口 */
public interface PromptEvaluationResultRepository extends IRepository<PromptEvaluationResult> {

    /**
     * 查批次下全部题目的汇总列（仅 id/status/score），供收尾计算均分与通过率；
     * 不拉 question/judge_report 等大字段。
     */
    List<PromptEvaluationResult> listSummaryByRunId(Long runId);

    /** 按批次分页查单题结果（含报告全文），id 升序保持题目原始顺序 */
    Page<PromptEvaluationResult> pageByRunId(long current, long size, Long runId);

    /** 批次全部题目完整行，id 升序，评测任务逐题执行用（发起时 judge_report 等大字段尚为空） */
    List<PromptEvaluationResult> listByRunId(Long runId);
}
