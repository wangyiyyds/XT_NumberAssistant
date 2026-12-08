<script setup lang="ts">
import { computed, ref, watch } from 'vue'

import { importEvalData, parseEvalDataImport } from '../../api/evalData'
import type { EvalDataImportRow } from '../../types/evalData'
import { toast, toastError } from '../../utils/toast'
import ModalDialog from '../ui/ModalDialog.vue'

const props = defineProps<{
  visible: boolean
  agentId: string
}>()

const emit = defineEmits<{ close: []; imported: [] }>()

/** 校验预览行 */
interface PreviewRow {
  line: number
  question: string
  expectedAnswer: string
  category?: string
  ok: boolean
  message?: string
}

interface Validation {
  total: number
  passed: number
  failed: number
  rows: PreviewRow[]
}

const step = ref(1)
const file = ref<{ name: string; sizeText: string } | null>(null)
const parsing = ref(false)
const validation = ref<Validation | null>(null)
const strategy = ref<'SKIP' | 'OVERWRITE'>('SKIP')
const importing = ref(false)
const importedCount = ref(0)
const updatedCount = ref(0)
const dragOver = ref(false)
const fileInput = ref<HTMLInputElement | null>(null)

watch(
  () => props.visible,
  (v) => {
    if (v) reset()
  },
)

function reset(): void {
  step.value = 1
  file.value = null
  parsing.value = false
  validation.value = null
  strategy.value = 'SKIP'
  importing.value = false
  importedCount.value = 0
  updatedCount.value = 0
  dragOver.value = false
}

const stepMeta = computed(() => [
  { n: 1, label: '上传文件' },
  { n: 2, label: '预览与校验' },
  { n: 3, label: '完成导入' },
])

function stepClass(n: number): string {
  if (n < step.value) return 'done'
  if (n === step.value) return 'current'
  return 'pending'
}

function fmtSize(bytes: number): string {
  if (bytes >= 1024 * 1024) return `${(bytes / 1024 / 1024).toFixed(1)} MB`
  return `${Math.max(1, Math.round(bytes / 1024))} KB`
}

function pickFile(): void {
  fileInput.value?.click()
}

function onFileChange(e: Event): void {
  const input = e.target as HTMLInputElement
  const f = input.files?.[0]
  input.value = ''
  if (f) handleFile(f)
}

function onDrop(e: DragEvent): void {
  dragOver.value = false
  const f = e.dataTransfer?.files?.[0]
  if (f) handleFile(f)
}

/** 上传文件由后端解析，返回逐行校验明细（不落库），前端据此统计通过/异常数 */
async function handleFile(f: File): Promise<void> {
  if (!/\.(xlsx|csv)$/i.test(f.name)) {
    toast('仅支持 .xlsx、.csv 文件', 'error')
    return
  }
  if (f.size > 10 * 1024 * 1024) {
    toast('文件不能超过 10 MB', 'error')
    return
  }
  file.value = { name: f.name, sizeText: fmtSize(f.size) }
  parsing.value = true
  validation.value = null
  try {
    const outputs = await parseEvalDataImport(props.agentId, f)
    console.log('parseEvalDataImport', outputs)
    const rows: PreviewRow[] = outputs.map((o) => ({
      line: o.rowNumber,
      question: o.question,
      expectedAnswer: o.expectedAnswer,
      category: o.category ?? undefined,
      ok: o.evaluation,
      message: o.evaluationMessage ?? undefined,
    }))
    const passed = rows.filter((r) => r.ok).length
    validation.value = {
      total: rows.length,
      passed,
      failed: rows.length - passed,
      rows,
    }
  } catch (e) {
    toastError(e, '解析失败')
    file.value = null
  } finally {
    parsing.value = false
  }
}

