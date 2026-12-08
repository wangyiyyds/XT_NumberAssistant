package com.xianting.manage.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 提示词评测流水线的模型配置（app.evaluation.*）。
 * answer = 答题模型（deepseek），judge = 评审模型（DashScope qwen），
 * 两者都是 OpenAI 兼容协议，api-key 一律来自环境变量，缺失时启动不报错，
 * 发起评测时由 Service 快速失败并给出明确提示。
 */
@Data
@ConfigurationProperties(prefix = "app.evaluation")
public class EvaluationAiProperties {

    private Model answer = new Model();
    private Judge judge = new Judge();
    /** 及格分数线：score >= passScore 记为通过，对齐评审模板「及格(55-69)」下限 */
    private int passScore = 55;

    @Data
    public static class Model {
        private String apiKey;
        private String baseUrl;
        private String model;
    }

    @Data
    public static class Judge extends Model {
        /** 评审温度，低温保证输出格式稳定，默认 0.1 */
        private Double temperature = 0.1;
    }
}
