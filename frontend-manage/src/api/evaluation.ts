import type { PageResult } from '../types/api'
import type {
  EvaluationResult,
  EvaluationRun,
  StartEvaluationRequest,
} from '../types/evaluation'
import { request } from '../utils/request'

/** 发起评测批次，返回 runId */
export async function startEvaluationRun(
  agentPublicId: string,
  body: StartEvaluationRequest = {},
): Promise<number> {
  return request<number>(
    'POST',
    `/api/agents/${agentPublicId}/evaluation-runs`,
    body,
  )
}

/** 批次历史（含进度/汇总，供轮询） */
export async function fetchEvaluationRuns(
  agentPublicId: string,
  page: number,
  size: number,
): Promise<PageResult<EvaluationRun>> {
  const params = new URLSearchParams()
  params.set('page', String(page))
  params.set('size', String(size))
  return request<PageResult<EvaluationRun>>(
    'GET',
    `/api/agents/${agentPublicId}/evaluation-runs?${params.toString()}`,
  )
}

/** 单批次逐题结果 */
export async function fetchRunResults(
  runId: number,
  page: number,
  size: number,
): Promise<PageResult<EvaluationResult>> {
  const params = new URLSearchParams()
  params.set('page', String(page))
  params.set('size', String(size))
  return request<PageResult<EvaluationResult>>(
    'GET',
    `/api/evaluation-runs/${runId}/results?${params.toString()}`,
  )
}
