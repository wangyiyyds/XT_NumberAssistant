-- ============================================================================
-- 管理端结构脚本：与客户端 schema.sql 在同一库（video_assistant）共存，全部幂等，
-- 由 spring.sql.init 每次启动重跑。本文件是管理端相关结构的唯一事实源。
--
-- 结构变更记录（一旦改变 SQL 结构，必须在此登记）：
--   2026-11-24  初始版本：新建 t_admin（管理员）、t_plan（套餐）、t_plan_department（套餐-部门关系）
--   2026-11-24  t_user 增加 plan_id 列（BIGINT NULL）+ idx_user_plan 索引：用户所属套餐，
--               客户端 User 实体不映射该列，客户端读写不受影响
--   2026-11-24  新建 t_menu（管理端左侧导航菜单）
--   2026-11-25  下线「菜单管理」功能：菜单改为只读（仅保留 GET /api/menus 供侧栏渲染），
--               删除 /api/menus 的 POST/PUT/DELETE 与 MenuSaveRequest/MenuConverter.toEntity；
--               本文件同步清理历史种下的 path='/menus' 那一行（否则侧栏出现指向已删路由的死链）。
--               菜单内容今后只改这里与 DataSeeder.seedMenus()，不再提供后台编辑入口。
--   2026-12-07  新增提示词评测执行流水线：补录 t_prompt_golden_dataset 历史缺失 DDL（驼峰列名）；
--               新建 t_prompt_evaluation_run（评测批次：进度/均分/通过率汇总）
--               与 t_prompt_evaluation_result（单题结果：模型答案、评审分数/评级、评审报告原文）
-- ============================================================================

