package com.xianting.manage.service;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.xianting.manage.config.EvaluationAiProperties;
import com.xianting.manage.entity.Prompt;
import com.xianting.manage.entity.PromptEvaluationResult;
import com.xianting.manage.entity.PromptEvaluationRun;
import com.xianting.manage.repository.PromptEvaluationResultRepository;
import com.xianting.manage.repository.PromptEvaluationRunRepository;
import com.xianting.manage.repository.PromptRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 评测批次异步执行器：deepseek 逐题答题 + qwen 按评审模板打分。
 * 独立成 @Component 是为了让 @Async 走代理（Service 内自调用不生效）。
 * 单题独立提交（答完即写库、原子递增批次进度），不包大事务；
 * 单题失败只记该题 FAILED 并继续，批次级异常才整批 FAILED。
 */
@Slf4j
@Component
public class EvaluationTaskRunner {

    /** judge 的 system 消息：完整评审模板作为 user 消息传入 */
    private static final String JUDGE_SYSTEM_INSTRUCTION =
            "你是严格评审，严格按用户给出的模板、评分规则与输出格式执行，禁止输出模板要求之外的内容。";
    private static final String TEMPLATE_LOCATION = "evaluation/judge-prompt-template.txt";
    /** error_message 列为 TEXT，但异常消息可能带完整 HTTP 响应体，截断防止无意义超长 */
    private static final int MAX_ERROR_LENGTH = 1000;

    private final PromptEvaluationRunRepository runRepository;
    private final PromptEvaluationResultRepository resultRepository;
    private final PromptRepository promptRepository;
    private final EvaluationAiProperties aiProperties;
    private final ChatClient answerChatClient;
    private final ChatClient judgeChatClient;

    /** 评审模板是打包资源，读一次缓存即可 */
    private volatile String judgeTemplateCache;

    public EvaluationTaskRunner(PromptEvaluationRunRepository runRepository,
                                PromptEvaluationResultRepository resultRepository,
                                PromptRepository promptRepository,
                                EvaluationAiProperties aiProperties,
                                @Qualifier("answerChatClient") ChatClient answerChatClient,
                                @Qualifier("judgeChatClient") ChatClient judgeChatClient) {
        this.runRepository = runRepository;
        this.resultRepository = resultRepository;
        this.promptRepository = promptRepository;
        this.aiProperties = aiProperties;
        this.answerChatClient = answerChatClient;
        this.judgeChatClient = judgeChatClient;
    }

    @Async("evaluationExecutor")
    public void execute(Long runId) {
        try {
            runEvaluation(runId);
        } catch (Exception e) {
            log.error("评测批次 {} 执行异常", runId, e);
            failRun(runId, "评测执行异常：" + brief(e));
        }
    }

    private void runEvaluation(Long runId) {
        PromptEvaluationRun run = runRepository.getById(runId);
        if (run == null) {
            log.warn("评测批次 {} 不存在，跳过执行", runId);
            return;
        }
        Prompt prompt = promptRepository.getById(run.getPromptId());
        if (prompt == null || !StringUtils.hasText(prompt.getContent())) {
            failRun(runId, "提示词版本不存在或内容为空，无法答题");
            return;
        }
        String template = loadJudgeTemplate();
        for (PromptEvaluationResult item : resultRepository.listByRunId(runId)) {
            evaluateOne(runId, item, prompt.getContent(), template);
        }
        completeRun(runId);
    }

