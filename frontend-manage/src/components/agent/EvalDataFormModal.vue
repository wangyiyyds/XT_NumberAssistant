<script setup lang="ts">
import { computed, ref, watch } from 'vue'

import { createEvalData, EVAL_CATEGORIES, updateEvalData } from '../../api/evalData'
import type { EvalDataItem } from '../../types/evalData'
import { toast } from '../../utils/toast'
import ModalDialog from '../ui/ModalDialog.vue'
import SwitchToggle from '../ui/SwitchToggle.vue'

const props = defineProps<{
  visible: boolean
  agentId: string
  /** null = 手工添加；非空 = 编辑 */
  item: EvalDataItem | null
}>()

const emit = defineEmits<{ close: []; saved: [] }>()

const isEdit = computed(() => !!props.item)

const question = ref('')
const expectedAnswer = ref('')
const category = ref('')
const enabled = ref(true)
const error = ref('')
const busy = ref(false)

watch(
  () => props.visible,
  (v) => {
    if (v) reset()
  },
)

function reset(): void {
  const it = props.item
  question.value = it?.question ?? ''
  expectedAnswer.value = it?.expectedAnswer ?? ''
  category.value = it?.category ?? ''
  enabled.value = it?.enabled ?? true
  error.value = ''
}

async function submit(): Promise<void> {
  error.value = ''
  if (!question.value.trim()) {
    error.value = '问题必填'
    return
  }
  if (!expectedAnswer.value.trim()) {
    error.value = '预期标准回答必填'
    return
  }
  busy.value = true
  try {
    const body = {
      question: question.value.trim(),
      expectedAnswer: expectedAnswer.value.trim(),
      category: category.value.trim() || undefined,
      enabled: enabled.value,
    }
    if (props.item) {
      await updateEvalData(props.item.id, body)
      toast('评测数据已更新', 'success')
    } else {
      await createEvalData(props.agentId, body)
      toast('评测数据已添加', 'success')
    }
    emit('saved')
    emit('close')
  } catch (e) {
    error.value = e instanceof Error ? e.message : '保存失败'
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <ModalDialog :visible="visible" :title="isEdit ? '编辑评测数据' : '添加评测数据'" large @close="emit('close')">
    <p class="sub-tip">录入问题及标准回答，用于检验提示词的回答质量。</p>
    <div class="form-item">
      <label><span class="req">*</span>问题</label>
      <el-input
        v-model="question"
        type="textarea"
        :rows="4"
        maxlength="2000"
        show-word-limit
        placeholder="如：请为都市悬疑漫剧设计一个开场。"
      />
    </div>
    <div class="form-item">
      <label><span class="req">*</span>预期标准回答</label>
      <el-input
        v-model="expectedAnswer"
        type="textarea"
        :rows="7"
        maxlength="10000"
        show-word-limit
        placeholder="请输入预期标准回答"
      />
      <p class="hint">建议描述关键要点、回答边界与期望格式，作为评测参考。</p>
    </div>
    <div class="form-item">
      <label>分类<span class="opt">（选填）</span></label>
      <el-select
        v-model="category"
        placeholder="选择或输入分类"
        clearable
        filterable
        allow-create
        default-first-option
        style="width: 100%"
      >
        <el-option v-for="c in EVAL_CATEGORIES" :key="c" :label="c" :value="c" />
      </el-select>
    </div>
    <div class="form-item inline">
      <label>参与评测</label>
      <div class="switch-row">
        <SwitchToggle v-model="enabled" />
        <span class="switch-text">{{ enabled ? '已启用，保存后纳入评测数据集' : '已停用，保存后不参与评测' }}</span>
      </div>
    </div>
    <p v-if="error" class="error-text err">{{ error }}</p>
    <template #footer>
      <button type="button" class="btn" @click="emit('close')">取消</button>
      <button type="button" class="btn btn-primary" :disabled="busy" @click="submit">
        {{ busy ? '保存中…' : '保存' }}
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

.form-item .req {
  margin: 0 2px 0 0;
}

.form-item .opt {
  color: var(--text-faint);
  font-size: 12px;
  font-weight: 400;
}

.hint {
  margin: 4px 0 0;
  color: var(--text-faint);
  font-size: 12px;
}

.form-item.inline {
  flex-direction: row;
  align-items: center;
  justify-content: space-between;
}

.switch-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.switch-text {
  color: var(--text-faint);
  font-size: 12px;
}

.err {
  margin: 4px 0 0;
  font-size: 13px;
}
</style>
