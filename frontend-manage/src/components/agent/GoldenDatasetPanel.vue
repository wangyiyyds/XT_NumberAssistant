<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'

import { fetchEvalData, removeEvalData, updateEvalData } from '../../api/evalData'
import type { EvalDataItem, EvalDataPage } from '../../types/evalData'
import { toast, toastError } from '../../utils/toast'
import ConfirmDialog from '../ui/ConfirmDialog.vue'
import Pagination from '../ui/Pagination.vue'
import EvalDataFormModal from './EvalDataFormModal.vue'
import EvalDataImportModal from './EvalDataImportModal.vue'

const props = defineProps<{ agentId: string }>()

const query = ref({
  keyword: '',
  source: '' as '' | 'MANUAL' | 'FILE',
  status: '' as '' | 'ENABLED' | 'DISABLED',
  page: 1,
  size: 6,
})
const data = ref<EvalDataPage | null>(null)
const loading = ref(false)
const selection = ref<Set<string>>(new Set())

const formVisible = ref(false)
const formItem = ref<EvalDataItem | null>(null)
const importVisible = ref(false)
const deleting = ref<EvalDataItem | null>(null)

const list = computed(() => data.value?.list ?? [])

const allSelected = computed(
  () => list.value.length > 0 && list.value.every((i) => selection.value.has(i.id)),
)

async function load(): Promise<void> {
  loading.value = true
  try {
    data.value = await fetchEvalData(props.agentId, query.value)
    selection.value = new Set()
  } catch (e) {
    toastError(e, '加载评测数据失败')
  } finally {
    loading.value = false
  }
}

onMounted(load)

function switchStatus(status: '' | 'ENABLED' | 'DISABLED'): void {
  if (query.value.status === status) return
  query.value.status = status
  query.value.page = 1
  void load()
}

function doSearch(): void {
  query.value.page = 1
  void load()
}

function doReset(): void {
  query.value.keyword = ''
  query.value.source = ''
  query.value.page = 1
  void load()
}

function onPage(page: number): void {
  query.value.page = page
  void load()
}

function onSizeChange(): void {
  query.value.page = 1
  void load()
}

function toggleAll(): void {
  if (allSelected.value) {
    selection.value = new Set()
  } else {
    selection.value = new Set(list.value.map((i) => i.id))
  }
}

function toggleOne(id: string): void {
  const next = new Set(selection.value)
  if (next.has(id)) next.delete(id)
  else next.add(id)
  selection.value = next
}

function openCreate(): void {
  formItem.value = null
  formVisible.value = true
}

function openEdit(item: EvalDataItem): void {
  formItem.value = item
  formVisible.value = true
}

async function toggleEnabled(item: EvalDataItem): Promise<void> {
  try {
    await updateEvalData(item.id, {
      question: item.question,
      expectedAnswer: item.expectedAnswer,
      category: item.category,
      enabled: !item.enabled,
    })
    toast(item.enabled ? '已停用，不再参与评测' : '已启用，纳入评测数据集', 'success')
    await load()
  } catch (e) {
    toastError(e, '操作失败')
  }
}

function onCommand(cmd: string | number | object, item: EvalDataItem): void {
  if (cmd === 'toggle') void toggleEnabled(item)
  else if (cmd === 'delete') deleting.value = item
}

async function doDelete(): Promise<void> {
  const item = deleting.value
  deleting.value = null
  if (!item) return
  try {
    await removeEvalData(item.id)
    toast('评测数据已删除', 'success')
    if (list.value.length === 1 && query.value.page > 1) query.value.page -= 1
    await load()
  } catch (e) {
    toastError(e, '删除失败')
  }
}

function sourceText(source: EvalDataItem['source']): string {
  return source === 'MANUAL' ? '手工添加' : '文件导入'
}

/** 设计稿展示 MM-DD HH:mm */
function fmtTime(iso: string): string {
  return iso.slice(5, 16).replace('T', ' ')
}
</script>

