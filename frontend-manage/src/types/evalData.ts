/** 评测数据（Golden Dataset）条目 */
export interface EvalDataItem {
  id: string
  agentId: string
  question: string
  expectedAnswer: string
  category?: string
  /** MANUAL=手工添加 / FILE=文件导入 */
  source: 'MANUAL' | 'FILE'
  enabled: boolean
  createdAt: string
  updatedAt: string
}

/** 列表查询条件 */
export interface EvalDataQuery {
  keyword?: string
  source?: '' | 'MANUAL' | 'FILE'
  /** ''=全部 / ENABLED=已启用 / DISABLED=已停用 */
  status?: '' | 'ENABLED' | 'DISABLED'
  page: number
  size: number
}

/** 分页结果（含全量启用/停用统计，用于状态页签计数） */
export interface EvalDataPage {
  list: EvalDataItem[]
  total: number
  allCount: number
  enabledCount: number
  disabledCount: number
}

/** 新建/编辑请求体 */
export interface EvalDataSaveRequest {
  question: string
  expectedAnswer: string
  category?: string
  enabled: boolean
}

/** 批量导入的校验通过行 */
export interface EvalDataImportRow {
  question: string
  expectedAnswer: string
  category?: string
}

/** 批量导入的解析结果行（后端返回） */
export interface EvalDataImportOutput {
  question: string
  expectedAnswer: string
  category?: string
  /** Excel 中的行号 */
  rowNumber: number
  /** 校验是否通过 */
  evaluation: boolean
  agentId?: string
  /** 校验失败原因 */
  evaluationMessage?: string
}
