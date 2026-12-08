package com.xianting.manage.service;

import com.xianting.manage.common.PageResult;
import com.xianting.manage.dto.EvaluationBatchAddResultDto;
import com.xianting.manage.dto.EvaluationBatchCreateRequest;
import com.xianting.manage.dto.EvaluationCreateRequest;
import com.xianting.manage.dto.EvaluationSaveRequest;
import com.xianting.manage.dto.PromptDetailDto;
import com.xianting.manage.dto.PromptDto;
import com.xianting.manage.dto.PromptEvaluationDto;
import com.xianting.manage.dto.PromptQuestionImportOutputDto;
import com.xianting.manage.dto.PromptSaveRequest;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public interface PromptService {

    /** 某智能体的全部提示词版本（version 降序，不含正文） */
    List<PromptDto> listByAgent(String agentPublicId);

    /** 单个版本详情（含正文） */
    PromptDetailDto detail(String publicId);

    /**
     * 新建草稿版本：version = 当前最大版本 + 1，血缘默认挂当前 ACTIVE 版本，
     * variables/modelConfig 从血缘版本复制。
     */
    PromptDetailDto createDraft(String agentPublicId, PromptSaveRequest request, String adminUsername);

    /** 编辑草稿：仅 DRAFT 可改，ACTIVE/ARCHIVED 拒绝（409） */
    PromptDetailDto updateDraft(String publicId, PromptSaveRequest request, String adminUsername);

    /**
     * 发布草稿：事务内先归档该智能体当前 ACTIVE 版本，再把草稿置为 ACTIVE。
     * 并发双发布由 uk_agent_active 唯一索引兜底（DuplicateKeyException -> 409）。
     * 客户端 AiServiceImpl 只读 ACTIVE 版本，发布后立即生效，客户端零改动。
     */
    PromptDetailDto publish(String publicId, String adminUsername);

    /**
     * 回滚到历史版本：以目标 ARCHIVED 版本的内容生成一个新的 ACTIVE 版本
     * （version = max + 1，parent 指向目标版本），历史版本本身不可变。
     */
    PromptDetailDto rollback(String publicId, String adminUsername);

    /**
     * 分页检索某智能体的评测数据（黄金数据集），
     * keyword 可选，同时模糊匹配 question 或 expectedAnswer，createAt 降序。
     */
    PageResult<PromptEvaluationDto> getEvaluationByPage(String agentPublicId, long page, long size,
                                                        String keyword);

    /**
     * 单条添加评测数据：source 固定 manual，enabled 为 null 时默认 true；
     * 同智能体下已存在相同 question 时拒绝（409），避免黄金数据集内自然键重复。
     */
    PromptEvaluationDto addEvaluation(String agentPublicId, EvaluationCreateRequest request);

    /**
     * 批量添加评测数据（事务内按 question upsert）：
     * - 库中不存在 -> 插入（source 取请求值，默认 file_upload；enabled 为 null 时默认 true）
     * - 库中已存在相同 question -> 更新预期回答/分类（enabled 为 null 时不修改，source 不变）
     * - items 内部 question 重复时后一条覆盖前一条，与 import 解析的去重规则一致
     * 返回 total/inserted/updated 汇总。
     */
    EvaluationBatchAddResultDto batchAddEvaluations(String agentPublicId, EvaluationBatchCreateRequest request);

    /** 编辑评测数据（问题 / 预期回答 / 分类，enabled 为 null 时不修改） */
    PromptEvaluationDto updateEvaluation(Long id, EvaluationSaveRequest request);

    /** 停用/启用评测数据（enabled=false 即停用，不参与评测） */
    PromptEvaluationDto setEvaluationEnabled(Long id, boolean enabled);

    /** 删除评测数据（表无软删标记，物理删除） */
    void deleteEvaluation(Long id);

    /**
     * 解析前端上传的评测题目文件，支持 Excel（.xls/.xlsx）与 CSV（.csv，
     * UTF-8/GBK 编码，兼容引号包裹与内嵌逗号/换行），表头三列：
     * question / expected_answer / category，只解析回显、不落库。规则：
     * - 校验 agentPublicId 归属智能体存在，每行 agentId 回填该 publicId
     * - question 完全相同的行只保留最后一条
     * - 任一值为 null / 空串时用「无内容」占位，并把该行标记为异常行
     *   （evaluation=false，evaluationMessage 提示当前值不能为空）
     */
    List<PromptQuestionImportOutputDto> parseEvaluationExcel(String agentPublicId, MultipartFile file);
}
