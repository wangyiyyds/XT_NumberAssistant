package com.xianting.chat.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Dify Agentic RAG 应用调用配置，前缀 app.dify。 */
@Data
@Component
@ConfigurationProperties(prefix = "app.dify")
public class DifyProperties {

    /** Dify 服务地址，例如 https://localhost 或 http://localhost */
    private String baseUrl = "https://localhost";

    /** Dify「应用」API Key（app- 开头），不是知识库 Key */
    private String apiKey = "";

    private int connectTimeoutMs = 10_000;

    /** Agentic loop 可能较久，读超时放宽 */
    private int readTimeoutMs = 300_000;

    /** Dify 必填的 user 标识兜底（无登录上下文时使用） */
    private String defaultUser = "xianting-backend";
}
