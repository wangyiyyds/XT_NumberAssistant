package com.xianting.manage.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.xianting.manage.common.ApiException;
import com.xianting.manage.common.PageResult;
import com.xianting.manage.converter.PromptConverter;
import com.xianting.manage.converter.PromptEvaluationConverter;
import com.xianting.manage.dto.EvaluationBatchAddResultDto;
import com.xianting.manage.dto.EvaluationBatchCreateRequest;
import com.xianting.manage.dto.EvaluationCreateRequest;
import com.xianting.manage.dto.EvaluationSaveRequest;
import com.xianting.manage.dto.PromptDetailDto;
import com.xianting.manage.dto.PromptDto;
import com.xianting.manage.dto.PromptEvaluationDto;
import com.xianting.manage.dto.PromptQuestionImportOutputDto;
import com.xianting.manage.dto.PromptSaveRequest;
import com.xianting.manage.entity.Agent;
import com.xianting.manage.entity.Prompt;
import com.xianting.manage.entity.PromptEvaluationQuestion;
import com.xianting.manage.mapper.PromptMapper;
import com.xianting.manage.repository.AgentRepository;
import com.xianting.manage.repository.PromptEvaluationQuestionRepository;
import com.xianting.manage.repository.PromptRepository;
import com.xianting.manage.service.PromptService;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 提示词版本管理：状态机 DRAFT -> ACTIVE -> ARCHIVED。
 *
 * 版本迭代规则（对应需求「提示词->自动更新库，包括库中的版本自动更新迭代」）：
 * - 新建草稿即分配 version = max + 1（uk_agent_version 防撞号）
 * - 发布：事务内先把该智能体当前 ACTIVE 归档，再把草稿置 ACTIVE；
 *   两事务并发发布时由虚拟列唯一索引 uk_agent_active 兜底，后提交者 409
 * - 回滚：历史版本不可变，以目标 ARCHIVED 版本内容生成新的 ACTIVE 版本
 * - 客户端 AiServiceImpl 只读 status='ACTIVE' 的 content，发布即生效，客户端零改动
 */
@Service
public class PromptServiceImpl implements PromptService {

    private final PromptRepository promptRepository;
    private final PromptMapper promptMapper;
    private final AgentRepository agentRepository;
    private final PromptConverter promptConverter;
    private final PromptEvaluationQuestionRepository evaluationRepository;
    private final PromptEvaluationConverter evaluationConverter;

    public PromptServiceImpl(PromptRepository promptRepository, PromptMapper promptMapper,
                             AgentRepository agentRepository, PromptConverter promptConverter,
                             PromptEvaluationQuestionRepository evaluationRepository,
                             PromptEvaluationConverter evaluationConverter) {
        this.promptRepository = promptRepository;
        this.promptMapper = promptMapper;
        this.agentRepository = agentRepository;
        this.promptConverter = promptConverter;
        this.evaluationRepository = evaluationRepository;
        this.evaluationConverter = evaluationConverter;
    }

    @Override
    public List<PromptDto> listByAgent(String agentPublicId) {
        Agent agent = requireAgent(agentPublicId);
        List<Prompt> prompts = promptRepository.listByAgentIdOrderByVersionDesc(agent.getId());
        if (prompts.isEmpty()) return List.of();
        // 批量解析血缘版本号，避免 N+1
        Set<Long> parentIds = new HashSet<>();
        for (Prompt p : prompts) {
            if (p.getParentPromptId() != null) parentIds.add(p.getParentPromptId());
        }
        Map<Long, Integer> versionById = parentIds.isEmpty() ? Map.of()
                : promptRepository.listByIds(parentIds).stream()
                        .collect(Collectors.toMap(Prompt::getId, Prompt::getVersion, (a, b) -> a));
        return prompts.stream()
                .map(p -> promptConverter.toDto(p, agent.getPublicId(),
                        p.getParentPromptId() == null ? null : versionById.get(p.getParentPromptId())))
                .toList();
    }