CREATE TABLE IF NOT EXISTS t_admin (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    public_id   VARCHAR(64)  NOT NULL UNIQUE,
    username    VARCHAR(64)  NOT NULL UNIQUE,
    password    VARCHAR(256) NOT NULL,
    name        VARCHAR(64),
    disabled    BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS t_plan (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    public_id   VARCHAR(64) NOT NULL UNIQUE,
    name        VARCHAR(64) NOT NULL,
    -- 套餐等级，数字越大功能越全；level 唯一，作为套餐排序与高低比较依据
    level       INT         NOT NULL,
    description VARCHAR(512),
    created_at  TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_plan_level (level)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 套餐-部门(左侧导航)多对多关系：决定每个套餐开放哪些部门给用户。
-- 不建外键：t_department 由客户端维护，避免两端启动顺序耦合；关系清理由 Service 层负责。
CREATE TABLE IF NOT EXISTS t_plan_department (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    plan_id       BIGINT NOT NULL,
    department_id BIGINT NOT NULL,
    UNIQUE KEY uk_plan_department (plan_id, department_id),
    INDEX idx_plan_department_dept (department_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 管理端左侧导航菜单：前端登录后经 /api/menus 读取渲染，只读、无管理界面。
-- 菜单项对应编译期写死的前端路由（frontend-manage/src/router/index.ts），
-- 增删页面必须同时改前端路由，故本表内容以种子数据为唯一事实源，不在后台开放编辑。
-- icon 存 @element-plus/icons-vue 的导出名（如 Cpu），由前端映射成组件。
CREATE TABLE IF NOT EXISTS t_menu (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    public_id   VARCHAR(64)  NOT NULL UNIQUE,
    name        VARCHAR(64)  NOT NULL,
    -- 前端路由路径，全表唯一
    path        VARCHAR(128) NOT NULL,
    icon        VARCHAR(64),
    sort_order  INT          NOT NULL,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_menu_path (path)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 清理历史种子留下的「菜单管理」入口：该页面已下线，前端路由也一并删除，
-- 留着会在侧栏生成一个指向 NotFoundView 的死链。DELETE 天然幂等，可每次启动重跑。
DELETE FROM t_menu WHERE path = '/menus';

-- ----------------------------------------------------------------------------
-- 变更：t_user 增加 plan_id 列 + idx_user_plan 索引（2026-11-24）
-- MySQL 不支持 ALTER TABLE ... ADD COLUMN IF NOT EXISTS，而本脚本每次启动重跑，
-- 故用 information_schema 判断 + PREPARE 动态 SQL 实现幂等；
-- t_user 不存在（全新库未启动过客户端 backend）时跳过。
-- ----------------------------------------------------------------------------
SET @t_user_exists = (SELECT COUNT(*) FROM information_schema.TABLES
                      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_user');

SET @plan_id_exists = (SELECT COUNT(*) FROM information_schema.COLUMNS
                       WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_user' AND COLUMN_NAME = 'plan_id');
SET @ddl = IF(@t_user_exists > 0 AND @plan_id_exists = 0,
              'ALTER TABLE t_user ADD COLUMN plan_id BIGINT NULL DEFAULT NULL',
              'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @idx_plan_exists = (SELECT COUNT(*) FROM information_schema.STATISTICS
                        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_user' AND INDEX_NAME = 'idx_user_plan');
SET @ddl = IF(@t_user_exists > 0 AND @idx_plan_exists = 0,
              'CREATE INDEX idx_user_plan ON t_user (plan_id)',
              'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ----------------------------------------------------------------------------
-- 提示词评测（2026-12-07）
-- ----------------------------------------------------------------------------

-- 黄金数据集（评测题目）：实体 PromptEvaluationQuestion 早已在用，此处补录历史缺失的 DDL。
-- 注意列名是驼峰式（agentId/expectedAnswer/createAt...），与库内其他 snake_case 表不同，
-- 实体侧靠 @TableField 显式映射，改列名必须同步改实体。
CREATE TABLE IF NOT EXISTS t_prompt_golden_dataset (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    agentId        BIGINT      NOT NULL,
    question       TEXT        NOT NULL,
    expectedAnswer TEXT,
    category       VARCHAR(64),
    -- manual-手动录入，file_upload-Excel 导入
    source         VARCHAR(32),
    enabled        BOOLEAN     NOT NULL DEFAULT TRUE,
    createAt       TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updateAt       TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_golden_agent (agentId)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 评测批次：一次「发起评测」= 一行 run + N 行 result。
-- status: RUNNING -> COMPLETED / FAILED；completed/failed 由执行器逐题原子递增，前端据此轮询进度。
-- average_score/pass_rate 只在 COMPLETED 时按 SCORED 题目汇总写入，其余时间为 NULL。
CREATE TABLE IF NOT EXISTS t_prompt_evaluation_run (
    id                 BIGINT AUTO_INCREMENT PRIMARY KEY,
    agent_id           BIGINT      NOT NULL,
    -- 被评测的提示词版本快照：id 指向 t_prompt.id，public_id/version_tag 冗余存储，
    -- 保证提示词后续改版/归档后历史批次仍可展示当时的版本信息
    prompt_id          BIGINT      NOT NULL,
    prompt_public_id   VARCHAR(64) NOT NULL,
    prompt_version_tag VARCHAR(64),
    status             VARCHAR(16) NOT NULL DEFAULT 'RUNNING',
    total              INT         NOT NULL DEFAULT 0,
    completed          INT         NOT NULL DEFAULT 0,
    failed             INT         NOT NULL DEFAULT 0,
    average_score      DECIMAL(5,2) NULL,
    pass_rate          DECIMAL(5,2) NULL,
    error_message      TEXT        NULL,
    started_at         TIMESTAMP   NULL DEFAULT NULL,
    finished_at        TIMESTAMP   NULL DEFAULT NULL,
    createAt           TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_run_agent (agent_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 单题结果：发起时按启用题目批量预插（status=PENDING），执行器逐题更新。
-- status: PENDING -> ANSWERED -> SCORED，任一环节异常 -> FAILED（score 保持 NULL，不记 0 分）。
-- judge_report 存评审模型输出的完整结构化 Markdown 报告，可达数 KB，用 MEDIUMTEXT。
CREATE TABLE IF NOT EXISTS t_prompt_evaluation_result (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    run_id          BIGINT      NOT NULL,
    question_id     BIGINT      NOT NULL,
    -- 题目/期望答案冗余快照：黄金数据集后续修改或删除不影响历史批次回看
    question        TEXT        NOT NULL,
    expected_answer TEXT        NULL,
    actual_answer   TEXT        NULL,
    score           INT         NULL,
    -- 评级按总分重算：优秀(>=85)/良好(70-84)/及格(55-69)/不合格(<55)，不直接信任模型输出
    rating          VARCHAR(16) NULL,
    judge_report    MEDIUMTEXT  NULL,
    status          VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    error_message   TEXT        NULL,
    createAt        TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updateAt        TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_result_run (run_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
