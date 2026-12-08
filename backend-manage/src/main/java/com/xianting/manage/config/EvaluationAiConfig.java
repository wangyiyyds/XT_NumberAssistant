package com.xianting.manage.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.model.SimpleApiKey;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * 评测流水线的两套 ChatClient：
 * - answerChatClient：deepseek，答题（system=提示词版本 content，user=题目）
 * - judgeChatClient：DashScope qwen-plus，评审（低温、严格按评审模板输出）
 * OpenAI 自动装配已在 application.yml 排除，这里全部手动构建；
 * Bean 创建不校验 api-key，保证密钥未配置时应用仍能正常启动。
 */
@Configuration
@EnableConfigurationProperties(EvaluationAiProperties.class)
public class EvaluationAiConfig {

    /** 密钥缺失时的占位值：Bean 照常创建，Service 发起评测前会先校验并快速失败 */
    private static final String MISSING_KEY_PLACEHOLDER = "not-configured";

    @Bean("answerChatClient")
    public ChatClient answerChatClient(EvaluationAiProperties props) {
        return buildChatClient(props.getAnswer(), null);
    }

    @Bean("judgeChatClient")
    public ChatClient judgeChatClient(EvaluationAiProperties props) {
        return buildChatClient(props.getJudge(), props.getJudge().getTemperature());
    }

    private static ChatClient buildChatClient(EvaluationAiProperties.Model cfg, Double temperature) {
        OpenAiApi api = OpenAiApi.builder()
                .baseUrl(cfg.getBaseUrl())
                .apiKey(new SimpleApiKey(
                        StringUtils.hasText(cfg.getApiKey()) ? cfg.getApiKey() : MISSING_KEY_PLACEHOLDER))
                .build();
        OpenAiChatOptions.Builder options = OpenAiChatOptions.builder().model(cfg.getModel());
        if (temperature != null) {
            options.temperature(temperature);
        }
        OpenAiChatModel model = OpenAiChatModel.builder()
                .openAiApi(api)
                .defaultOptions(options.build())
                .build();
        return ChatClient.builder(model).build();
    }
}
