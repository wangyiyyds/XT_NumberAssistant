package com.xianting.manage.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 提示词黄金数据集（评测数据）条目，归属于某个智能体。
 * 注意：t_prompt_golden_dataset 的列名是驼峰式（agentId、createAt 等），
 * 与项目其他 snake_case 表不同，因此多词字段必须用 @TableField 显式指定列名，
 * 否则 MyBatis-Plus 会按默认规则映射成 agent_id / create_at 导致 SQL 报错。
 */
@Data
@TableName("t_prompt_golden_dataset")
public class PromptEvaluationQuestion {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 归属智能体，FK -> t_agent.id */
    @TableField("agentId")
    private Long agentId;
    /** 评测问题 */
    private String question;
    /** 预期回答 */
    @TableField("expectedAnswer")
    private String expectedAnswer;
    /** 分类 */
    private String category;
    /** 来源：manual-手动，file_upload-文件上传 */
    private String source;
    /** 是否参与评测：true-参与，false-不参与 */
    private Boolean enabled;
    @TableField("createAt")
    private LocalDateTime createAt;
    @TableField("updateAt")
    private LocalDateTime updateAt;
}
