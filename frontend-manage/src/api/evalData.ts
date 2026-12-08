import type {
  EvalDataImportOutput,
  EvalDataImportRow,
  EvalDataItem,
  EvalDataPage,
  EvalDataQuery,
  EvalDataSaveRequest,
} from '../types/evalData'
import type { PageResult } from '../types/api'
import { request } from '../utils/request'

/** 分类下拉的常用选项（允许手工输入新分类） */
export const EVAL_CATEGORIES = ['剧情创作', '角色设定', '分镜设计', '剧本改编']

/** 后端 PromptEvaluationDto：id 为数字，source 为 manual / file_upload */
interface EvalDataDto {
  id: number
  agentId: string
  question: string
  expectedAnswer: string
  category?: string
  source: string
  enabled?: boolean
  createdAt: string
  updatedAt: string
}

function toItem(dto: EvalDataDto): EvalDataItem {
  return {
    id: String(dto.id),
    agentId: dto.agentId,
    question: dto.question,
    expectedAnswer: dto.expectedAnswer,
    category: dto.category ?? undefined,
    source: dto.source === 'file_upload' ? 'FILE' : 'MANUAL',
    enabled: dto.enabled !== false,
    createdAt: dto.createdAt,
    updatedAt: dto.updatedAt,
  }
}

export async function fetchEvalData(
  agentId: string,
  query: EvalDataQuery,
): Promise<EvalDataPage> {
  const params = new URLSearchParams()
  params.set('page', String(query.page))
  params.set('size', String(query.size))
  const keyword = query.keyword?.trim()
  if (keyword) params.set('keyword', keyword)
  const res = await request<PageResult<EvalDataDto>>(
    'GET',
    `/api/agents/${agentId}/evaluations?${params.toString()}`,
  )
  const records = res.records.map(toItem)
  // 后端目前仅支持 keyword 检索，来源/启用状态筛选先对当前页做本地过滤
  const list = records.filter((i) => {
    if (query.source && i.source !== query.source) return false
    if (query.status === 'ENABLED' && !i.enabled) return false
    if (query.status === 'DISABLED' && i.enabled) return false
    return true
  })
  return {
    list,
    total: res.total,
    allCount: res.total,
    // 后端暂无全局启用/停用统计接口，先用当前页数据近似展示
    enabledCount: records.filter((i) => i.enabled).length,
    disabledCount: records.filter((i) => !i.enabled).length,
  }
}

function notImplemented(): never {
  throw new Error('后端暂未提供该接口')
}

export async function createEvalData(
  _agentId: string,
  _body: EvalDataSaveRequest,
): Promise<EvalDataItem> {
  notImplemented()
}

export async function updateEvalData(
  _id: string,
  _body: EvalDataSaveRequest,
): Promise<EvalDataItem> {
  notImplemented()
}

export async function removeEvalData(id: string): Promise<void> {
  await request<null>('DELETE', `/api/evaluations/${id}`)
}

/** 批量添加结果汇总（后端 EvaluationBatchAddResultDto） */
export interface EvalDataBatchAddResult {
  total: number
  inserted: number
  updated: number
}

/** 批量添加评测数据，items 为校验通过行；相同 question 会被后端更新 */
export async function importEvalData(
  agentId: string,
  rows: EvalDataImportRow[],
): Promise<EvalDataBatchAddResult> {
  return request<EvalDataBatchAddResult>(
    'POST',
    `/api/agents/${agentId}/evaluations/batch`,
    { source: 'file_upload', items: rows },
  )
}

/** 上传 Excel/CSV 解析回显（不落库），后端逐行返回校验结果 */
export async function parseEvalDataImport(
  agentId: string,
  file: File,
): Promise<EvalDataImportOutput[]> {
  const form = new FormData()
  form.append('file', file)
  return request<EvalDataImportOutput[]>(
    'POST',
    `/api/agents/${agentId}/evaluations/import`,
    form,
  )
}
