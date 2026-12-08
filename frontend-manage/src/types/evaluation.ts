/** 评测批次（对应后端 EvaluationRunDto） */
export interface EvaluationRun {
  id: number
  /** 被评测提示词 publicId */
  promptPublicId: string
  /** 版本标签快照，如 v1.0 */
  promptVersionTag?: string
  /** RUNNING / COMPLETED / FAILED */
  status: string
  total: number
  /** 已出结果题目数（含失败题） */
  completed: number
  failed: number
  /** SCORED 题目均分，RUNNING 时为 null */
  averageScore?: number | null
  /** 通过率百分数，RUNNING 时为 null */
  passRate?: number | null
  errorMessage?: string
  startedAt?: string
  finishedAt?: string
  createdAt?: string
}

/** 评测单题结果（对应后端 EvaluationResultDto） */
export interface EvaluationResult {
  id: number
  runId: number
  questionId: number
  question: string
  expectedAnswer: string
  actualAnswer?: string
  /** 0-100；失败题为 null */
  score?: number | null
  /** 优秀/良好/及格/不合格；失败题为 null */
  rating?: string | null
  /** 评审报告全文（结构化 Markdown） */
  judgeReport?: string
  /** PENDING / ANSWERED / SCORED / FAILED */
  status: string
  errorMessage?: string
}

/** 发起评测请求体：缺省取该 agent 的 ACTIVE 版本 */
export interface StartEvaluationRequest {
  promptPublicId?: string
}
