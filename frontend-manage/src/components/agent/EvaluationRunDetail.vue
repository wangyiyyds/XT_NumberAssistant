<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'

import { fetchRunResults } from '../../api/evaluation'
import type { EvaluationResult, EvaluationRun } from '../../types/evaluation'
import { toastError } from '../../utils/toast'
import ModalDialog from '../ui/ModalDialog.vue'
import Pagination from '../ui/Pagination.vue'

const props = defineProps<{
  visible: boolean
  run: EvaluationRun | null
}>()

const emit = defineEmits<{ close: [] }>()

const page = ref(1)
const size = ref(10)
const records = ref<EvaluationResult[]>([])
const total = ref(0)
const loading = ref(false)
const report = ref<EvaluationResult | null>(null)

let timer: ReturnType<typeof setInterval> | null = null

const title = computed(() => (props.run ? `评测详情 · 批次 #${props.run.id}` : '评测详情'))

async function load(): Promise<void> {
  const run = props.run
  if (!run) return
  loading.value = true
  try {
    const res = await fetchRunResults(run.id, page.value, size.value)
    records.value = res.records
    total.value = res.total
  } catch (e) {
    toastError(e, '加载评测结果失败')
  } finally {
    loading.value = false
  }
}

function syncTimer(): void {
  const running = props.visible && props.run?.status === 'RUNNING'
  if (running && !timer) {
    timer = setInterval(() => void load(), 3000)
  } else if (!running && timer) {
    clearInterval(timer)
    timer = null
  }
}

watch(
  () => [props.visible, props.run?.id] as const,
  ([visible]) => {
    if (visible) {
      page.value = 1
      void load()
    } else {
      report.value = null
    }
    syncTimer()
  },
)

watch(() => props.run?.status, syncTimer)

onUnmounted(() => {
  if (timer) clearInterval(timer)
})

function onPage(p: number): void {
  page.value = p
  void load()
}

function statusTag(status: EvaluationResult['status']): { text: string; cls: string } {
  switch (status) {
    case 'SCORED':
      return { text: '已评分', cls: 'tag tag-accent' }
    case 'ANSWERED':
      return { text: '已答题', cls: 'tag tag-info' }
    case 'FAILED':
      return { text: '评审失败', cls: 'tag tag-danger' }
    default:
      return { text: '等待中', cls: 'tag' }
  }
}

function ratingCls(rating: string | null | undefined): string {
  switch (rating) {
    case '优秀':
      return 'tag tag-accent'
    case '良好':
      return 'tag tag-info'
    case '及格':
      return 'tag tag-warn'
    case '不合格':
      return 'tag tag-danger'
    default:
      return 'tag'
  }
}

function scoreCls(score: number | null | undefined): string {
  if (score == null) return ''
  if (score >= 85) return 'score-good'
  if (score >= 55) return 'score-mid'
  return 'score-bad'
}

/** 设计稿展示 MM-DD HH:mm */
function fmtTime(iso?: string): string {
  return iso ? iso.slice(5, 16).replace('T', ' ') : '—'
}
</script>

