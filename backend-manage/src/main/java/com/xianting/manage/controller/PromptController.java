package com.xianting.manage.controller;

import com.xianting.manage.common.AdminContext;
import com.xianting.manage.common.PageResult;
import com.xianting.manage.common.Result;
import com.xianting.manage.dto.EvaluationBatchAddResultDto;
import com.xianting.manage.dto.EvaluationBatchCreateRequest;
import com.xianting.manage.dto.EvaluationCreateRequest;
import com.xianting.manage.dto.EvaluationResultDto;
import com.xianting.manage.dto.EvaluationRunDto;
import com.xianting.manage.dto.EvaluationSaveRequest;
import com.xianting.manage.dto.PromptDetailDto;
import com.xianting.manage.dto.PromptDto;
import com.xianting.manage.dto.PromptEvaluationDto;
import com.xianting.manage.dto.PromptQuestionImportOutputDto;
import com.xianting.manage.dto.PromptSaveRequest;
import com.xianting.manage.dto.SetEvaluationEnabledRequest;
import com.xianting.manage.dto.StartEvaluationRequest;
import com.xianting.manage.service.AdminAuthService;
import com.xianting.manage.service.EvaluationRunService;
import com.xianting.manage.service.PromptService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 提示词版本管理：版本列表 / 详情 / 新建草稿 / 编辑草稿 / 发布 / 回滚。
 * 发布后客户端 AiServiceImpl 读到的 ACTIVE content 立即切换，客户端零改动。
 */
@RestController
@RequestMapping("/api")
public class PromptController {

    private final PromptService promptService;
    private final AdminAuthService adminAuthService;
    private final EvaluationRunService evaluationRunService;

    public PromptController(PromptService promptService,
                            AdminAuthService adminAuthService,
                            EvaluationRunService evaluationRunService) {
        this.promptService = promptService;
        this.adminAuthService = adminAuthService;
        this.evaluationRunService = evaluationRunService;
    }

    /** 某智能体的全部版本（version 降序，不含正文） */
    @GetMapping("/agents/{agentPublicId}/prompts")
    public Result<List<PromptDto>> listByAgent(@PathVariable String agentPublicId) {
        return Result.ok(promptService.listByAgent(agentPublicId));
    }

    /** 基于当前 ACTIVE 版本新建草稿（version 自动 +1） */
    @PostMapping("/agents/{agentPublicId}/prompts")
    public Result<PromptDetailDto> createDraft(@PathVariable String agentPublicId,
                                               @Valid @RequestBody PromptSaveRequest request) {
        String admin = adminAuthService.usernameOf(AdminContext.require());
        return Result.ok(promptService.createDraft(agentPublicId, request, admin));
    }

    @GetMapping("/prompts/{publicId}")
    public Result<PromptDetailDto> detail(@PathVariable String publicId) {
        return Result.ok(promptService.detail(publicId));
    }

    /** 编辑草稿（仅 DRAFT 可改） */
    @PutMapping("/prompts/{publicId}")
    public Result<PromptDetailDto> updateDraft(@PathVariable String publicId,
                                               @Valid @RequestBody PromptSaveRequest request) {
        String admin = adminAuthService.usernameOf(AdminContext.require());
        return Result.ok(promptService.updateDraft(publicId, request, admin));
    }

    /** 发布：旧 ACTIVE 自动归档，本版本置 ACTIVE */
    @PostMapping("/prompts/{publicId}/publish")
    public Result<PromptDetailDto> publish(@PathVariable String publicId) {
        String admin = adminAuthService.usernameOf(AdminContext.require());
        return Result.ok(promptService.publish(publicId, admin));
    }

    /** 回滚：以该历史版本内容生成新的 ACTIVE 版本 */
    @PostMapping("/prompts/{publicId}/rollback")
    public Result<PromptDetailDto> rollback(@PathVariable String publicId) {
        String admin = adminAuthService.usernameOf(AdminContext.require());
        return Result.ok(promptService.rollback(publicId, admin));
    }