function downloadTemplate(): void {
  const csv = [
    'question,expected_answer,category',
    '请为都市悬疑漫剧设计一个开场。,"开场应包含雨夜铺垫、突发事件与悬念钩子，控制在 3-5 个分镜内。",剧情创作',
  ].join('\n')
  const blob = new Blob([`﻿${csv}`], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = '评测数据导入模板.csv'
  a.click()
  URL.revokeObjectURL(url)
}

function downloadErrorDetail(): void {
  const v = validation.value
  if (!v) return
  const lines = ['文件行号,问题,校验结果']
  for (const r of v.rows.filter((x) => !x.ok)) {
    lines.push(`${r.line},"${r.question || '（未填写）'}",${r.message ?? ''}`)
  }
  const blob = new Blob([`﻿${lines.join('\n')}`], { type: 'text/csv;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = '校验异常明细.csv'
  a.click()
  URL.revokeObjectURL(url)
}

/** 校验通过行的导入内容，与预览通过行同源 */
function passedRows(): EvalDataImportRow[] {
  const v = validation.value
  if (!v) return []
  return v.rows
    .filter((r) => r.ok)
    .map((r) => ({
      question: r.question,
      expectedAnswer: r.expectedAnswer,
      category: r.category,
    }))
}

async function doImport(): Promise<void> {
  const items = passedRows()
  if (!items.length) {
    toast('没有可导入的校验通过数据', 'error')
    return
  }
  importing.value = true
  try {
    const res = await importEvalData(props.agentId, items)
    importedCount.value = res.inserted + res.updated
    updatedCount.value = res.updated
    step.value = 3
    emit('imported')
  } catch (e) {
    toastError(e, '导入失败')
  } finally {
    importing.value = false
  }
}

function goStep2(): void {
  if (validation.value) step.value = 2
}
</script>

<template>
  <ModalDialog :visible="visible" title="批量导入评测数据" large @close="emit('close')">
    <p class="sub-tip">上传文件，校验问题与预期标准回答后批量加入数据集。</p>

    <div class="steps">
      <template v-for="(s, i) in stepMeta" :key="s.n">
        <div class="step" :class="stepClass(s.n)">
          <span class="step-dot">{{ s.n }}</span>
          <span class="step-label">{{ s.label }}</span>
        </div>
        <span v-if="i < stepMeta.length - 1" class="step-line" />
      </template>
    </div>

    <div class="format-box">
      <div class="format-head">
        <span class="format-title">请使用标准模板上传</span>
        <button type="button" class="link-btn" @click="downloadTemplate">下载导入模板</button>
      </div>
      <p>必填列：question（问题）、expected_answer（预期标准回答）；选填列：category（分类）。</p>
      <p>支持 .xlsx、.csv，文件不超过 10 MB，单次最多 1000 条；导入后默认启用。</p>
    </div>

    <!-- 步骤 1：上传文件 -->
    <div v-if="step === 1">
      <div
        class="drop-zone"
        :class="{ over: dragOver }"
        role="button"
        tabindex="0"
        @click="pickFile"
        @keydown.enter="pickFile"
        @dragover.prevent="dragOver = true"
        @dragleave="dragOver = false"
        @drop.prevent="onDrop"
      >
        <template v-if="!file">
          <p class="drop-main">点击选择文件，或拖拽文件到此处</p>
          <p class="drop-sub">支持 .xlsx、.csv，不超过 10 MB</p>
        </template>
        <template v-else>
          <p class="drop-main">{{ file.name }}</p>
          <p class="drop-sub">
            {{ parsing ? '解析中…' : `${file.sizeText} · 已上传并完成解析` }}
          </p>
        </template>
      </div>
      <input
        ref="fileInput"
        type="file"
        accept=".xlsx,.csv"
        class="hidden-input"
        @change="onFileChange"
      />
    </div>

    <!-- 步骤 2：预览与校验 -->
    <div v-else-if="step === 2 && validation">
      <div class="file-card">
        <div class="file-info">
          <p class="file-name">{{ file?.name }}</p>
          <p class="file-meta">{{ file?.sizeText }} · 已上传并完成解析</p>
        </div>
        <div class="file-ops">
          <button type="button" class="link-btn" @click="pickFile">重新上传</button>
          <span class="file-hint">或拖拽文件到此处替换</span>
        </div>
      </div>
      <input
        ref="fileInput"
        type="file"
        accept=".xlsx,.csv"
        class="hidden-input"
        @change="onFileChange"
      />

      <div class="sec-head">
        <h4>校验结果</h4>
        <span class="faint">共 {{ validation.total }} 条数据</span>
      </div>
      <div class="cards">
        <div class="card-stat pass">
          <p class="num">{{ validation.passed }} 条通过</p>
          <p class="desc">可直接导入</p>
        </div>
        <div class="card-stat fail">
          <p class="num">{{ validation.failed }} 条异常</p>
          <p class="desc">修正后重新上传，或跳过异常数据</p>
        </div>
        <div class="card-stat plain">
          <p class="desc">重复问题处理</p>
          <el-select v-model="strategy" style="width: 100%">
            <el-option label="跳过已有问题" value="SKIP" />
            <el-option label="覆盖已有问题" value="OVERWRITE" />
          </el-select>
        </div>
      </div>

      <div class="sec-head">
        <h4>数据预览</h4>
        <span class="faint">展示全部解析数据</span>
        <button type="button" class="link-btn right" @click="downloadErrorDetail">下载错误明细</button>
      </div>
      <table class="data-table preview-table">
        <thead>
          <tr>
            <th class="w-line">文件行号</th>
            <th>问题</th>
            <th>预期标准回答</th>
            <th class="w-result">校验结果</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="r in validation.rows" :key="r.line" :class="{ 'row-error': !r.ok }">
            <td class="faint">行{{ r.line }}</td>
            <td class="ellipsis-cell" :class="{ 'cell-error': !r.ok && !r.question }" :title="r.question">
              {{ r.question || '未填写' }}
            </td>
            <td
              class="answer ellipsis-cell"
              :class="{ 'cell-error': !r.ok && !r.expectedAnswer }"
              :title="r.expectedAnswer"
            >
              {{ r.expectedAnswer || '未填写' }}
            </td>
            <td>
              <span v-if="r.ok" class="ok-text">校验通过</span>
              <span v-else class="cell-error">{{ r.message }}</span>
            </td>
          </tr>
        </tbody>
      </table>
      <p class="import-note">
        仅导入校验通过的数据，{{ validation.failed }} 条异常数据将被跳过。
      </p>
    </div>

    <!-- 步骤 3：完成导入 -->
    <div v-else class="done-box">
      <span class="done-icon">✓</span>
      <p class="done-title">导入完成</p>
      <p class="done-desc">
        已成功导入 {{ importedCount }} 条评测数据{{
          updatedCount ? `（其中 ${updatedCount} 条为覆盖更新）` : ''
        }}{{ validation && validation.failed ? `，${validation.failed} 条异常数据已跳过` : '' }}。
      </p>
    </div>

    <template #footer>
      <button type="button" class="btn" @click="emit('close')">
        {{ step === 3 ? '完成' : '取消' }}
      </button>
      <button
        v-if="step === 1"
        type="button"
        class="btn btn-primary"
        :disabled="!validation || parsing"
        @click="goStep2"
      >
        {{ parsing ? '解析中…' : '下一步' }}
      </button>
      <button
        v-else-if="step === 2"
        type="button"
        class="btn btn-primary"
        :disabled="importing"
        @click="doImport"
      >
        {{ importing ? '导入中…' : `导入 ${validation?.passed ?? 0} 条有效数据` }}
      </button>
    </template>
  </ModalDialog>
</template>

<style scoped>
.sub-tip {
  margin: -4px 0 14px;
  color: var(--text-faint);
  font-size: 13px;
}

/* 步骤条 */
.steps {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}

.step {
  display: flex;
  align-items: center;
  gap: 8px;
}

.step-dot {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  font-size: 13px;
}

.step-label {
  font-size: 14px;
}

.step.done .step-dot {
  background: var(--accent-soft);
  color: var(--accent);
}
.step.done .step-label {
  color: var(--accent);
}

.step.current .step-dot {
  background: var(--accent);
  color: #fff;
}
.step.current .step-label {
  color: var(--accent);
  font-weight: 500;
}

.step.pending .step-dot {
  background: #f2f4f7;
  color: var(--text-faint);
}
.step.pending .step-label {
  color: var(--text-faint);
}

.step-line {
  flex: 1;
  max-width: 138px;
  height: 1px;
  background: var(--border-strong);
}

/* 模板说明 */
.format-box {
  padding: 12px 14px;
  border-radius: 5px;
  background: #f0f7ff;
  margin-bottom: 16px;
}

.format-box p {
  color: #597b9f;
  font-size: 12px;
  line-height: 1.8;
}

.format-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.format-title {
  color: #3f6d9f;
  font-size: 13px;
  font-weight: 500;
}

.link-btn {
  color: var(--accent);
  font-size: 12px;
}
.link-btn:hover {
  text-decoration: underline;
}
.link-btn.right {
  margin-left: auto;
}

/* 上传区 */
.drop-zone {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  min-height: 94px;
  padding: 16px;
  border: 1px dashed #c5ddf7;
  border-radius: 6px;
  background: #fafcff;
  cursor: pointer;
  text-align: center;
}
.drop-zone.over {
  border-color: var(--accent);
  background: var(--accent-soft);
}

.drop-main {
  color: var(--text);
  font-size: 14px;
  font-weight: 500;
}

.drop-sub {
  color: var(--text-faint);
  font-size: 12px;
}

.hidden-input {
  display: none;
}

/* 已上传文件卡片 */
.file-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 14px;
  border: 1px solid #c5ddf7;
  border-radius: 6px;
  background: #fafcff;
  margin-bottom: 16px;
}

.file-name {
  color: var(--text);
  font-size: 14px;
  font-weight: 500;
}

.file-meta {
  margin-top: 2px;
  color: var(--text-faint);
  font-size: 12px;
}

.file-ops {
  display: flex;
  align-items: center;
  gap: 10px;
}

.file-ops .link-btn {
  font-size: 13px;
}

.file-hint {
  color: var(--text-faint);
  font-size: 12px;
}

/* 小节标题 */
.sec-head {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin: 16px 0 10px;
}

.sec-head h4 {
  margin: 0;
  color: #24344d;
  font-size: 15px;
  font-weight: 500;
}

.sec-head .faint {
  font-size: 12px;
}

/* 校验结果卡片 */
.cards {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 16px;
}

.card-stat {
  padding: 10px 14px;
  border-radius: 5px;
  min-height: 64px;
}

.card-stat .num {
  font-size: 16px;
  font-weight: 500;
}

.card-stat .desc {
  margin-top: 2px;
  font-size: 12px;
}

.card-stat.pass {
  background: #f3faef;
}
.card-stat.pass .num {
  color: #529b2e;
}
.card-stat.pass .desc {
  color: #71925e;
}

.card-stat.fail {
  background: #fef2f2;
}
.card-stat.fail .num {
  color: #d95454;
}
.card-stat.fail .desc {
  color: #ba7373;
}

.card-stat.plain {
  background: var(--panel-2);
}
.card-stat.plain .desc {
  color: var(--text-faint);
  margin: 0 0 6px;
}

/* 预览表 */
.preview-table {
  border: 1px solid var(--border);
  border-radius: 4px;
  overflow: hidden;
  table-layout: fixed;
}

.preview-table .ellipsis-cell {
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.preview-table th,
.preview-table td {
  font-size: 12px;
}

.preview-table .w-line {
  width: 76px;
}

.preview-table .w-result {
  width: 130px;
}

.preview-table .answer {
  color: #57657b;
}

.row-error {
  background: #fffafa;
}
.row-error:hover {
  background: #fffafa !important;
}

.cell-error {
  color: #d95454;
}

.ok-text {
  color: #529b2e;
}

.import-note {
  margin-top: 10px;
  color: #a57934;
  font-size: 12px;
}

/* 完成 */
.done-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 48px 0 40px;
}

.done-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 52px;
  height: 52px;
  border-radius: 50%;
  background: #f3faef;
  color: #529b2e;
  font-size: 26px;
}

.done-title {
  color: #24344d;
  font-size: 16px;
  font-weight: 500;
}

.done-desc {
  color: var(--text-faint);
  font-size: 13px;
}
</style>
