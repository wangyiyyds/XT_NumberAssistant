package com.xianting.manage.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xianting.manage.common.ApiException;
import com.xianting.manage.common.PageResult;
import com.xianting.manage.config.EvaluationAiProperties;
import com.xianting.manage.converter.PromptEvaluationResultConverter;
import com.xianting.manage.converter.PromptEvaluationRunConverter;
import com.xianting.manage.dto.EvaluationResultDto;
import com.xianting.manage.dto.EvaluationRunDto;
import com.xianting.manage.dto.StartEvaluationRequest;
import com.xianting.manage.entity.Agent;
import com.xianting.manage.entity.Prompt;
import com.xianting.manage.entity.PromptEvaluationQuestion;
import com.xianting.manage.entity.PromptEvaluationResult;
import com.xianting.manage.entity.PromptEvaluationRun;
import com.xianting.manage.repository.AgentRepository;
import com.xianting.manage.repository.PromptEvaluationQuestionRepository;
import com.xianting.manage.repository.PromptEvaluationResultRepository;
import com.xianting.manage.repository.PromptEvaluationRunRepository;
import com.xianting.manage.repository.PromptRepository;
import com.xianting.manage.service.EvaluationRunService;
import com.xianting.manage.service.EvaluationTaskRunner;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 评测批次编排：发起时同步完成全部校验并落库（批次 RUNNING + 单题 PENDING 快照），
 * 之后交给 EvaluationTaskRunner 异步逐题执行；查询接口直接读库，供前端轮询进度。
 */
@Service
public class EvaluationRunServiceImpl implements EvaluationRunService {

    private final AgentRepository agentRepository;
    private final PromptRepository promptRepository;
    private final PromptEvaluationQuestionRepository questionRepository;
    private final PromptEvaluationRunRepository runRepository;
    private final PromptEvaluationResultRepository resultRepository;
    private final PromptEvaluationRunConverter runConverter;
    private final PromptEvaluationResultConverter resultConverter;
    private final EvaluationAiProperties aiProperties;
    private final EvaluationTaskRunner taskRunner;

    public EvaluationRunServiceImpl(AgentRepository agentRepository,
                                    PromptRepository promptRepository,
                                    PromptEvaluationQuestionRepository questionRepository,
                                    PromptEvaluationRunRepository runRepository,
                                    PromptEvaluationResultRepository resultRepository,
                                    PromptEvaluationRunConverter runConverter,
                                    PromptEvaluationResultConverter resultConverter,
                                    EvaluationAiProperties aiProperties,
                                    EvaluationTaskRunner taskRunner) {
        this.agentRepository = agentRepository;
        this.promptRepository = promptRepository;
        this.questionRepository = questionRepository;
        this.runRepository = runRepository;
        this.resultRepository = resultRepository;
        this.runConverter = runConverter;
        this.resultConverter = resultConverter;
        this.aiProperties = aiProperties;
        this.taskRunner = taskRunner;
    }

    @Override
    public Long startRun(String agentPublicId, StartEvaluationRequest request) {
        Agent agent = requireAgent(agentPublicId);
        requireApiKeys();
        Prompt prompt = resolvePrompt(agent, request == null ? null : request.getPromptPublicId());
        // 防重：同一智能体同时只允许一个 RUNNING 批次（管理端单管理员场景，应用层校验足够）
        if (runRepository.findRunningByAgentId(agent.getId()) != null) {
            throw new ApiException(409, "该智能体已有进行中的评测批次，请等待其完成后再发起");
        }
        List<PromptEvaluationQuestion> questions = questionRepository.listEnabledByAgentId(agent.getId());
        if (questions.isEmpty()) {
            throw new ApiException(400, "该智能体没有启用的评测题目，请先在评测数据中添加并启用");
        }

        LocalDateTime now = LocalDateTime.now();
        PromptEvaluationRun run = new PromptEvaluationRun();
        run.setAgentId(agent.getId());
        run.setPromptId(prompt.getId());
        run.setPromptPublicId(prompt.getPublicId());
        run.setPromptVersionTag(prompt.getVersionTag());
        run.setStatus("RUNNING");
        run.setTotal(questions.size());
        run.setCompleted(0);
        run.setFailed(0);
        run.setStartedAt(now);
        run.setCreateAt(now);
        runRepository.save(run);

        // 预插全部单题结果行：题目与期望答案做快照，执行期间改动评测数据不影响本批次
        List<PromptEvaluationResult> rows = new ArrayList<>(questions.size());
        for (PromptEvaluationQuestion q : questions) {
            PromptEvaluationResult r = new PromptEvaluationResult();
            r.setRunId(run.getId());
            r.setQuestionId(q.getId());
            r.setQuestion(q.getQuestion());
            r.setExpectedAnswer(q.getExpectedAnswer());
            r.setStatus("PENDING");
            r.setCreateAt(now);
            r.setUpdateAt(now);
            rows.add(r);
        }
        resultRepository.saveBatch(rows, 1000);

        taskRunner.execute(run.getId());
        return run.getId();
    }

    @Override
    public PageResult<EvaluationRunDto> pageRuns(String agentPublicId, long page, long size) {
        Agent agent = requireAgent(agentPublicId);
        Page<PromptEvaluationRun> result = runRepository.pageByAgentId(page, size, agent.getId());
        List<EvaluationRunDto> dtos = result.getRecords().stream().map(runConverter::toDto).toList();
        return PageResult.of(result, dtos);
    }

    @Override
    public PageResult<EvaluationResultDto> pageResults(Long runId, long page, long size) {
        if (runId == null) throw new ApiException(400, "批次 id 必填");
        if (runRepository.getById(runId) == null) throw new ApiException(404, "评测批次不存在");
        Page<PromptEvaluationResult> result = resultRepository.pageByRunId(page, size, runId);
        List<EvaluationResultDto> dtos = result.getRecords().stream().map(resultConverter::toDto).toList();
        return PageResult.of(result, dtos);
    }

    /** 密钥未配置时快速失败：Bean 创建不校验密钥（保证启动），发起评测时才拦下 */
    private void requireApiKeys() {
        if (!StringUtils.hasText(aiProperties.getAnswer().getApiKey())) {
            throw new ApiException(400, "未配置答题模型密钥：请设置环境变量 DEEPSEEK_API_KEY 后重启服务");
        }
        if (!StringUtils.hasText(aiProperties.getJudge().getApiKey())) {
            throw new ApiException(400, "未配置评审模型密钥：请设置环境变量 DASHSCOPE_API_KEY 后重启服务");
        }
    }

    /** 指定 promptPublicId 时用指定版本（必须属于该智能体），否则默认当前 ACTIVE 版本 */
    private Prompt resolvePrompt(Agent agent, String promptPublicId) {
        if (StringUtils.hasText(promptPublicId)) {
            Prompt prompt = promptRepository.findByPublicId(promptPublicId.trim());
            if (prompt == null || !agent.getId().equals(prompt.getAgentId())) {
                throw new ApiException(404, "提示词版本不存在或不属于该智能体");
            }
            return prompt;
        }
        Prompt active = promptRepository.findActiveByAgentId(agent.getId());
        if (active == null) {
            throw new ApiException(400, "该智能体没有生效中的提示词版本，请先发布或指定要评测的版本");
        }
        return active;
    }

    private Agent requireAgent(String agentPublicId) {
        if (agentPublicId == null || agentPublicId.isBlank()) throw new ApiException(400, "智能体标识必填");
        Agent agent = agentRepository.findByPublicId(agentPublicId);
        if (agent == null) throw new ApiException(404, "智能体不存在");
        return agent;
    }
}
