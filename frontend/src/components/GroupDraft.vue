<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { http, type ApiResponse } from '@/api/http'
import { apiErrorMessage } from '@/api/errors'
import type { GroupView } from '@/api/groups'

const props = defineProps<{ group: GroupView; discussion?: boolean }>()
const labels = { DISCUSSION: '讨论纪要', WEEKLY: '小组周报', DEFENSE: '答辩材料' }
type Source = { key: string; title: string; date: string; text: string }
const kind = ref<keyof typeof labels>(props.discussion ? 'DISCUSSION' : 'WEEKLY')
const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai' }).format(new Date())
const end = ref(today)
const start = computed(() => end.value ? new Date(Date.parse(end.value) - 6 * 86400000).toISOString().slice(0,10) : '')
const visible = ref(false)
const loading = ref(false)
const generating = ref(false)
const consent = ref(false)
const error = ref('')
const draft = ref('')
const finished = ref(false)
const sources = ref<Source[]>([])
const keys = ref<string[]>([])
const chosen = computed(() => sources.value.filter(s => keys.value.includes(s.key)))
const size = computed(() => chosen.value.reduce((sum, s) => sum + s.text.length, 0))
const editing = ref(false)
const months = computed(() => {
  const groups = new Map<string, Source[]>()
  const selected = new Set(keys.value)
  for (const item of [...sources.value].sort((a,b) => b.date.localeCompare(a.date))) {
    const month = item.date.slice(0,7)
    if (!groups.has(month)) groups.set(month, [])
    groups.get(month)!.push(item)
  }
  return Array.from(groups, ([month, items]) => ({
    month, items, count: items.filter(s => selected.has(s.key)).length,
  }))
})
function toggleMonth(items: Source[], all: boolean) {
  const next = new Set(keys.value)
  for (const item of items) {
    if (all) next.delete(item.key)
    else next.add(item.key)
  }
  keys.value = [...next]
}
const lines = computed(() => draft.value.split('\n').map(raw => {
  const line = raw.trim().replace(/\*\*/g, '')
  const tag = /^# /.test(line) ? 'h2' : /^#{2,} /.test(line) ? 'h3' : 'p'
  return { tag, text: line.replace(/^#+\s+/, '').replace(/^[-*] /, '• ') }
}).filter(line => line.text))
const base = '/groups/' + props.group.id + '/drafts/'
function payload() {
  return { kind: kind.value, end: kind.value === 'WEEKLY' ? end.value : null }
}
let version = 0
async function preview() {
  const current = ++version
  consent.value = false
  error.value = ''
  sources.value = []
  keys.value = []
  loading.value = true
  try {
    const res = await http.post<ApiResponse<Source[]>>(base + 'preview', payload())
    if (version !== current) return
    sources.value = res.data.data
    keys.value = sources.value.map(s => s.key)
  } catch (e) {
    if (version === current) error.value = apiErrorMessage(e, '无法读取材料')
  } finally {
    if (version === current) loading.value = false
  }
}
watch([kind, end], preview)
watch(keys, () => { consent.value = false })
async function generate() {
  generating.value = true
  error.value = ''
  try {
    const res = await http.post<ApiResponse<string>>(base + 'generate',
      { ...payload(), selection: keys.value, consent: consent.value }, { timeout: 82000 })
    draft.value = res.data.data
    editing.value = false
    finished.value = true
  } catch (e) {
    error.value = apiErrorMessage(e, '生成失败，请稍后重试')
  } finally { generating.value = false }
}
async function copy() {
  try { await navigator.clipboard.writeText(draft.value); ElMessage.success('已复制') }
  catch { ElMessage.warning('请在文本框中全选并复制') }
}
function download() {
  const link = document.createElement('a')
  link.href = URL.createObjectURL(new Blob([draft.value], { type: 'text/markdown;charset=utf-8' }))
  link.download = props.group.name + '-' + labels[kind.value] + '-' + (kind.value === 'WEEKLY' ? end.value : today) + '.md'
  link.click()
  setTimeout(() => URL.revokeObjectURL(link.href), 1000)
}
function reset() {
  finished.value = false
  draft.value = ''
  void preview()
}
</script>

<template>
  <el-button type="primary" plain @click="visible = true; if (!finished && !generating) preview()">
    {{ discussion ? 'AI 整理讨论' : 'AI 周报与答辩' }}
  </el-button>
  <el-dialog v-model="visible" width="min(720px, 94vw)" top="6vh" append-to-body
    :title="'AI ' + labels[kind] + ' · ' + group.name" :close-on-click-modal="false">
    <div class="draft-panel">
      <template v-if="!finished">
        <el-radio-group v-if="!discussion" v-model="kind" :disabled="generating">
          <el-radio-button value="WEEKLY">小组周报</el-radio-button>
          <el-radio-button value="DEFENSE">答辩材料</el-radio-button>
        </el-radio-group>
        <div v-if="kind === 'WEEKLY'">
          北京时间 {{ start }} 至
          <el-date-picker v-model="end" type="date" value-format="YYYY-MM-DD" :disabled="generating"
            :clearable="false" :disabled-date="(d: Date) => d.getTime() > Date.now()" style="width:155px" />
          <p>统计这七天内有发布、提交、审核或截止的任务。任务状态为当前快照。</p>
        </div>
        <p v-else>{{ discussion ? '从小组讨论中提炼决定、分歧和待办。取消勾选无关消息。' : '根据任务、提交和审核记录生成五分钟逐页讲稿、演示要点和模拟问答。' }}</p>
        <el-skeleton v-if="loading" :rows="4" animated />
        <template v-else-if="sources.length">
          <div>已选 {{ keys.length }} / {{ sources.length }} · {{ size }} / 32000 字符
            <el-button link type="primary" :disabled="generating" @click="keys = keys.length === sources.length ? [] : sources.map(s => s.key)">
              {{ keys.length === sources.length ? '清空选择' : '全选' }}
            </el-button>
          </div>
          <small>北京时间 · 按{{ discussion ? '发言时间' : kind === 'WEEKLY' ? '周内最近记录' : '任务发布时间' }}归类</small>
          <div class="draft-list">
            <details v-for="(grouping, i) in months" :key="grouping.month" :open="i === 0">
              <summary>
                {{ grouping.month.replace('-', ' 年 ') }} 月　{{ grouping.count }} / {{ grouping.items.length }}
                <button type="button" :disabled="generating" @click.stop.prevent="toggleMonth(grouping.items, grouping.count === grouping.items.length)">
                  {{ grouping.count === grouping.items.length ? '取消本月' : '全选本月' }}
                </button>
              </summary>
              <label v-for="s in grouping.items" :key="s.key">
                <input v-model="keys" type="checkbox" :value="s.key" :disabled="generating" />
                <span>{{ s.title }}</span>
                <time>{{ s.date.slice(5) }}</time>
              </label>
            </details>
          </div>
          <details v-if="!discussion && chosen.length">
            <summary>查看将发送的完整文字</summary>
            <div class="draft-list"><p v-for="s in chosen" :key="s.key">{{ s.text }}</p></div>
          </details>
          <label><input v-model="consent" type="checkbox" :disabled="generating" />
            已获授权，同意将勾选的文字发送给 DeepSeek。不会读取附件或自动发布。
          </label>
          <span v-if="size > 32000">材料过长，请减少选择。</span>
        </template>
        <p v-else-if="!error">没有可用材料{{ kind === 'WEEKLY' ? '，请调整统计日期' : '' }}。</p>
        <el-alert v-if="error" type="error" :closable="false" :title="error" />
      </template>
      <template v-else>
        <p>请核对引用，离开页面或切组前请下载保存。</p>
        <el-button style="justify-self:start" @click="editing = !editing">{{ editing ? '阅读预览' : '编辑正文' }}</el-button>
        <article v-if="!editing" class="reading">
          <component v-for="(line,i) in lines" :is="line.tag" :key="i">{{ line.text }}</component>
        </article>
        <el-input v-else v-model="draft" type="textarea" :rows="15" aria-label="AI 草稿" />
        <details><summary>核对来源（{{ chosen.length }}）</summary>
          <div class="draft-list"><p v-for="(s,i) in chosen" :key="s.key">[{{ i+1 }}] {{ s.text }}</p></div>
        </details>
      </template>
    </div>
    <template #footer>
      <template v-if="finished">
        <el-button @click="reset">重新选材</el-button>
        <el-button @click="copy">复制</el-button>
        <el-button type="primary" @click="download">下载 Markdown</el-button>
      </template>
      <template v-else>
        <el-button v-if="error" @click="preview">重新预览</el-button>
        <el-button type="primary" :loading="generating" :disabled="!consent || !keys.length || size > 32000 || loading" @click="generate">
          {{ generating ? '正在生成…' : '生成' + labels[kind] }}
        </el-button>
      </template>
    </template>
  </el-dialog>
</template>

<style scoped>
.draft-panel { display: grid; gap: 12px; line-height: 1.65; max-height: 66vh; overflow: auto; }
.draft-list { max-height: 35vh; overflow: auto; border-block: 1px solid var(--tt-border); white-space: pre-wrap; overflow-wrap: anywhere; }
.draft-list label { display: flex; gap: 10px; align-items: baseline; padding: 10px; border-bottom: 1px solid var(--tt-border); }
.draft-list label:hover { background: var(--tt-bg-subtle); }
label, summary { cursor: pointer; }
.draft-list summary { background: #f3f6fb; padding: 8px 12px; font-weight: 600; }
.draft-list summary button { float: right; background: none; border: none; color: #3158ba; cursor: pointer; }
.draft-list time { margin-left: auto; white-space: nowrap; font-size: 12px; color: #65738a; font-variant-numeric: tabular-nums; }
.draft-list label span { min-width: 0; }
.draft-panel { grid-template-columns: minmax(0, 1fr); }
.reading { padding: 0 4% 20px; color: #253143; line-height: 1.9; font-size: 15px; overflow-wrap: anywhere; }
.reading h2 { font-size: 23px; line-height: 1.45; border-bottom: 1px solid #dce3ed; padding-bottom: 12px; margin: 10px 0 16px; }
.reading h3 { margin: 22px 0 6px; font-size: 17px; color: #274993; }
.reading p { margin: 7px 0; }
</style>