    @Override
    public PromptDetailDto detail(String publicId) {
        Prompt prompt = requireByPublicId(publicId);
        Agent agent = agentRepository.getById(prompt.getAgentId());
        Integer parentVersion = null;
        if (prompt.getParentPromptId() != null) {
            Prompt parent = promptRepository.getById(prompt.getParentPromptId());
            parentVersion = parent == null ? null : parent.getVersion();
        }
        return promptConverter.toDetailDto(prompt, agent == null ? null : agent.getPublicId(), parentVersion);
    }

    @Override
    public PromptDetailDto createDraft(String agentPublicId, PromptSaveRequest request, String adminUsername) {
        Agent agent = requireAgent(agentPublicId);
        // 正文必填由 PromptSaveRequest 注解校验
        // 血缘默认挂当前 ACTIVE 版本；没有 ACTIVE 时挂最新版本（version 降序首条）
        Prompt parent = promptRepository.findActiveByAgentId(agent.getId());
        if (parent == null) {
            List<Prompt> all = promptRepository.listByAgentIdOrderByVersionDesc(agent.getId());
            parent = all.isEmpty() ? null : all.get(0);
        }

        Prompt draft = new Prompt();
        draft.setPublicId(UUID.randomUUID().toString());
        draft.setAgentId(agent.getId());
        draft.setVersion(promptMapper.maxVersionByAgentId(agent.getId()) + 1);
        draft.setVersionTag(request.getVersionTag());
        draft.setName(request.getName());
        draft.setDescription(request.getDescription());
        draft.setPromptType("SYSTEM");
        draft.setContent(request.getContent());
        if (parent != null) {
            draft.setParentPromptId(parent.getId());
            // JSON 配置从血缘版本继承，保持迭代连续性
            draft.setVariables(parent.getVariables());
            draft.setModelConfig(parent.getModelConfig());
        }
        draft.setStatus("DRAFT");
        draft.setCreatedBy(adminUsername);
        draft.setUpdatedBy(adminUsername);
        promptRepository.save(draft);
        return detail(draft.getPublicId());
    }

