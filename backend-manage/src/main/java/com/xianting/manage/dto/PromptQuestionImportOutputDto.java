package com.xianting.manage.dto;

import lombok.Data;

@Data
public class PromptQuestionImportOutputDto {
    private String question;
    private String expectedAnswer;
    private String category;
    private int rowNumber;
    private boolean evaluation;
    private String agentId;
    private String evaluationMessage;
}
