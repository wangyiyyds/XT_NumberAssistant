<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'

import { fetchEvaluationRuns, startEvaluationRun } from '../../api/evaluation'
import type { Prompt } from '../../types/prompt'
import type { EvaluationRun } from '../../types/evaluation'
import { toast, toastError } from '../../utils/toast'
import Pagination from '../ui/Pagination.vue'
import EvaluationRunDetail from './EvaluationRunDetail.vue'

const props = defineProps<{
  agentId: string
  prompts: Prompt[]
}>()

const runs = ref<EvaluationRun[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const loading = ref(false)
const starting = ref(false)
/** 空串 = 默认（当前生效版本） */
const selectedPrompt = ref('')
const detailRun = ref<EvaluationRun | null>(null)

let timer: ReturnType<typeof setInterval> | null = null

const hasRunning = computed(() => runs.value.some((r) => r.status === 'RUNNING'))

async function load(): Promise<void> {
  loading.value = true
  try {
    const res = await fetchEvaluationRuns(props.agentId, page.value, size.value)
    runs.value = res.records
    total.value = res.total
    // 详情弹窗打开时同步最新进度
    if (detailRun.value) {
      detailRun.value = res.records.find((r) => r.id === detailRun.value?.id) ?? detailRun.value
    }
    syncTimer()
  } catch (e) {
    toastError(e, '加载评测批次失败')
  } finally {
    loading.value = false
  }
}

function syncTimer(): void {
  if (hasRunning.value && !timer) {
    timer = setInterval(() => void load(), 3000)
  } else if (!hasRunning.value && timer) {
    clearInterval(timer)
    timer = null
  }
}

onMounted(load)

onUnmounted(() => {
  if (timer) clearInterval(timer)
})

function onPage(p: number): void {
  page.value = p
  void load()
}

async function doStart(): void {
  starting.value = true
  try {
    const body = selectedPrompt.value ? { promptPublicId: selectedPrompt.value } : {}
    await startEvaluationRun(props.agentId, body)
    toast('评测已发起，稍候查看进度', 'success')
    page.value = 1
    await load()
  } catch (e) {
    toastError(e, '发起评测失败')
  } finally {
    starting.value = false
  }
}

function versionLabel(p: Prompt): string {
  const tag = p.versionTag ? `（${p.versionTag}）` : ''
  return `v${p.version}${tag} · ${promptStatusText(p.status)}`
}

function promptStatusText(status: string): string {
  if (status === 'ACTIVE') return '生效中'
  if (status === 'DRAFT') return '草稿'
  return '已归档'
}

function runStatusTag(status: string): { text: string; cls: string } {
  switch (status) {
    case 'RUNNING':
      return { text: '评测中', cls: 'tag tag-info' }
    case 'COMPLETED':
      return { text: '已完成', cls: 'tag tag-accent' }
    case 'FAILED':
      return { text: '失败', cls: 'tag tag-danger' }
    default:
      return { text: status, cls: 'tag' }
  }
}

/** 设计稿展示 MM-DD HH:mm */
function fmtTime(iso?: string): string {
  return iso ? iso.slice(5, 16).replace('T', ' ') : '—'
}
</script>

<template>
  <div class="evaluation">
    <div class="sec-head">
      <div>
        <h3 class="sec-title">提示词评测</h3>
        <p class="sec-desc">选定提示词版本，对已启用的评测数据集逐题答题并由评审模型量化打分。</p>
      </div>
      <div class="sec-actions">
        <el-select v-model="selectedPrompt" class="version-select" placeholder="默认（当前生效版本）">
          <el-option value="" label="默认（当前生效版本）" />
          <el-option v-for="p in prompts" :key="p.id" :value="p.id" :label="versionLabel(p)" />
        </el-select>
        <button
          type="button"
          class="btn btn-primary"
          :disabled="starting || hasRunning"
          @click="doStart"
        >
          {{ hasRunning ? '评测进行中…' : '发起评测' }}
        </button>
      </div>
    </div>

    <div class="info-banner">
      评测执行中每 3 秒自动刷新进度；同一智能体同时仅允许一个批次运行。评分为评审模型（qwen）按 rubric 输出的量化结果，仅供参考。
    </div>

    <table class="data-table run-table">
      <thead>
        <tr>
          <th class="col-id">批次</th>
          <th class="col-ver">提示词版本</th>
          <th class="col-status">状态</th>
          <th class="col-prog">进度</th>
          <th class="col-num">平均分</th>
          <th class="col-num">通过率</th>
          <th class="col-time">发起时间</th>
          <th class="col-op">操作</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="row in runs" :key="row.id">
          <td class="no-cell">#{{ row.id }}</td>
          <td class="ver-cell">{{ row.promptVersionTag || row.promptPublicId }}</td>
          <td>
            <span :class="runStatusTag(row.status).cls">{{ runStatusTag(row.status).text }}</span>
            <p v-if="row.errorMessage" class="err-line" :title="row.errorMessage">{{ row.errorMessage }}</p>
          </td>
          <td class="prog-cell">
            {{ row.completed }}/{{ row.total }}
            <span v-if="row.failed > 0" class="failed-text">（失败 {{ row.failed }}）</span>
          </td>
          <td>{{ row.averageScore ?? '—' }}</td>
          <td>{{ row.passRate != null ? `${row.passRate}%` : '—' }}</td>
          <td class="time-cell">{{ fmtTime(row.startedAt ?? row.createdAt) }}</td>
          <td>
            <button type="button" class="link" @click="detailRun = row">详情</button>
          </td>
        </tr>
      </tbody>
    </table>
    <p v-if="!loading && !runs.length" class="empty-state">
      暂无评测批次，选择提示词版本后点击「发起评测」
    </p>

    <div class="pager-row">
      <Pagination :total="total" :current="page" :size="size" @change="onPage" />
    </div>

    <EvaluationRunDetail
      :visible="!!detailRun"
      :run="detailRun"
      @close="detailRun = null"
    />
  </div>
</template>

<style scoped>
.sec-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.sec-title {
  margin: 0;
  color: #24344d;
  font-size: 18px;
  font-weight: 700;
}

.sec-desc {
  margin: 4px 0 0;
  color: #7d899b;
  font-size: 13px;
}

.sec-actions {
  display: flex;
  flex: 0 0 auto;
  align-items: center;
  gap: 10px;
}

.version-select {
  width: 240px;
}

.info-banner {
  padding: 9px 12px;
  margin-bottom: 14px;
  border-radius: 4px;
  background: #f0f7ff;
  color: #4e79a5;
  font-size: 12px;
  line-height: 18px;
}

.col-id {
  width: 70px;
}

.col-ver {
  width: 130px;
}

.col-status {
  width: 130px;
}

.col-prog {
  width: 120px;
}

.col-num {
  width: 80px;
}

.col-time {
  width: 110px;
}

.col-op {
  width: 70px;
}

.no-cell {
  color: #7d899b;
  font-size: 12px;
}

.ver-cell {
  color: #24344d;
  font-size: 13px;
}

.prog-cell {
  color: #57657b;
  font-size: 13px;
}

.failed-text {
  color: var(--danger);
  font-size: 12px;
}

.time-cell {
  color: #7d899b;
  font-size: 12px;
}

.err-line {
  overflow: hidden;
  max-width: 130px;
  margin: 4px 0 0;
  color: var(--danger);
  font-size: 11px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pager-row {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 12px;
  margin-top: 12px;
}

.pager-row :deep(.pager) {
  margin-top: 0;
  justify-content: flex-end;
}

:deep(.tag-danger) {
  border-color: rgba(245, 108, 108, 0.45);
  color: var(--danger);
}
</style>