    /** 单题流程：答题（deepseek）→ 评分（qwen + 模板）→ 写结果 → 递增批次进度 */
    private void evaluateOne(Long runId, PromptEvaluationResult item, String systemPrompt, String template) {
        try {
            String answer;
            try {
                answer = answerChatClient.prompt()
                        .system(systemPrompt)
                        .user(item.getQuestion())
                        .call()
                        .content();
            } catch (Exception e) {
                log.warn("评测批次 {} 题目 {} 答题失败", runId, item.getQuestionId(), e);
                failItem(item, "答题失败：" + brief(e));
                runRepository.increaseProgress(runId, true);
                return;
            }

            // 先落答案快照：后续评审失败时仍可在详情页看到模型答案
            item.setActualAnswer(answer);
            item.setStatus("ANSWERED");
            item.setUpdateAt(LocalDateTime.now());
            resultRepository.updateById(item);

            String report;
            try {
                String userMessage = template
                        .replace("{{GROUND_TRUTH}}", nullToEmpty(item.getExpectedAnswer()))
                        .replace("{{GENERATED_TEXT}}", nullToEmpty(answer));
                report = judgeChatClient.prompt()
                        .system(JUDGE_SYSTEM_INSTRUCTION)
                        .user(userMessage)
                        .call()
                        .content();
            } catch (Exception e) {
                log.warn("评测批次 {} 题目 {} 评审调用失败", runId, item.getQuestionId(), e);
                failItem(item, "评审调用失败：" + brief(e));
                runRepository.increaseProgress(runId, true);
                return;
            }

            item.setJudgeReport(report);
            JudgeReportParser.Verdict verdict = JudgeReportParser.parse(report);
            if (verdict.failed()) {
                // 报告原文保留（judgeReport 已 set，failItem 的 updateById 会一并写入）供人工排查
                failItem(item, verdict.failureReason());
                runRepository.increaseProgress(runId, true);
            } else {
                item.setScore(verdict.score());
                item.setRating(verdict.rating());
                item.setStatus("SCORED");
                item.setUpdateAt(LocalDateTime.now());
                resultRepository.updateById(item);
                runRepository.increaseProgress(runId, false);
            }
        } catch (Exception e) {
            // 写库等意外异常兜底：按失败题计数并继续下一题，避免整批卡死在 RUNNING
            log.error("评测批次 {} 题目 {} 处理异常", runId, item.getQuestionId(), e);
            runRepository.increaseProgress(runId, true);
        }
    }

    /** 收尾：仅按 SCORED 题目计算均分与通过率（FAILED 题 score=NULL 不拉低均分） */
    private void completeRun(Long runId) {
        List<PromptEvaluationResult> summary = resultRepository.listSummaryByRunId(runId);
        int scored = 0;
        int passed = 0;
        long scoreSum = 0;
        for (PromptEvaluationResult r : summary) {
            if ("SCORED".equals(r.getStatus()) && r.getScore() != null) {
                scored++;
                scoreSum += r.getScore();
                if (r.getScore() >= aiProperties.getPassScore()) passed++;
            }
        }
        BigDecimal averageScore = scored == 0 ? null
                : BigDecimal.valueOf(scoreSum).divide(BigDecimal.valueOf(scored), 2, RoundingMode.HALF_UP);
        BigDecimal passRate = scored == 0 ? null
                : BigDecimal.valueOf(passed * 100L).divide(BigDecimal.valueOf(scored), 2, RoundingMode.HALF_UP);

        UpdateWrapper<PromptEvaluationRun> uw = new UpdateWrapper<>();
        uw.eq("id", runId)
                .set("status", "COMPLETED")
                .set("average_score", averageScore)
                .set("pass_rate", passRate)
                .set("finished_at", LocalDateTime.now());
        runRepository.update(uw);
    }

    private void failRun(Long runId, String reason) {
        UpdateWrapper<PromptEvaluationRun> uw = new UpdateWrapper<>();
        uw.eq("id", runId)
                .set("status", "FAILED")
                .set("error_message", truncate(reason))
                .set("finished_at", LocalDateTime.now());
        runRepository.update(uw);
    }

    private void failItem(PromptEvaluationResult item, String reason) {
        item.setStatus("FAILED");
        item.setErrorMessage(truncate(reason));
        item.setUpdateAt(LocalDateTime.now());
        resultRepository.updateById(item);
    }

    private String loadJudgeTemplate() {
        String template = judgeTemplateCache;
        if (template == null) {
            try (InputStream in = new ClassPathResource(TEMPLATE_LOCATION).getInputStream()) {
                template = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new IllegalStateException("评审模板加载失败：" + TEMPLATE_LOCATION, e);
            }
            judgeTemplateCache = template;
        }
        return template;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static String brief(Throwable e) {
        String message = e.getMessage() == null
                ? e.getClass().getSimpleName()
                : e.getClass().getSimpleName() + ": " + e.getMessage();
        return truncate(message);
    }

    private static String truncate(String s) {
        return s != null && s.length() > MAX_ERROR_LENGTH ? s.substring(0, MAX_ERROR_LENGTH) : s;
    }
}
