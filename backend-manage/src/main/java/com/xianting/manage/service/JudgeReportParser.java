package com.xianting.manage.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 评审报告解析器：从 qwen 输出的结构化 Markdown 报告中提取总分并重算评级。
 * 无状态纯静态工具，规则见评审模板「输出格式」。实测模型输出格式不稳定，按以下策略容错：
 * - 匹配前剥离 Markdown 加粗符「*」，兼容「总分：**85 / 100**」等写法。
 * - 总分取最后一个「总分」结论行（模型可能先给错分再自我修正，末次结论才是最终值），校验 0-100。
 * - 结论行含算式时取末个等号后的结果（「总分：4+5+6 = 26 / 100」→ 26），否则取行内首个数字。
 * - 全篇无「总分」结论行时，兜底解析「总计：4+5+6 = 26 / 100」写法。
 * - 评级不信任模型输出，按总分重算（优秀≥85 / 良好70-84 / 及格55-69 / 不合格&lt;55），避免自相矛盾。
 * - 报告含「无法评测」→ 判失败并摘录原因；解析失败 score=NULL（不记 0 分，避免拉低均分），报告原文仍保存。
 * - 命中合规红线时模板规定总分判 0，属正常评分（score=0），不是解析失败。
 */
public final class JudgeReportParser {

    /**
     * 定位「总分：95」「总分=4+5=9」等结论行（加粗符已剥离），组1为冒号/等号后的行内剩余内容。
     * 空白限定为不含换行的 [^\S\n]：实测有报告「总分：」行为空、下一行才是「维度1: 4」，
     * 若用 \s* 会跨行把维度行的 1 误当总分。
     */
    private static final Pattern SCORE_ANCHOR_PATTERN = Pattern.compile("总分[^\\S\\n]*[:：=][^\\S\\n]*([^\\n]*)");
    /** 兜底结论行：实测模型偶发只写「总计：4+5+6 = 26 / 100」而不给「总分：N」 */
    private static final Pattern SUM_ANCHOR_PATTERN = Pattern.compile("总计[^\\S\\n]*[:：=][^\\S\\n]*([^\\n]*)");
    /** 结论行内算式的最终值：「4+5+6 = 26 / 100」→ 26；负向前瞻防止把 1000 误解析成 100 */
    private static final Pattern SUM_EQUALS_PATTERN = Pattern.compile("=\\s*(\\d{1,3})(?!\\d)");
    /** 结论行内的简单分值：「95 / 100」→ 95 */
    private static final Pattern FIRST_NUMBER_PATTERN = Pattern.compile("(\\d{1,3})(?!\\d)");

    private static final int MAX_EXCERPT_LENGTH = 200;

    private JudgeReportParser() {
    }

    /** 解析结论：failed()=true 时 score/rating 为 null，failureReason 给出原因 */
    public record Verdict(Integer score, String rating, String failureReason) {
        public boolean failed() {
            return score == null;
        }
    }

    public static Verdict parse(String report) {
        if (report == null || report.isBlank()) {
            return new Verdict(null, null, "评审报告为空");
        }
        if (report.contains("无法评测")) {
            return new Verdict(null, null, excerptUnableLine(report));
        }
        Integer score = extractScore(report.replace("*", ""));
        if (score == null) {
            return new Verdict(null, null, "报告中未解析到总分");
        }
        if (score < 0 || score > 100) {
            return new Verdict(null, null, "总分越界：" + score);
        }
        return new Verdict(score, ratingOf(score), null);
    }

    /** 先找「总分」结论行，找不到再兜底「总计」结论行 */
    private static Integer extractScore(String plain) {
        Integer score = lastAnchorValue(SCORE_ANCHOR_PATTERN, plain);
        return score != null ? score : lastAnchorValue(SUM_ANCHOR_PATTERN, plain);
    }

    /**
     * 取最后一个结论行的分值：实测模型会先给错分再自我修正（如先写 8 分后改判 13 分），末次结论才是最终值。
     * 行内含「= N」算式时取末个等号后的结果（「4+5+6 = 26 / 100」→ 26），否则取行内首个数字（「95 / 100」→ 95）。
     */
    private static Integer lastAnchorValue(Pattern anchorPattern, String plain) {
        Matcher anchor = anchorPattern.matcher(plain);
        Integer last = null;
        while (anchor.find()) {
            String segment = anchor.group(1);
            Integer value = lastGroup(SUM_EQUALS_PATTERN, segment);
            if (value == null) {
                Matcher m = FIRST_NUMBER_PATTERN.matcher(segment);
                if (m.find()) {
                    value = Integer.parseInt(m.group(1));
                }
            }
            if (value != null) {
                last = value;
            }
        }
        return last;
    }

    private static Integer lastGroup(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        Integer last = null;
        while (matcher.find()) {
            last = Integer.parseInt(matcher.group(1));
        }
        return last;
    }

    /** 按总分重算评级，与评审模板的评级区间一致 */
    public static String ratingOf(int score) {
        if (score >= 85) {
            return "优秀";
        }
        if (score >= 70) {
            return "良好";
        }
        if (score >= 55) {
            return "及格";
        }
        return "不合格";
    }

    /** 摘录含「无法评测」的那一行作为失败原因，超长截断 */
    private static String excerptUnableLine(String report) {
        for (String line : report.split("\\R")) {
            int idx = line.indexOf("无法评测");
            if (idx >= 0) {
                String excerpt = line.substring(idx).trim();
                return excerpt.length() > MAX_EXCERPT_LENGTH
                        ? excerpt.substring(0, MAX_EXCERPT_LENGTH)
                        : excerpt;
            }
        }
        return "无法评测";
    }
}