    /** 评测数据（黄金数据集）分页检索，keyword 同时模糊匹配问题或预期回答 */
    @GetMapping("/agents/{agentPublicId}/evaluations")
    public Result<PageResult<PromptEvaluationDto>> getEvaluationByPage(
            @PathVariable String agentPublicId,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) String keyword) {
        return Result.ok(promptService.getEvaluationByPage(agentPublicId, page, size, keyword));
    }

    /**
     * 单条添加评测数据：source 固定 manual，enabled 为 null 时默认 true；
     * 同智能体下已存在相同 question 时返回 409。
     */
    @PostMapping("/agents/{agentPublicId}/evaluations")
    public Result<PromptEvaluationDto> addEvaluation(@PathVariable String agentPublicId,
                                                     @Valid @RequestBody EvaluationCreateRequest request) {
        return Result.ok(promptService.addEvaluation(agentPublicId, request));
    }

    /**
     * 批量添加评测数据（import 解析回显确认后的落库步骤，前端应过滤掉 evaluation=false 的行）：
     * 事务内按 question upsert——不存在则插入（source 默认 file_upload），已存在则更新
     * 预期回答/分类；items 内部重复 question 保留最后一条。返回 total/inserted/updated 汇总。
     */
    @PostMapping("/agents/{agentPublicId}/evaluations/batch")
    public Result<EvaluationBatchAddResultDto> batchAddEvaluations(
            @PathVariable String agentPublicId,
            @Valid @RequestBody EvaluationBatchCreateRequest request) {
        return Result.ok(promptService.batchAddEvaluations(agentPublicId, request));
    }

    /** 编辑评测数据（问题 / 预期回答 / 分类，enabled 为 null 时不修改） */
    @PutMapping("/evaluations/{id}")
    public Result<PromptEvaluationDto> updateEvaluation(@PathVariable Long id,
                                                        @Valid @RequestBody EvaluationSaveRequest request) {
        return Result.ok(promptService.updateEvaluation(id, request));
    }

    /** 停用/启用评测数据（enabled=false 即停用，不参与评测） */
    @PutMapping("/evaluations/{id}/enabled")
    public Result<PromptEvaluationDto> setEvaluationEnabled(@PathVariable Long id,
                                                            @Valid @RequestBody SetEvaluationEnabledRequest request) {
        return Result.ok(promptService.setEvaluationEnabled(id, request.getEnabled()));
    }

    /** 删除评测数据（表无软删标记，物理删除） */
    @DeleteMapping("/evaluations/{id}")
    public Result<Void> deleteEvaluation(@PathVariable Long id) {
        promptService.deleteEvaluation(id);
        return Result.ok(null);
    }

    /**
     * 解析前端上传的评测题目文件，支持 Excel（.xls/.xlsx）与 CSV（.csv）
     * （表头三列：question / expected_answer / category），
     * 仅解析回显、不落库：每行 agentId 回填路径中的 agentPublicId；相同 question
     * 只保留最后一条；空值以「无内容」占位并标记 evaluation=false、
     * evaluationMessage 提示当前值不能为空。
     */
    @PostMapping("/agents/{agentPublicId}/evaluations/import")
    public Result<List<PromptQuestionImportOutputDto>> parseEvaluationExcel(@PathVariable String agentPublicId,
                                                                            @RequestPart("file") MultipartFile file) {
        return Result.ok(promptService.parseEvaluationExcel(agentPublicId, file));
    }

    /**
     * 发起一次提示词评测：promptPublicId 缺省用该智能体当前 ACTIVE 版本；
     * 校验通过后立即返回 runId，deepseek 答题 + qwen 评审在后台异步执行，进度走批次列表轮询。
     */
    @PostMapping("/agents/{agentPublicId}/evaluation-runs")
    public Result<Long> startEvaluationRun(@PathVariable String agentPublicId,
                                           @Valid @RequestBody(required = false) StartEvaluationRequest request) {
        return Result.ok(evaluationRunService.startRun(agentPublicId, request));
    }

    /** 某智能体的评测批次分页（id 降序，含进度与汇总），RUNNING 期间前端轮询本接口 */
    @GetMapping("/agents/{agentPublicId}/evaluation-runs")
    public Result<PageResult<EvaluationRunDto>> pageEvaluationRuns(
            @PathVariable String agentPublicId,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size) {
        return Result.ok(evaluationRunService.pageRuns(agentPublicId, page, size));
    }

    /** 某批次的单题结果分页（id 升序保持题目顺序，含评审报告全文） */
    @GetMapping("/evaluation-runs/{runId}/results")
    public Result<PageResult<EvaluationResultDto>> pageEvaluationResults(
            @PathVariable Long runId,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "10") long size) {
        return Result.ok(evaluationRunService.pageResults(runId, page, size));
    }
}
