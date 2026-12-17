package com.xianting.chat.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/** Dify 检索接口返回的单条 chunk。 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class RetrievedSource {
    private String content;
    @JsonProperty("chunk_id")
    private String chunkId;
    /** 来源文档名，工作流接口返回字段为 document_name */
    @JsonAlias("document_name")
    private String source;
    private Double score;
}
