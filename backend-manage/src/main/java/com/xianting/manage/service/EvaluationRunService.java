package com.xianting.manage.service;

import com.xianting.manage.common.PageResult;
import com.xianting.manage.dto.EvaluationResultDto;
import com.xianting.manage.dto.EvaluationRunDto;
import com.xianting.manage.dto.StartEvaluationRequest;

/** 提示词评测批次的发起与查询编排 */
public interface EvaluationRunService {

    /**
     * 发起一次评测：校验密钥/智能体/提示词版本/启用题目后，
     * 预插批次（RUNNING）与全部单题结果行（PENDING），异步执行并返回 runId。
     */
    Long startRun(String agentPublicId, StartEvaluationRequest request);

    /** 某智能体的历史批次分页（含进度与汇总），前端轮询用 */
    PageResult<EvaluationRunDto> pageRuns(String agentPublicId, long page, long size);

    /** 某批次的单题结果分页（含评审报告全文） */
    PageResult<EvaluationResultDto> pageResults(Long runId, long page, long size);
}