    @Override
    public PromptDetailDto updateDraft(String publicId, PromptSaveRequest request, String adminUsername) {
        Prompt prompt = requireByPublicId(publicId);
        if (!"DRAFT".equals(prompt.getStatus())) {
            throw new ApiException(409, "已发布版本不可修改，请另存新版本");
        }
        prompt.setName(request.getName());
        prompt.setDescription(request.getDescription());
        prompt.setVersionTag(request.getVersionTag());
        prompt.setContent(request.getContent());
        prompt.setUpdatedBy(adminUsername);
        promptRepository.updateById(prompt);
        return detail(publicId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PromptDetailDto publish(String publicId, String adminUsername) {
        Prompt prompt = requireByPublicId(publicId);
        if ("ACTIVE".equals(prompt.getStatus())) {
            throw new ApiException(400, "该版本已是当前生效版本");
        }
        if ("ARCHIVED".equals(prompt.getStatus())) {
            throw new ApiException(409, "历史归档版本不可直接发布，请使用回滚");
        }
        // 先归档当前 ACTIVE（可能不存在，影响行数 0 也合法），再激活草稿；
        // 顺序不能反，否则同事务内两条 ACTIVE 会触发 uk_agent_active
        archiveCurrentActive(prompt.getAgentId(), prompt.getId(), adminUsername);
        prompt.setStatus("ACTIVE");
        prompt.setPublishedAt(LocalDateTime.now());
        prompt.setUpdatedBy(adminUsername);
        promptRepository.updateById(prompt);
        return detail(publicId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PromptDetailDto rollback(String publicId, String adminUsername) {
        Prompt target = requireByPublicId(publicId);
        if ("DRAFT".equals(target.getStatus())) {
            throw new ApiException(400, "草稿尚未发布，不能回滚，请直接发布该草稿");
        }
        if ("ACTIVE".equals(target.getStatus())) {
            throw new ApiException(400, "该版本已是当前生效版本，无需回滚");
        }
        // 历史版本不可变：以其内容为蓝本生成新的 ACTIVE 版本
        archiveCurrentActive(target.getAgentId(), null, adminUsername);
        Prompt next = new Prompt();
        next.setPublicId(UUID.randomUUID().toString());
        next.setAgentId(target.getAgentId());
        next.setVersion(promptMapper.maxVersionByAgentId(target.getAgentId()) + 1);
        next.setName(target.getName());
        next.setDescription("回滚自 v" + target.getVersion());
        next.setPromptType(target.getPromptType() == null ? "SYSTEM" : target.getPromptType());
        next.setContent(target.getContent());
        next.setVariables(target.getVariables());
        next.setModelConfig(target.getModelConfig());
        next.setStatus("ACTIVE");
        next.setParentPromptId(target.getId());
        next.setPublishedAt(LocalDateTime.now());
        next.setCreatedBy(adminUsername);
        next.setUpdatedBy(adminUsername);
        promptRepository.save(next);
        return detail(next.getPublicId());
    }

    @Override
    public PageResult<PromptEvaluationDto> getEvaluationByPage(String agentPublicId, long page, long size,
                                                               String keyword) {
        Agent agent = requireAgent(agentPublicId);
        Page<PromptEvaluationQuestion> p = evaluationRepository.pageByConditions(
                page, size, agent.getId(), keyword);
        List<PromptEvaluationDto> rows = p.getRecords().stream()
                .map(q -> evaluationConverter.toDto(q, agent.getPublicId()))
                .toList();
        return PageResult.of(p, rows);
    }

    @Override
    public PromptEvaluationDto addEvaluation(String agentPublicId, EvaluationCreateRequest request) {
        Agent agent = requireAgent(agentPublicId);
        String question = request.getQuestion().trim();
        // question 是黄金数据集的业务自然键，同智能体下不允许重复
        if (evaluationRepository.findByAgentIdAndQuestion(agent.getId(), question) != null) {
            throw new ApiException(409, "该问题已存在，请直接编辑原记录");
        }
        PromptEvaluationQuestion q = new PromptEvaluationQuestion();
        q.setAgentId(agent.getId());
        q.setQuestion(question);
        q.setExpectedAnswer(request.getExpectedAnswer());
        q.setCategory(request.getCategory());
        q.setSource("manual");
        q.setEnabled(request.getEnabled() == null || request.getEnabled());
        LocalDateTime now = LocalDateTime.now();
        q.setCreateAt(now);
        q.setUpdateAt(now);
        evaluationRepository.save(q);
        return evaluationConverter.toDto(q, agent.getPublicId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public EvaluationBatchAddResultDto batchAddEvaluations(String agentPublicId,
                                                           EvaluationBatchCreateRequest request) {
        Agent agent = requireAgent(agentPublicId);
        String source = request.getSource() == null ? "file_upload" : request.getSource();

        // items 内部 question 重复时后写覆盖先写，与 import 解析「只保留最后一条」规则一致
        Map<String, EvaluationCreateRequest> merged = new LinkedHashMap<>();
        for (EvaluationCreateRequest item : request.getItems()) {
            merged.put(item.getQuestion().trim(), item);
        }
        // 批量查库中已存在的 question，避免逐条查重 N+1；重复脏数据取 id 最小一条
        Map<String, PromptEvaluationQuestion> existingByQuestion =
                evaluationRepository.listByAgentIdAndQuestions(agent.getId(), merged.keySet()).stream()
                        .collect(Collectors.toMap(e -> e.getQuestion().trim(), e -> e,
                                (a, b) -> a.getId() <= b.getId() ? a : b));

        LocalDateTime now = LocalDateTime.now();
        int inserted = 0;
        int updated = 0;
        for (Map.Entry<String, EvaluationCreateRequest> entry : merged.entrySet()) {
            EvaluationCreateRequest item = entry.getValue();
            PromptEvaluationQuestion existing = existingByQuestion.get(entry.getKey());
            if (existing != null) {
                // upsert 更新分支：source 保持原值，enabled 为 null 表示不修改
                existing.setExpectedAnswer(item.getExpectedAnswer());
                existing.setCategory(item.getCategory());
                if (item.getEnabled() != null) existing.setEnabled(item.getEnabled());
                existing.setUpdateAt(now);
                evaluationRepository.updateById(existing);
                updated++;
            } else {
                PromptEvaluationQuestion q = new PromptEvaluationQuestion();
                q.setAgentId(agent.getId());
                q.setQuestion(entry.getKey());
                q.setExpectedAnswer(item.getExpectedAnswer());
                q.setCategory(item.getCategory());
                q.setSource(source);
                q.setEnabled(item.getEnabled() == null || item.getEnabled());
                q.setCreateAt(now);
                q.setUpdateAt(now);
                evaluationRepository.save(q);
                inserted++;
            }
        }
        EvaluationBatchAddResultDto result = new EvaluationBatchAddResultDto();
        result.setTotal(request.getItems().size());
        result.setInserted(inserted);
        result.setUpdated(updated);
        return result;
    }

    @Override
    public PromptEvaluationDto updateEvaluation(Long id, EvaluationSaveRequest request) {
        PromptEvaluationQuestion q = requireEvaluation(id);
        // 必填/长度由 EvaluationSaveRequest 注解校验；enabled 为 null 表示不修改
        q.setQuestion(request.getQuestion());
        q.setExpectedAnswer(request.getExpectedAnswer());
        q.setCategory(request.getCategory());
        if (request.getEnabled() != null) {
            q.setEnabled(request.getEnabled());
        }
        evaluationRepository.updateById(q);
        return toEvaluationDto(q);
    }

    @Override
    public PromptEvaluationDto setEvaluationEnabled(Long id, boolean enabled) {
        PromptEvaluationQuestion q = requireEvaluation(id);
        q.setEnabled(enabled);
        evaluationRepository.updateById(q);
        return toEvaluationDto(q);
    }

    @Override
    public void deleteEvaluation(Long id) {
        requireEvaluation(id);
        evaluationRepository.removeById(id);
    }

    /** Excel/CSV 无效单元格的占位值，出现该值的行会被标记为异常行 */
    private static final String EMPTY_PLACEHOLDER = "无内容";

    @Override
    public List<PromptQuestionImportOutputDto> parseEvaluationExcel(String agentPublicId, MultipartFile file) {
        Agent agent = requireAgent(agentPublicId);
        if (file == null || file.isEmpty()) throw new ApiException(400, "请上传Excel/CSV文件");
        try {
            List<String[]> rows = isCsvFile(file) ? readCsvRows(file) : readExcelRows(file);
            return assembleImportRows(agent, rows);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(400, "文件解析失败，请确认为有效的 .xls/.xlsx/.csv 文件");
        }
    }

    /** 文件名后缀或 Content-Type 命中 csv 即按 CSV 解析 */
    private boolean isCsvFile(MultipartFile file) {
        String name = file.getOriginalFilename();
        if (name != null && name.toLowerCase().endsWith(".csv")) return true;
        String contentType = file.getContentType();
        return contentType != null && contentType.toLowerCase().contains("csv");
    }

    /** 逐行读首个 Sheet，转为字符串数组；空行保留 null 占位以对齐展示行号 */
    private List<String[]> readExcelRows(MultipartFile file) throws IOException {
        try (Workbook workbook = WorkbookFactory.create(file.getInputStream())) {
            Sheet sheet = workbook.getSheetAt(0);
            List<String[]> rows = new ArrayList<>();
            for (int i = 0; i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                if (row == null) {
                    rows.add(null);
                    continue;
                }
                String[] values = new String[Math.max(row.getLastCellNum(), 0)];
                for (int c = 0; c < values.length; c++) {
                    values[c] = cellToString(row.getCell(c));
                }
                rows.add(values);
            }
            return rows;
        }
    }

    private List<String[]> readCsvRows(MultipartFile file) throws IOException {
        return parseCsv(decodeCsvBytes(file.getBytes()));
    }

    /** 去除 UTF-8 BOM 后优先按 UTF-8 严格解码，失败回退 GBK（Excel 另存的中文 CSV 常见编码） */
    private String decodeCsvBytes(byte[] bytes) {
        int offset = bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF ? 3 : 0;
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset))
                    .toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, offset, bytes.length - offset, Charset.forName("GBK"));
        }
    }

    /** RFC 4180 风格解析：支持引号包裹字段、引号内逗号/换行、"" 转义；兼容 CRLF/LF */
    private List<String[]> parseCsv(String content) {
        List<String[]> rows = new ArrayList<>();
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        int i = 0;
        while (i < content.length()) {
            char ch = content.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < content.length() && content.charAt(i + 1) == '"') {
                        field.append('"');
                        i += 2;
                        continue;
                    }
                    inQuotes = false;
                } else {
                    field.append(ch);
                }
                i++;
                continue;
            }
            switch (ch) {
                case '"' -> {
                    inQuotes = true;
                    i++;
                }
                case ',' -> {
                    fields.add(field.toString());
                    field.setLength(0);
                    i++;
                }
                // \r 直接忽略：行尾统一由 \n 收行，文件以 \r 结尾时走末尾 flush
                case '\r' -> i++;
                case '\n' -> {
                    fields.add(field.toString());
                    field.setLength(0);
                    rows.add(fields.toArray(new String[0]));
                    fields = new ArrayList<>();
                    i++;
                }
                default -> {
                    field.append(ch);
                    i++;
                }
            }
        }
        // 最后一行无换行符结尾时补收
        if (field.length() > 0 || !fields.isEmpty()) {
            fields.add(field.toString());
            rows.add(fields.toArray(new String[0]));
        }
        return rows;
    }

    /** 表头定位三列（忽略大小写、不受列顺序影响）后逐行组装 DTO，Excel/CSV 共用 */
    private List<PromptQuestionImportOutputDto> assembleImportRows(Agent agent, List<String[]> rows) {
        if (rows.isEmpty() || rows.get(0) == null) throw new ApiException(400, "文件内容为空，缺少表头行");
        String[] header = rows.get(0);
        Map<String, Integer> columns = new HashMap<>();
        for (int c = 0; c < header.length; c++) {
            String name = trimToNull(header[c]);
            if (name != null) columns.put(name.toLowerCase(), c);
        }
        Integer questionIdx = columns.get("question");
        Integer answerIdx = columns.get("expected_answer");
        Integer categoryIdx = columns.get("category");
        if (questionIdx == null || answerIdx == null || categoryIdx == null) {
            throw new ApiException(400, "表头必须包含 question、expected_answer、category 三列");
        }

        // LinkedHashMap：相同 question 的行后写覆盖先写，天然满足「只保留最后一条」
        Map<String, PromptQuestionImportOutputDto> byQuestion = new LinkedHashMap<>();
        for (int i = 1; i < rows.size(); i++) {
            String[] row = rows.get(i);
            if (row == null) continue;
            String question = trimToNull(fieldAt(row, questionIdx));
            String answer = trimToNull(fieldAt(row, answerIdx));
            String category = trimToNull(fieldAt(row, categoryIdx));
            // 整行三列均无值的占位格式行直接跳过
            if (question == null && answer == null && category == null) continue;

            List<String> emptyColumns = new ArrayList<>();
            PromptQuestionImportOutputDto dto = new PromptQuestionImportOutputDto();
            dto.setAgentId(agent.getPublicId());
            dto.setQuestion(placeholderIfNull(question, "question", emptyColumns));
            dto.setExpectedAnswer(placeholderIfNull(answer, "expected_answer", emptyColumns));
            dto.setCategory(placeholderIfNull(category, "category", emptyColumns));
            dto.setRowNumber(i + 1); // 展示行号，表头为第 1 行
            if (emptyColumns.isEmpty()) {
                dto.setEvaluation(true);
            } else {
                dto.setEvaluation(false);
                dto.setEvaluationMessage(String.join("、", emptyColumns) + "当前值不能为空");
            }
            byQuestion.put(dto.getQuestion(), dto);
        }
        return new ArrayList<>(byQuestion.values());
    }

    /** 越界列视为无值（CSV 行尾缺列时常见） */
    private String fieldAt(String[] row, int idx) {
        return idx < row.length ? row[idx] : null;
    }

    /** null / 空白 -> null，其余 trim 后返回 */
    private String trimToNull(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 无效值用「无内容」占位，并记录空值列名用于异常行提示 */
    private String placeholderIfNull(String value, String column, List<String> emptyColumns) {
        if (value != null) return value;
        emptyColumns.add(column);
        return EMPTY_PLACEHOLDER;
    }

    /** 单元格统一转字符串：公式列读缓存结果，数值列去科学计数法，日期列转 LocalDateTime */
    private String cellToString(Cell cell) {
        if (cell == null) return null;
        CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
        return switch (type) {
            case STRING -> cell.getStringCellValue();
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case NUMERIC -> DateUtil.isCellDateFormatted(cell)
                    ? cell.getLocalDateTimeCellValue().toString()
                    : BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros().toPlainString();
            default -> null;
        };
    }

    /** 单行回显：解析归属智能体 publicId 后转 DTO */
    private PromptEvaluationDto toEvaluationDto(PromptEvaluationQuestion q) {
        Agent agent = agentRepository.getById(q.getAgentId());
        return evaluationConverter.toDto(q, agent == null ? null : agent.getPublicId());
    }

    private PromptEvaluationQuestion requireEvaluation(Long id) {
        if (id == null) throw new ApiException(400, "评测数据 id 必填");
        PromptEvaluationQuestion q = evaluationRepository.getById(id);
        if (q == null) throw new ApiException(404, "评测数据不存在");
        return q;
    }

    /**
     * 条件更新归档该智能体当前的 ACTIVE 版本：
     * UPDATE t_prompt SET status='ARCHIVED', archived_at=?, updated_by=?
     * WHERE agent_id=? AND status='ACTIVE' [AND id != excludeId]
     * 并发发布时后提交者在激活步骤触发 uk_agent_active -> DuplicateKeyException -> 409
     */
    private void archiveCurrentActive(Long agentId, Long excludePromptId, String adminUsername) {
        Prompt archive = new Prompt();
        archive.setStatus("ARCHIVED");
        archive.setArchivedAt(LocalDateTime.now());
        archive.setUpdatedBy(adminUsername);
        UpdateWrapper<Prompt> uw = new UpdateWrapper<>();
        uw.eq("agent_id", agentId).eq("status", "ACTIVE");
        if (excludePromptId != null) {
            uw.ne("id", excludePromptId);
        }
        promptRepository.update(archive, uw);
    }

    private Prompt requireByPublicId(String publicId) {
        if (publicId == null || publicId.isBlank()) throw new ApiException(400, "提示词标识必填");
        Prompt prompt = promptRepository.findByPublicId(publicId);
        if (prompt == null) throw new ApiException(404, "提示词版本不存在");
        return prompt;
    }

    private Agent requireAgent(String agentPublicId) {
        if (agentPublicId == null || agentPublicId.isBlank()) throw new ApiException(400, "智能体标识必填");
        Agent agent = agentRepository.findByPublicId(agentPublicId);
        if (agent == null) throw new ApiException(404, "智能体不存在");
        return agent;
    }
}
