package com.xianting.chat.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xianting.chat.common.ApiException;
import com.xianting.chat.common.UserContext;
import com.xianting.chat.config.DifyProperties;
import com.xianting.chat.dto.KnowledgeQueryResult;
import com.xianting.chat.dto.RetrievedSource;
import com.xianting.chat.service.KnowledgeRetrievalService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Dify 知识检索实现：以 blocking 模式调用工作流接口 /v1/workflows/run，
 * 请求体为 {"inputs":{"query":...},"response_mode":"blocking","user":...}，
 * 响应为 {"data":{"status","outputs","error",...}}，status 接受 succeeded / partial-succeeded，从 outputs.chunks
 * （[{content, chunk_id, document_name, score}, ...]）解析为 sources 返回，拼接由调用方处理。
 * 超时（I/O 超时、408/504 网关超时）时按指数退避 + 随机抖动重试，最多 5 次。
 */
@Service
public class DifyKnowledgeRetrievalServiceImpl implements KnowledgeRetrievalService {

    private static final Logger log = LoggerFactory.getLogger(DifyKnowledgeRetrievalServiceImpl.class);

    private static final TypeReference<List<RetrievedSource>> SOURCE_LIST = new TypeReference<>() {
    };

    /** 超时后的最大重试次数（不含首次请求） */
    private static final int MAX_RETRY = 5;
    /** 指数退避基数：1s、2s、4s、8s、16s */
    private static final long BACKOFF_BASE_MS = 1_000;
    /** 单次退避上限 */
    private static final long BACKOFF_MAX_MS = 30_000;

    private final DifyProperties properties;
    private final ObjectMapper objectMapper;

    public DifyKnowledgeRetrievalServiceImpl(DifyProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public KnowledgeQueryResult query(String query, Long agentId) {
        if (!StringUtils.hasText(query)) {
            throw new ApiException(400, "检索问题不能为空");
        }
        if (!StringUtils.hasText(properties.getApiKey())) {
            throw new ApiException(503, "未配置 Dify，请设置 DIFY_API_KEY 后重试");
        }

        int retry = 0;
        while (true) {
            try {
                return parseChunks(postToDify(query, agentId));
            } catch (DifyTimeoutException e) {
                if (retry >= MAX_RETRY) {
                    throw new ApiException(504, "Dify 请求超时，已重试 " + MAX_RETRY + " 次仍未成功，请稍后再试");
                }
                retry++;
                long delay = backoffDelayMs(retry);
                log.warn("Dify 请求超时（{}），{}ms 后发起第 {}/{} 次重试", e.getMessage(), delay, retry, MAX_RETRY);
                sleep(delay);
            }
        }
    }

    private String postToDify(String query, Long agentId) {
        try {
            SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
            factory.setConnectTimeout(properties.getConnectTimeoutMs());
            factory.setReadTimeout(properties.getReadTimeoutMs());
            RestClient restClient = RestClient.builder().requestFactory(factory).build();
            return restClient.post()
                    .uri(properties.getBaseUrl() + "/v1/workflows/run")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getApiKey())
                    .body(buildRequest(query, agentId))
                    .retrieve()
                    .body(String.class);
        } catch (ResourceAccessException e) {
            if (isTimeout(e)) {
                throw new DifyTimeoutException("I/O 超时: " + rootMessage(e));
            }
            throw new ApiException(502, "Dify 知识库请求失败，请稍后重试");
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            if (status == 408 || status == 504) {
                throw new DifyTimeoutException("HTTP " + status + " 网关超时");
            }
            log.error("Dify 返回 HTTP {}，响应体: {}", status, e.getResponseBodyAsString());
            throw new ApiException(502, "Dify 知识库请求失败，请稍后重试");
        } catch (RestClientException e) {
            throw new ApiException(502, "Dify 知识库请求失败，请稍后重试");
        }
    }

    /** 指数退避 + 随机抖动：delay = min(base * 2^(retry-1), max) + random(0, delay/2) */
    private static long backoffDelayMs(int retry) {
        long exp = BACKOFF_BASE_MS << Math.min(retry - 1, 20);
        long capped = Math.min(exp, BACKOFF_MAX_MS);
        return capped + ThreadLocalRandom.current().nextLong(capped / 2 + 1);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(502, "Dify 重试等待被中断");
        }
    }

    private static boolean isTimeout(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SocketTimeoutException || t instanceof InterruptedIOException) {
                return true;
            }
            if (containsTimeout(t.getMessage())) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsTimeout(String text) {
        if (text == null) {
            return false;
        }
        String lower = text.toLowerCase();
        return lower.contains("timeout") || lower.contains("timed out") || lower.contains("超时");
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null) {
            t = t.getCause();
        }
        return t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
    }

    /** 内部使用的可重试超时异常，继承 ApiException 以便透传出底层解析逻辑 */
    private static class DifyTimeoutException extends ApiException {
        DifyTimeoutException(String message) {
            super(504, message);
        }
    }

    private Map<String, Object> buildRequest(String query, Long agentId) {
        Long userId = UserContext.get();
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("inputs", Map.of("query", query, "top_k", "3", "agent_id", String.valueOf(agentId)));
        request.put("response_mode", "blocking");
        request.put("user", userId != null ? String.valueOf(userId) : properties.getDefaultUser());
        return request;
    }

    private KnowledgeQueryResult parseChunks(String body) {
        if (!StringUtils.hasText(body)) {
            throw new ApiException(502, "Dify 未返回有效结果");
        }
        List<RetrievedSource> sources;
        try {
            JsonNode data = objectMapper.readTree(body).path("data");
            String status = data.path("status").asText("");
            if (!"succeeded".equals(status) && !"partial-succeeded".equals(status)) {
                String error = data.path("error").asText("");
                throw new ApiException(502, "Dify 工作流执行失败（status=" + status + "）"
                        + (StringUtils.hasText(error) ? ": " + error : ""));
            }
            JsonNode outputs = data.path("outputs");
            JsonNode chunks = outputs.path("chunks");
            if (!chunks.isArray()) {
                log.error("Dify 工作流 outputs 中未找到 chunks 数组，实际 outputs: {}", outputs);
                throw new ApiException(502, "Dify 返回的数据格式不正确");
            }
            sources = objectMapper.convertValue(chunks, SOURCE_LIST);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(502, "Dify 返回的数据格式不正确");
        }
        if (sources.isEmpty()) {
            throw new ApiException(502, "Dify 未返回有效结果");
        }

        KnowledgeQueryResult result = new KnowledgeQueryResult();
        result.setSources(sources);
        return result;
    }
}