<template>
  <div class="dataset">
    <div class="sec-head">
      <div>
        <h3 class="sec-title">评测数据集</h3>
        <p class="sec-desc">维护问题与预期标准回答，作为提示词版本评测的统一基准。</p>
      </div>
      <div class="sec-actions">
        <button type="button" class="btn" @click="importVisible = true">批量导入</button>
        <button type="button" class="btn btn-primary" @click="openCreate">＋ 手工添加</button>
      </div>
    </div>

    <div class="info-banner">
      评测数据归属当前智能体，可用于不同提示词版本的对比评测；仅启用的数据参与评测。
    </div>

    <div class="filter-bar">
      <div class="status-tabs">
        <button
          type="button"
          class="status-tab"
          :class="{ active: query.status === '' }"
          @click="switchStatus('')"
        >
          全部 {{ data?.allCount ?? 0 }}
        </button>
        <button
          type="button"
          class="status-tab"
          :class="{ active: query.status === 'ENABLED' }"
          @click="switchStatus('ENABLED')"
        >
          已启用 {{ data?.enabledCount ?? 0 }}
        </button>
        <button
          type="button"
          class="status-tab"
          :class="{ active: query.status === 'DISABLED' }"
          @click="switchStatus('DISABLED')"
        >
          已停用 {{ data?.disabledCount ?? 0 }}
        </button>
      </div>
      <div class="toolbar">
        <input
          v-model="query.keyword"
          type="text"
          class="search-input"
          placeholder="搜索问题或标准回答"
          @keyup.enter="doSearch"
        />
        <select v-model="query.source" class="ui-select source-select">
          <option value="">全部来源</option>
          <option value="MANUAL">手工添加</option>
          <option value="FILE">文件导入</option>
        </select>
        <button type="button" class="btn btn-primary" @click="doSearch">查询</button>
        <button type="button" class="btn" @click="doReset">重置</button>
      </div>
    </div>

    <table class="data-table ds-table">
      <thead>
        <tr>
          <th class="col-check">
            <input type="checkbox" :checked="allSelected" @change="toggleAll" />
          </th>
          <th class="col-no">编号</th>
          <th class="col-q">问题</th>
          <th class="col-a">预期标准回答</th>
          <th class="col-cat">分类</th>
          <th class="col-src">来源</th>
          <th class="col-time">更新时间</th>
          <th class="col-op">操作</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="(row, i) in list" :key="row.id">
          <td class="col-check">
            <input
              type="checkbox"
              :checked="selection.has(row.id)"
              @change="toggleOne(row.id)"
            />
          </td>
          <td class="no-cell">{{ String((query.page - 1) * query.size + i + 1).padStart(3, '0') }}</td>
          <td class="q-cell">{{ row.question }}</td>
          <td class="a-cell"><span class="clamp2">{{ row.expectedAnswer }}</span></td>
          <td><span v-if="row.category" class="cat-tag">{{ row.category }}</span><span v-else class="faint">—</span></td>
          <td class="src-cell">{{ sourceText(row.source) }}</td>
          <td class="time-cell">{{ fmtTime(row.updatedAt) }}</td>
          <td>
            <div class="cell-actions">
              <button type="button" class="link" @click="openEdit(row)">编辑</button>
              <el-dropdown trigger="click" @command="(cmd: any) => onCommand(cmd, row)">
                <button type="button" class="link">更多 ▾</button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item command="toggle">{{ row.enabled ? '停用' : '启用' }}</el-dropdown-item>
                    <el-dropdown-item command="delete">删除</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
          </td>
        </tr>
      </tbody>
    </table>
    <p v-if="!loading && !list.length" class="empty-state">
      暂无评测数据，可点击右上角「手工添加」或「批量导入」
    </p>

    <div class="pager-row">
      <el-select v-model="query.size" class="page-size" @change="onSizeChange">
        <el-option :value="6" label="每页 6 条" />
        <el-option :value="10" label="每页 10 条" />
        <el-option :value="20" label="每页 20 条" />
      </el-select>
      <Pagination
        :total="data?.total ?? 0"
        :current="query.page"
        :size="query.size"
        @change="onPage"
      />
    </div>

    <EvalDataFormModal
      :visible="formVisible"
      :agent-id="agentId"
      :item="formItem"
      @close="formVisible = false"
      @saved="load"
    />
    <EvalDataImportModal
      :visible="importVisible"
      :agent-id="agentId"
      @close="importVisible = false"
      @imported="load"
    />
    <ConfirmDialog
      :visible="!!deleting"
      title="删除评测数据"
      :message="`确定删除该条评测数据吗？\n「${deleting?.question ?? ''}」删除后不可恢复。`"
      confirm-text="删除"
      danger
      @confirm="doDelete"
      @cancel="deleting = null"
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
  gap: 10px;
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

.filter-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 12px;
}

.status-tabs {
  display: flex;
  gap: 20px;
}

.status-tab {
  padding: 2px 0;
  border: none;
  background: none;
  color: #7d899b;
  cursor: pointer;
  font-size: 13px;
}

.status-tab.active {
  color: var(--accent);
  font-weight: 500;
}

.toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
}

.search-input {
  width: 280px;
  height: 34px;
  padding: 0 10px;
  border: 1px solid #d8dfe9;
  border-radius: 5px;
  background: #fff;
  color: var(--text);
  font-size: 13px;
}

.search-input::placeholder {
  color: #9aa5b5;
}

.search-input:focus {
  border-color: var(--accent);
  outline: none;
}

.source-select {
  width: 150px;
}

.ds-table th.col-check,
.ds-table td.col-check {
  width: 36px;
  padding-right: 0;
}

.ds-table input[type='checkbox'] {
  width: 14px;
  height: 14px;
  accent-color: var(--accent);
  cursor: pointer;
  vertical-align: middle;
}

.col-no {
  width: 56px;
}

.col-q {
  width: 240px;
}

.col-cat {
  width: 96px;
}

.col-src {
  width: 80px;
}

.col-time {
  width: 110px;
}

.col-op {
  width: 110px;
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

.cat-tag {
  display: inline-block;
  padding: 3px 8px;
  border-radius: 4px;
  background: #f2f5fa;
  color: #63748a;
  font-size: 12px;
  line-height: 18px;
}

.src-cell {
  color: #63748a;
  font-size: 12px;
}

.time-cell {
  color: #7d899b;
  font-size: 12px;
}

.pager-row {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 12px;
  margin-top: 12px;
}

.page-size {
  width: 116px;
}

.pager-row :deep(.pager) {
  margin-top: 0;
  justify-content: flex-end;
}
</style>