<template>
  <ModalDialog :visible="visible" :title="title" large @close="emit('close')">
    <div v-if="run" class="run-summary">
      <span>版本：{{ run.promptVersionTag || run.promptPublicId }}</span>
      <span>进度：{{ run.completed }}/{{ run.total }}</span>
      <span v-if="run.failed > 0" class="failed-text">失败 {{ run.failed }} 题</span>
      <span v-if="run.averageScore != null">平均分：{{ run.averageScore }}</span>
      <span v-if="run.passRate != null">通过率：{{ run.passRate }}%</span>
      <span>发起时间：{{ fmtTime(run.startedAt ?? run.createdAt) }}</span>
    </div>
    <p v-if="run?.errorMessage" class="error-text run-error">{{ run.errorMessage }}</p>

    <table class="data-table result-table">
      <thead>
        <tr>
          <th class="col-no">#</th>
          <th class="col-q">题目</th>
          <th class="col-a">期望答案</th>
          <th class="col-a">实际答案</th>
          <th class="col-score">分数</th>
          <th class="col-rating">评级</th>
          <th class="col-status">状态</th>
          <th class="col-op">操作</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="row in records" :key="row.id">
          <td class="no-cell">{{ row.id }}</td>
          <td class="q-cell" :title="row.question">
            <span class="clamp2">{{ row.question }}</span>
          </td>
          <td class="a-cell" :title="row.expectedAnswer">
            <span class="clamp2">{{ row.expectedAnswer }}</span>
          </td>
          <td class="a-cell" :title="row.actualAnswer ?? ''">
            <span v-if="row.actualAnswer" class="clamp2">{{ row.actualAnswer }}</span>
            <span v-else class="faint">—</span>
          </td>
          <td>
            <span v-if="row.score != null" class="score" :class="scoreCls(row.score)">{{ row.score }}</span>
            <span v-else class="faint">—</span>
          </td>
          <td>
            <span v-if="row.rating" :class="ratingCls(row.rating)">{{ row.rating }}</span>
            <span v-else class="faint">—</span>
          </td>
          <td>
            <span :class="statusTag(row.status).cls">{{ statusTag(row.status).text }}</span>
            <p v-if="row.errorMessage" class="err-line" :title="row.errorMessage">{{ row.errorMessage }}</p>
          </td>
          <td>
            <button
              v-if="row.judgeReport"
              type="button"
              class="link"
              @click="report = row"
            >
              评审报告
            </button>
            <span v-else class="faint">—</span>
          </td>
        </tr>
      </tbody>
    </table>
    <p v-if="!loading && !records.length" class="empty-state">暂无结果，评测进行中请稍候…</p>

    <div class="pager-row">
      <Pagination :total="total" :current="page" :size="size" @change="onPage" />
    </div>

    <ModalDialog
      :visible="!!report"
      title="评审报告"
      large
      @close="report = null"
    >
      <div class="report-question">
        <strong>题目：</strong>{{ report?.question }}
      </div>
      <pre class="report-body">{{ report?.judgeReport }}</pre>
    </ModalDialog>
  </ModalDialog>
</template>

<style scoped>
.run-summary {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 20px;
  padding: 9px 12px;
  margin-bottom: 12px;
  border-radius: 4px;
  background: #f0f7ff;
  color: #4e79a5;
  font-size: 12px;
  line-height: 18px;
}

.run-error {
  margin: 0 0 12px;
  font-size: 12px;
}

.failed-text {
  color: var(--danger);
}

.result-table th.col-no {
  width: 56px;
}

.col-q {
  width: 160px;
}

.col-a {
  width: 200px;
}

.col-score {
  width: 60px;
}

.col-rating {
  width: 76px;
}

.col-status {
  width: 110px;
}

.col-op {
  width: 90px;
}

.no-cell {
  color: #7d899b;
  font-size: 12px;
}

.q-cell {
  color: #24344d;
  font-size: 13px;
}

.a-cell {
  color: #57657b;
  font-size: 12px;
}

.clamp2 {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.score {
  font-size: 14px;
  font-weight: 700;
}

.score-good {
  color: var(--success);
}

.score-mid {
  color: var(--warn);
}

.score-bad {
  color: var(--danger);
}

.err-line {
  overflow: hidden;
  max-width: 110px;
  margin: 4px 0 0;
  color: var(--danger);
  font-size: 11px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.pager-row {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}

.pager-row :deep(.pager) {
  margin-top: 0;
  justify-content: flex-end;
}

.report-question {
  margin-bottom: 10px;
  color: #24344d;
  font-size: 13px;
  line-height: 20px;
}

.report-body {
  overflow: auto;
  max-height: 60vh;
  padding: 12px;
  border: 1px solid var(--border);
  border-radius: 6px;
  margin: 0;
  background: var(--panel-2, #f7f9fc);
  color: #3c4a5e;
  font-family: inherit;
  font-size: 13px;
  line-height: 22px;
  white-space: pre-wrap;
  word-break: break-word;
}

:deep(.tag-danger) {
  border-color: rgba(245, 108, 108, 0.45);
  color: var(--danger);
}
</style>
