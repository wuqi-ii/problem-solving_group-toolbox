<script setup lang="ts">
import GroupDraft from '@/components/GroupDraft.vue'
import { useRoute } from 'vue-router'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ChatDotRound, Check, Delete, Edit, Paperclip, Plus, Search, Upload } from '@element-plus/icons-vue'

import PageHeader from '@/components/PageHeader.vue'
import { listGroups, listMembers, type GroupView, type MemberView } from '@/api/groups'
import { avatarInitial, avatarStyle, formatDateTime24, formatShortDue } from '@/utils/ui'
import { downloadFile, listFiles, uploadFile, type FileView } from '@/api/files'
import { useSessionStore } from '@/stores/session'
import { apiErrorMessage, isDialogDismissal } from '@/api/errors'
import { createTaskComment, deletePost, listTaskComments, type CollaborationPostView } from '@/api/collaboration'
import {
  cancelTask, createTask, listTasks, reviewAdvice, reviewTask, submitTask, updateTask,
  type ReviewDecision, type TaskPriority, type TaskDeliveryMode, type TaskStatus, type TaskSubmission, type TaskView,
} from '@/api/tasks'

const groups = ref<GroupView[]>([])
const route = useRoute()
const linkedGroupId = computed(() => typeof route.query.group === 'string' ? route.query.group : '')
const linkedItemId = computed(() => typeof route.query.item === 'string' ? route.query.item : '')
const linkedGroupUnavailable = computed(() => Boolean(linkedGroupId.value && !groups.value.some(group => group.id === linkedGroupId.value)))
const focusedId = computed(() => linkedGroupId.value === activeGroupId.value ? linkedItemId.value : '')
function selectLinkedGroup() {
  if (linkedGroupId.value && !linkedGroupUnavailable.value) activeGroupId.value = linkedGroupId.value
}
watch(linkedGroupId, selectLinkedGroup)

const members = ref<MemberView[]>([])
const tasks = ref<TaskView[]>([])
const files = ref<FileView[]>([])
const session = useSessionStore()
const activeGroupId = computed({
  get: () => session.activeGroupId ?? '',
  set: (value: string) => session.switchGroup(value || null),
})
const loading = ref(false)
const initializing = ref(true)
const submitting = ref(false)
const createVisible = ref(false)
const uploadingReference = ref(false)
const referenceInput = ref<HTMLInputElement>()
const submitVisible = ref(false)
const reviewVisible = ref(false)
const commentsVisible = ref(false)
const comments = ref<CollaborationPostView[]>([])
const commentContent = ref('')
const activeTask = ref<TaskView | null>(null)
const editingTask = ref<TaskView | null>(null)
const keyword = ref('')
const statusFilter = ref<TaskStatus | ''>('')

const createForm = reactive({
  title: '', description: '', priority: 'NORMAL' as TaskPriority, dueAt: '' as string | Date, assigneeIds: [] as string[], allMembers: false, deliveryMode: 'INDIVIDUAL' as TaskDeliveryMode, coordinatorId: '', attachmentFileId: '',
})
const submitForm = reactive({ content: '', attachmentFileId: '' })
const activeSubmission = ref<TaskSubmission>()
const finalDelivery = ref(false)
const publisherId = computed(() => editingTask.value?.createdBy ?? session.user?.id)
const eligibleMembers = computed(() => members.value.filter(member =>
  member.userId !== publisherId.value || (!createForm.allMembers && createForm.deliveryMode !== 'INDIVIDUAL')))
const selectedAssignees = computed(() => eligibleMembers.value
  .filter(member => createForm.allMembers || createForm.assigneeIds.includes(member.userId))
  .map(member => member.userId))
const reviewForm = reactive({ decision: 'APPROVED' as ReviewDecision, comment: '' })

const statusText: Record<TaskStatus, string> = {
  OPEN: '已发布', IN_PROGRESS: '进行中', SUBMITTED: '待审核', NEEDS_CHANGES: '需修改', COMPLETED: '已完成', CANCELLED: '已取消',
}
const statusType: Record<TaskStatus, 'info' | 'primary' | 'warning' | 'danger' | 'success'> = {
  OPEN: 'info', IN_PROGRESS: 'primary', SUBMITTED: 'warning', NEEDS_CHANGES: 'danger', COMPLETED: 'success', CANCELLED: 'info',
}
const priorityText: Record<TaskPriority, string> = { LOW: '低', NORMAL: '普通', HIGH: '高', URGENT: '紧急' }
const statusOrder: TaskStatus[] = ['OPEN', 'IN_PROGRESS', 'SUBMITTED', 'NEEDS_CHANGES', 'COMPLETED', 'CANCELLED']
const activeGroup = computed(() => groups.value.find((group) => group.id === activeGroupId.value))
const canCreateTask = computed(() => activeGroup.value?.myRole === 'LEADER'
  || activeGroup.value?.myPermissions.includes('TASK_CREATE'))
const statusCounts = computed(() => {
  const counts: Record<string, number> = { '': tasks.value.length }
  for (const s of statusOrder) counts[s] = tasks.value.filter(t => t.status === s).length
  return counts
})
const priorities: TaskPriority[] = ['URGENT', 'HIGH', 'NORMAL', 'LOW']
const direction = ref('desc')
const workflow: TaskStatus[] = ['NEEDS_CHANGES', 'SUBMITTED', 'IN_PROGRESS', 'OPEN', 'COMPLETED', 'CANCELLED']
const visibleTasks = computed(() => tasks.value.filter((task) => {
  if (focusedId.value) return task.id === focusedId.value
  const matchesStatus = !statusFilter.value || task.status === statusFilter.value
  const query = keyword.value.trim().toLowerCase()
  return matchesStatus && (!query || task.title.toLowerCase().includes(query) || task.description?.toLowerCase().includes(query))
 }).sort((a, b) =>
  (priorities.indexOf(a.priority) - priorities.indexOf(b.priority)) * (direction.value === 'desc' ? 1 : -1)
  || workflow.indexOf(a.status) - workflow.indexOf(b.status)
  || (a.dueAt ? Date.parse(a.dueAt) : Infinity) - (b.dueAt ? Date.parse(b.dueAt) : Infinity)
))
const sections = computed(() => (direction.value === 'desc' ? priorities : [...priorities].reverse())
  .map(priority => ({ priority, items: visibleTasks.value.filter(task => task.priority === priority) }))
  .filter(section => section.items.length))

async function initialize() {
  try {
    groups.value = await listGroups()
    selectLinkedGroup()
    if (!groups.value.some(group => group.id === activeGroupId.value)) {
      activeGroupId.value = groups.value[0]?.id ?? ''
    } else if (activeGroupId.value) {
      await loadGroupData(activeGroupId.value)
    }
  } catch { ElMessage.error('小组列表加载失败') }
  finally { initializing.value = false }
}

let loadVersion = 0

async function loadGroupData(groupId: string) {
  if (groupId !== activeGroupId.value) return
  const version = ++loadVersion
  loading.value = Boolean(groupId)
  if (!groupId) return
  try {
    const result = await Promise.all([listTasks(groupId), listMembers(groupId), listFiles(groupId)])
    if (version !== loadVersion || groupId !== activeGroupId.value) return
    tasks.value = result[0]
    members.value = result[1]
    files.value = result[2]
  } catch {
    if (version === loadVersion && groupId === activeGroupId.value) ElMessage.error('任务数据加载失败')
  } finally {
    if (version === loadVersion && groupId === activeGroupId.value) loading.value = false
  }
}

async function submitCreate() {
  if (!createForm.title.trim() || selectedAssignees.value.length === 0) return ElMessage.warning('请填写标题并选择执行人')
  if (createForm.deliveryMode === 'COLLABORATIVE' && (selectedAssignees.value.length < 2 || !selectedAssignees.value.includes(createForm.coordinatorId))) {
    return ElMessage.warning('请选择至少两名执行人，并指定汇总人')
  }
  if (uploadingReference.value) return
  submitting.value = true
  try {
    const payload = {
      title: createForm.title,
      description: createForm.description,
      priority: createForm.priority,
      dueAt: createForm.dueAt ? new Date(createForm.dueAt).toISOString() : null,
      assigneeIds: selectedAssignees.value,
      allMembers: createForm.allMembers,
      attachmentFileId: createForm.attachmentFileId || null,
      clearAttachment: !createForm.attachmentFileId,
      deliveryMode: createForm.deliveryMode,
      coordinatorId: createForm.deliveryMode === 'COLLABORATIVE' ? createForm.coordinatorId : null,
    }
    if (editingTask.value) await updateTask(editingTask.value.id, payload)
    else await createTask(activeGroupId.value, payload)
    Object.assign(createForm, { title: '', description: '', priority: 'NORMAL', dueAt: '', assigneeIds: [], allMembers: false, deliveryMode: 'INDIVIDUAL', coordinatorId: '', attachmentFileId: '' })
    createVisible.value = false
    ElMessage.success(editingTask.value ? '任务已更新' : '任务已发布')
    editingTask.value = null
    await loadGroupData(activeGroupId.value)
  } catch (error: unknown) { ElMessage.error(apiErrorMessage(error, '任务发布失败')) }
  finally { submitting.value = false }
}

async function uploadReference(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  const groupId = activeGroupId.value
  if (!file || !groupId) return
  const editing = editingTask.value?.id
  uploadingReference.value = true
  try {
    const uploaded = await uploadFile(groupId, file)
    if (groupId !== activeGroupId.value) return
    files.value = [uploaded, ...files.value.filter(item => item.id !== uploaded.id)]
    if (createVisible.value && editing === editingTask.value?.id) {
      createForm.attachmentFileId = uploaded.id
      ElMessage.success('已上传到共享资料库并选为附件')
    }
  } catch (error: unknown) {
    ElMessage.error(apiErrorMessage(error, '上传附件失败'))
  } finally {
    uploadingReference.value = false
    input.value = ''
  }
}

function openCreate() {
  editingTask.value = null
  Object.assign(createForm, { title: '', description: '', priority: 'NORMAL', dueAt: '', assigneeIds: [], allMembers: false, deliveryMode: 'INDIVIDUAL', coordinatorId: '', attachmentFileId: '' })
  createVisible.value = true
}

function openEdit(task: TaskView) {
  editingTask.value = task
  Object.assign(createForm, {
    title: task.title, description: task.description ?? '', priority: task.priority,
    dueAt: task.dueAt ? new Date(task.dueAt) : '', assigneeIds: task.assignees.map(item => item.userId),
    allMembers: false, deliveryMode: task.deliveryMode, coordinatorId: task.coordinatorId ?? '', attachmentFileId: task.attachmentFileId ?? '',
  })
  createVisible.value = true
}

async function cancel(task: TaskView) {
  try {
    await ElMessageBox.confirm(`确定取消任务“${task.title}”？`, '取消任务', { type: 'warning' })
    await cancelTask(task.id)
    await loadGroupData(activeGroupId.value)
    ElMessage.success('任务已取消')
  } catch (error: unknown) {
    if (!isDialogDismissal(error)) ElMessage.error(apiErrorMessage(error, '取消失败'))
  }
}

function openSubmit(task: TaskView, isFinal = false) {
  finalDelivery.value = isFinal
  activeTask.value = task
  Object.assign(submitForm, { content: '', attachmentFileId: '' })
  submitVisible.value = true
}

async function saveSubmission() {
  if (!activeTask.value || !submitForm.content.trim()) return ElMessage.warning('请填写成果说明')
  submitting.value = true
  try {
    await submitTask(activeTask.value.id, submitForm.content, submitForm.attachmentFileId, finalDelivery.value)
    submitVisible.value = false
    ElMessage.success(activeTask.value.deliveryMode === 'COLLABORATIVE' && !finalDelivery.value ? '分工成果已保存' : '成果已提交，等待审核')
    await loadGroupData(activeGroupId.value)
  } catch (error: unknown) { ElMessage.error(apiErrorMessage(error, '提交失败')) }
  finally { submitting.value = false }
}

const advice = ref('')
const adviceError = ref('')
const generatingAdvice = ref(false)
let adviceVersion = 0

async function generateAdvice() {
  if (!activeTask.value || !activeSubmission.value || generatingAdvice.value) return
  const version = ++adviceVersion
  generatingAdvice.value = true
  adviceError.value = ''
  try {
    const result = await reviewAdvice(activeTask.value.id, activeSubmission.value.id)
    if (version === adviceVersion) advice.value = result
  } catch (error) {
    if (version === adviceVersion) adviceError.value = apiErrorMessage(error, '建议生成失败，可继续人工审核')
  } finally {
    if (version === adviceVersion) generatingAdvice.value = false
  }
}

function pendingReviews(task: TaskView) {
  return task.submissions.filter(submission => submission.canReview)
}

function openPendingReview(task: TaskView, id?: string) {
  const pending = pendingReviews(task)
  const submission = id ? pending.find(item => item.id === id) : pending[0]
  if (submission) openReview(task, submission)
}

function openReview(task: TaskView, submission: TaskSubmission) {
  adviceVersion++
  advice.value = adviceError.value = ''
  generatingAdvice.value = false
  activeSubmission.value = submission
  activeTask.value = task
  Object.assign(reviewForm, { decision: 'APPROVED', comment: '' })
  reviewVisible.value = true
}

async function saveReview() {
  if (!activeTask.value || !activeSubmission.value) return
  submitting.value = true
  try {
    await reviewTask(activeTask.value.id, reviewForm.decision, reviewForm.comment, activeSubmission.value.id)
    reviewVisible.value = false
    ElMessage.success(reviewForm.decision === 'APPROVED' ? '该成果已通过审核' : '已退回修改')
    await loadGroupData(activeGroupId.value)
  } catch (error: unknown) { ElMessage.error(apiErrorMessage(error, '审核失败')) }
  finally { submitting.value = false }
}

async function openComments(task: TaskView) {
  activeTask.value = task
  commentContent.value = ''
  commentsVisible.value = true
  try { comments.value = await listTaskComments(task.id) }
  catch { ElMessage.error('任务留言加载失败') }
}

async function saveComment() {
  if (!activeTask.value || !commentContent.value.trim()) return ElMessage.warning('请输入留言内容')
  submitting.value = true
  try {
    await createTaskComment(activeTask.value.id, commentContent.value)
    commentContent.value = ''
    comments.value = await listTaskComments(activeTask.value.id)
    ElMessage.success('留言已发布')
  } catch (error: unknown) { ElMessage.error(apiErrorMessage(error, '留言发布失败')) }
  finally { submitting.value = false }
}

async function removeComment(comment: CollaborationPostView) {
  try {
    await ElMessageBox.confirm('确定删除这条任务留言？', '删除留言', { type: 'warning' })
    await deletePost(comment.id)
    if (activeTask.value) comments.value = await listTaskComments(activeTask.value.id)
  } catch (error: unknown) {
    if (!isDialogDismissal(error)) ElMessage.error(apiErrorMessage(error, '删除失败'))
  }
}

function formatTime(value: string | null) {
  return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '未设置'
}

function memberName(userId: string | null) {
  const member = members.value.find(item => item.userId === userId)
  return member?.groupNickname || member?.nickname || '未指定或已离组'
}

async function downloadReference(task: TaskView) {
  if (!task.attachmentFileId || !task.attachmentName) return
  try {
    await downloadFile({ id: task.attachmentFileId, name: task.attachmentName })
  } catch (error: unknown) {
    ElMessage.error(apiErrorMessage(error, '任务附件下载失败'))
  }
}

function downloadAttachment(submission: TaskSubmission) {
  if (!submission?.attachmentFileId || !submission.attachmentName) return
  return downloadFile({ id: submission.attachmentFileId, name: submission.attachmentName })
}

watch(activeGroupId, groupId => {
  createVisible.value = submitVisible.value = reviewVisible.value = commentsVisible.value = false
  tasks.value = []
  members.value = []
  files.value = []
  void loadGroupData(groupId)
}, { flush: 'sync' })
onMounted(initialize)
</script>

<template>
  <PageHeader
    title="任务与成果"
    subtitle="从任务指派、版本提交到审核归档，完整沉淀协作过程"
  >
    <template #badge>
      <span v-if="activeGroup" class="tt-pill tt-pill--brand">{{ activeGroup.name }}</span>
    </template>
    <template #actions>
      <GroupDraft v-if="activeGroup" :key="activeGroup.id" :group="activeGroup" />
      <el-button v-if="canCreateTask" type="primary" :icon="Plus" :disabled="!activeGroupId" @click="openCreate">
        发布任务
      </el-button>
    </template>
  </PageHeader>

  <div v-if="!initializing && linkedGroupUnavailable" class="tt-alert-stack">
    <el-alert title="链接对应的小组已无法访问" type="warning" :closable="false" show-icon />
  </div>

  <div v-if="linkedItemId" class="tt-focus-bar">
    <span>当前正在查看定向定位的任务详情</span>
    <router-link :to="$route.path">返回完整列表</router-link>
  </div>

  <el-skeleton v-if="initializing || loading" :rows="5" animated />
  <div v-else-if="groups.length === 0" class="tt-surface">
    <el-empty description="请先创建或加入一个小组" />
  </div>
  <div v-else-if="tasks.length === 0" class="tt-surface">
    <el-empty :description="focusedId ? '该任务不存在或已无法访问' : '该小组还没有任务'" />
  </div>
  <template v-else>
    <div v-if="!focusedId" class="tt-filter-bar">
      <div class="tt-filter-pills" role="tablist" aria-label="任务状态筛选">
        <button
          type="button"
          class="tt-filter-pill"
          :class="{ 'is-active': statusFilter === '' }"
          @click="statusFilter = ''"
        >
          全部 <small>{{ statusCounts[''] }}</small>
        </button>
        <button
          v-for="st in statusOrder"
          :key="st"
          type="button"
          class="tt-filter-pill"
          :class="{ 'is-active': statusFilter === st }"
          @click="statusFilter = st"
        >
          {{ statusText[st] }} <small>{{ statusCounts[st] }}</small>
        </button>
      </div>
      <div class="tt-filter-inputs">
        <el-select v-model="direction" aria-label="紧急度排序">
          <el-option label="紧急度从高到低" value="desc" />
          <el-option label="紧急度从低到高" value="asc" />
        </el-select>
        <el-input
          v-model="keyword"
          clearable
          :prefix-icon="Search"
          placeholder="搜索任务标题或说明"
          aria-label="搜索任务标题或说明"
        />
      </div>
    </div>

    <div v-if="visibleTasks.length === 0" class="tt-surface">
      <el-empty :description="focusedId ? '该任务不存在或已无法访问' : '没有符合条件的任务'" />
    </div>
    <template v-else>
    <section v-for="section in sections" :key="section.priority" class="task-list">
      <header v-if="!focusedId" class="priority-heading">
        <span class="priority-dot" :class="section.priority">{{ priorityText[section.priority] }}</span>
        <strong>{{ section.items.length }} 项任务</strong>
      </header>
      <details v-for="task in section.items" :key="task.id" class="task-card" :open="focusedId === task.id">
        <summary class="task-summary">
          <span class="task-chevron" aria-hidden="true" />
          <span v-if="focusedId" class="priority-dot" :class="task.priority">{{ priorityText[task.priority] }}</span>
          <strong class="task-summary-title">{{ task.title }}</strong>
          <div class="task-tags">
            <el-tag size="small" :type="statusType[task.status]">{{ statusText[task.status] }}</el-tag>
            <el-tag v-if="task.overdue" size="small" type="danger">已逾期</el-tag>
            <button v-if="pendingReviews(task).length === 1" type="button" class="review-entry"
              @click.stop.prevent="openPendingReview(task)">审核成果 · AI 辅助</button>
            <select v-else-if="pendingReviews(task).length > 1" class="review-entry" aria-label="选择待审核成果"
              value="" @click.stop @change="openPendingReview(task, ($event.target as HTMLSelectElement).value); ($event.target as HTMLSelectElement).value = ''">
              <option value="" disabled>选择成果 · AI 辅助审核</option>
              <option v-for="item in pendingReviews(task)" :key="item.id" :value="item.id">
                {{ memberName(item.submittedBy) }} · v{{ item.versionNo }}
              </option>
            </select>
          </div>
          <span class="task-summary-due" :class="{ 'is-overdue': task.overdue }">
            {{ task.dueAt ? `截止 ${formatShortDue(task.dueAt)}` : '无截止时间' }}
          </span>
        </summary>

        <div class="task-detail">
          <div class="task-detail-top">
            <div class="task-desc-block">
              <div class="task-desc-label">任务说明</div>
              <p class="task-desc-text">{{ task.description || '暂无任务说明' }}</p>
              <button
                v-if="task.attachmentFileId && task.attachmentName"
                type="button"
                class="task-ref-chip"
                @click="downloadReference(task)"
              >
                <el-icon><Paperclip /></el-icon>
                <span>任务参考附件 · {{ task.attachmentName }}</span>
              </button>
            </div>
            <div class="task-actions">
              <el-button size="small" :icon="ChatDotRound" @click="openComments(task)">留言</el-button>
              <el-button v-if="task.canSubmit" size="small" type="primary" :icon="Upload" @click="openSubmit(task)">
                {{ task.deliveryMode === 'COLLABORATIVE' ? '提交分工成果' : '提交我的成果' }}
              </el-button>
              <el-button
                v-if="task.deliveryMode === 'LEGACY' && task.latestSubmission?.canReview"
                size="small"
                type="success"
                :icon="Check"
                @click="openReview(task, task.latestSubmission)"
              >
                审核
              </el-button>
              <el-button v-if="task.canEdit ?? task.canManage" size="small" :icon="Edit" @click="openEdit(task)">编辑</el-button>
              <el-button v-if="task.canManage" size="small" type="danger" plain :icon="Delete" @click="cancel(task)">取消</el-button>
            </div>
          </div>

          <div class="task-meta-bar">
            <span>
              执行人：
              <span v-if="task.assignees.length" class="assignee-chips">
                <router-link
                  v-for="item in task.assignees"
                  :key="item.userId"
                  class="member-chip"
                  :to="{ name: 'member-profile', params: { groupId: activeGroupId, userId: item.userId } }"
                >
                  <span class="tt-avatar tt-avatar--sm" :style="avatarStyle(item.userId)">
                    {{ avatarInitial(members.find(m => m.userId === item.userId)?.groupNickname || item.nickname) }}
                  </span>
                  {{ members.find(member => member.userId === item.userId)?.groupNickname || item.nickname }}
                </router-link>
              </span>
              <span v-else class="muted">暂无当前执行人</span>
            </span>
            <span v-if="task.dueAt">截止时间：{{ formatDateTime24(task.dueAt) }}</span>
            <span v-if="task.historicalAssignees.length">
              历史执行人：{{ task.historicalAssignees.map((item) => item.nickname).join('、') }}
            </span>
          </div>

          <div v-if="task.deliveryMode !== 'LEGACY'" class="delivery-box">
            <div class="delivery-box__head">
              <div>
                <strong>{{ task.deliveryMode === 'INDIVIDUAL' ? '每人独立提交' : '多人协作交付' }}</strong>
                <span class="muted" style="margin-left: 10px">
                  <template v-if="task.deliveryMode === 'INDIVIDUAL'">
                    已提交 {{ task.assignees.filter(member => ['SUBMITTED', 'COMPLETED', 'NEEDS_CHANGES'].includes(member.progress)).length }}/{{ task.assignees.length }} ·
                    已通过 {{ task.assignees.filter(member => member.progress === 'COMPLETED').length }}/{{ task.assignees.length }}
                  </template>
                  <template v-else>
                    汇总人：{{ memberName(task.coordinatorId) }}（各成员提交分工成果后，由汇总人提交最终成果）
                  </template>
                </span>
              </div>
              <el-button v-if="task.canFinalize" size="small" type="primary" :icon="Upload" @click="openSubmit(task, true)">
                提交最终成果
              </el-button>
            </div>

            <div class="assignee-progress-grid">
              <div v-for="member in task.assignees" :key="member.userId" class="assignee-progress-pill">
                <span class="tt-avatar tt-avatar--sm" :style="avatarStyle(member.userId)">
                  {{ avatarInitial(memberName(member.userId)) }}
                </span>
                <span>{{ memberName(member.userId) }}</span>
                <el-tag size="small" :type="statusType[member.progress]">
                  {{ task.deliveryMode === 'COLLABORATIVE' && member.progress === 'SUBMITTED' ? '已提交分工' : statusText[member.progress] }}
                </el-tag>
              </div>
            </div>

            <el-collapse v-if="task.submissions.length" class="submission-collapse">
              <el-collapse-item :title="task.canReview ? `审核成果（${task.submissions.filter(item => item.canReview).length} 份待审 / 共 ${task.submissions.length} 份）` : `查看成果与提交记录（${task.submissions.length} 份）`">
                <div v-for="submission in task.submissions" :key="submission.id" class="submission-item">
                  <div class="submission-item__head">
                    <strong>
                      {{ memberName(submission.submittedBy) }} ·
                      {{ task.deliveryMode === 'COLLABORATIVE' ? (submission.finalDelivery ? '最终成果' : '分工成果') : '个人成果' }} ·
                      v{{ submission.versionNo }}
                    </strong>
                    <span class="muted">{{ formatDateTime24(submission.submittedAt) }}</span>
                  </div>
                  <p class="submission-item__body">{{ submission.content }}</p>
                  <div class="submission-item__foot">
                    <el-button
                      v-if="submission.attachmentFileId"
                      size="small"
                      text
                      type="primary"
                      :icon="Paperclip"
                      @click="downloadAttachment(submission)"
                    >
                      下载成果附件 · {{ submission.attachmentName }}
                    </el-button>
                    <el-button
                      v-if="submission.canReview"
                      size="small"
                      type="primary"
                      plain
                      :icon="Check"
                      @click="openReview(task, submission)"
                    >
                      审核此成果
                    </el-button>
                  </div>
                  <div
                    v-if="submission.reviewDecision"
                    class="review-callout"
                    :class="{ 'is-rejected': submission.reviewDecision !== 'APPROVED' }"
                  >
                    {{ submission.reviewDecision === 'APPROVED' ? '审核通过' : '退回修改' }}{{ submission.reviewComment ? ` · ${submission.reviewComment}` : '' }}
                  </div>
                </div>
              </el-collapse-item>
            </el-collapse>
          </div>

          <div v-else-if="task.latestSubmission" class="delivery-box">
            <div class="delivery-box__head">
              <strong>最新成果 v{{ task.latestSubmission.versionNo }}</strong>
              <span class="muted">{{ formatDateTime24(task.latestSubmission.submittedAt) }}</span>
            </div>
            <p class="submission-item__body">{{ task.latestSubmission.content }}</p>
            <div class="submission-item__foot">
              <el-button
                v-if="task.latestSubmission.attachmentFileId"
                size="small"
                text
                type="primary"
                :icon="Paperclip"
                @click="downloadAttachment(task.latestSubmission)"
              >
                下载成果附件 · {{ task.latestSubmission.attachmentName }}
              </el-button>
            </div>
            <div
              v-if="task.latestSubmission.reviewDecision"
              class="review-callout"
              :class="{ 'is-rejected': task.latestSubmission.reviewDecision !== 'APPROVED' }"
            >
              {{ task.latestSubmission.reviewDecision === 'APPROVED' ? '审核通过' : '退回修改' }}：{{ task.latestSubmission.reviewComment || '无审核说明' }}
            </div>
            <el-collapse v-if="task.submissions.length > 1" class="submission-collapse">
              <el-collapse-item :title="`查看全部 ${task.submissions.length} 个提交版本`">
                <div v-for="submission in task.submissions" :key="submission.id" class="submission-item">
                  <div class="submission-item__head">
                    <strong>v{{ submission.versionNo }}</strong>
                    <span class="muted">{{ formatDateTime24(submission.submittedAt) }}</span>
                  </div>
                  <p class="submission-item__body">{{ submission.content }}</p>
                  <div class="submission-item__foot">
                    <el-button
                      v-if="submission.attachmentFileId"
                      size="small"
                      text
                      type="primary"
                      :icon="Paperclip"
                      @click="downloadAttachment(submission)"
                    >
                      下载成果附件 · {{ submission.attachmentName }}
                    </el-button>
                  </div>
                  <div
                    v-if="submission.reviewDecision"
                    class="review-callout"
                    :class="{ 'is-rejected': submission.reviewDecision !== 'APPROVED' }"
                  >
                    {{ submission.reviewDecision === 'APPROVED' ? '审核通过' : '退回修改' }} · {{ submission.reviewComment || '无审核说明' }}
                  </div>
                </div>
              </el-collapse-item>
            </el-collapse>
          </div>
        </div>
      </details>
    </section>
    </template>
  </template>

  <el-dialog v-model="createVisible" :title="editingTask ? '编辑任务' : `在 ${activeGroup?.name ?? ''} 发布任务`" width="560px" @closed="editingTask = null">
    <el-form label-position="top">
      <el-form-item label="任务标题"><el-input v-model="createForm.title" maxlength="100" show-word-limit /></el-form-item>
      <el-form-item label="任务说明"><el-input v-model="createForm.description" type="textarea" :rows="4" maxlength="2000" show-word-limit /></el-form-item>
      <el-form-item label="任务附件（可选）">
        <el-select v-model="createForm.attachmentFileId" clearable filterable placeholder="从共享资料库选择文件">
          <el-option v-for="file in files" :key="file.id" :label="file.name" :value="file.id" />
        </el-select>
        <input ref="referenceInput" type="file" class="hidden-input" @change="uploadReference">
        <el-button text :loading="uploadingReference" @click="referenceInput?.click()">上传到资料库并附上</el-button>
      </el-form-item>
      <div class="form-grid">
        <el-form-item label="优先级"><el-select v-model="createForm.priority"><el-option label="低" value="LOW" /><el-option label="普通" value="NORMAL" /><el-option label="高" value="HIGH" /><el-option label="紧急" value="URGENT" /></el-select></el-form-item>
        <el-form-item label="截止时间"><el-date-picker v-model="createForm.dueAt" type="datetime" format="YYYY年MM月DD日 HH:mm" time-format="HH:mm" placeholder="选择截止日期和时间（可选）" /></el-form-item>
      </div>
      <el-form-item v-if="!editingTask" label="指派范围">
        <el-radio-group v-model="createForm.allMembers">
          <el-radio :value="false">指定成员</el-radio><el-radio :value="true">全体成员（不含发布人）</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="执行人">
        <el-select v-if="!createForm.allMembers" v-model="createForm.assigneeIds" multiple placeholder="选择执行人">
          <el-option v-for="member in eligibleMembers" :key="member.userId" :label="member.groupNickname || member.nickname" :value="member.userId" />
        </el-select>
        <details v-else>
          <summary>发布时指派给当前 {{ eligibleMembers.length }} 名组员</summary>
          <div>{{ eligibleMembers.map(member => member.groupNickname || member.nickname).join('、') }}</div>
        </details>
      </el-form-item>
      <el-form-item v-if="!editingTask" label="提交方式">
        <div>
          <el-radio-group v-model="createForm.deliveryMode">
            <el-radio value="INDIVIDUAL">每人独立提交</el-radio>
            <el-radio value="COLLABORATIVE">多人协作交付</el-radio>
          </el-radio-group>
          <div class="form-help">{{ createForm.deliveryMode === 'COLLABORATIVE'
            ? '每人提交分工成果，汇总人提交最终版本供审核。'
            : '每人提交自己的成果，审核结果按人记录。' }}</div>
        </div>
      </el-form-item>
      <el-form-item v-if="createForm.deliveryMode === 'COLLABORATIVE'" label="汇总人">
        <el-select v-model="createForm.coordinatorId" placeholder="从执行人中选择">
          <el-option v-for="member in members.filter(item => selectedAssignees.includes(item.userId))" :key="member.userId" :label="member.groupNickname || member.nickname" :value="member.userId" />
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer><el-button @click="createVisible = false">关闭</el-button><el-button type="primary" :loading="submitting" :disabled="uploadingReference" @click="submitCreate">{{ editingTask ? '保存修改' : '发布' }}</el-button></template>
  </el-dialog>

  <el-dialog v-model="submitVisible"  :title="finalDelivery ? '提交最终成果' : '提交任务成果'" width="520px">
    <el-form label-position="top"><el-form-item label="成果说明"><el-input v-model="submitForm.content" type="textarea" :rows="5" maxlength="2000" show-word-limit /></el-form-item><el-form-item label="资料库附件（可选）"><el-select v-model="submitForm.attachmentFileId" clearable placeholder="选择已上传的文件"><el-option v-for="file in files" :key="file.id" :label="file.name" :value="file.id" /></el-select></el-form-item></el-form>
    <template #footer><el-button @click="submitVisible = false">取消</el-button><el-button type="primary" :loading="submitting" @click="saveSubmission">{{ activeTask?.deliveryMode === 'COLLABORATIVE' && !finalDelivery ? '保存分工成果' : '提交审核' }}</el-button></template>
  </el-dialog>

  <el-dialog v-model="reviewVisible" title="审核任务成果" width="520px">
    <div v-if="activeSubmission" class="review-target">{{ memberName(activeSubmission.submittedBy) }} · v{{ activeSubmission.versionNo }} · {{ activeSubmission.content }}</div>
    <section class="review-assist">
      <strong>AI 辅助审核</strong>
      <p>生成时将任务标题、要求与本次提交说明发送给 DeepSeek Flash。附件内容需人工核查。</p>
      <el-button size="small" :loading="generatingAdvice" @click="generateAdvice">生成审核建议</el-button>
      <p v-if="adviceError" role="alert">{{ adviceError }}</p>
      <template v-if="advice">
        <p class="advice-text" aria-live="polite">{{ advice }}</p>
        <el-button size="small" :disabled="reviewForm.comment.length + advice.length + (reviewForm.comment ? 1 : 0) > 1000" @click="reviewForm.comment += (reviewForm.comment ? '\n' : '') + advice">追加到审核意见</el-button>
      </template>
    </section>
    <el-form label-position="top"><el-form-item label="审核结果"><el-radio-group v-model="reviewForm.decision"><el-radio value="APPROVED">通过</el-radio><el-radio value="CHANGES_REQUESTED">退回修改</el-radio></el-radio-group></el-form-item><el-form-item label="审核意见"><el-input v-model="reviewForm.comment" type="textarea" :rows="4" maxlength="1000" show-word-limit /></el-form-item></el-form>
    <template #footer><el-button @click="reviewVisible = false">取消</el-button><el-button type="primary" :loading="submitting" @click="saveReview">确认审核</el-button></template>
  </el-dialog>

  <el-dialog v-model="commentsVisible" :title="`任务留言 · ${activeTask?.title ?? ''}`" width="600px">
    <div class="task-comment-editor"><el-input v-model="commentContent" type="textarea" :rows="3" maxlength="2000" show-word-limit placeholder="记录问题、进展或协作说明" /><el-button type="primary" :loading="submitting" @click="saveComment">发布留言</el-button></div>
    <el-empty v-if="comments.length === 0" description="还没有任务留言" />
    <div v-else class="task-comment-list">
      <article v-for="comment in comments" :key="comment.id">
        <header><router-link :to="{ name: 'member-profile', params: { groupId: comment.groupId, userId: comment.createdBy } }">{{ members.find(member => member.userId === comment.createdBy)?.groupNickname || comment.authorName }}</router-link><span>{{ formatTime(comment.createdAt) }}</span></header>
        <p>{{ comment.content }}</p>
        <el-button v-if="comment.canDelete" text type="danger" @click="removeComment(comment)">删除</el-button>
      </article>
    </div>
    <template #footer><el-button @click="commentsVisible = false">关闭</el-button></template>
  </el-dialog>
</template>

<style scoped>
.review-entry { cursor: pointer; padding: 4px 9px; border: 1px solid var(--tt-brand-200); border-radius: 6px; background: var(--tt-brand-50); color: var(--tt-brand-700); font-size: 13px; }
.review-assist { margin: 16px 0; padding: 14px; background: var(--tt-brand-50); border-radius: 8px; }
.review-assist p { font-size: 13px; line-height: 1.6; }
.advice-text { white-space: pre-wrap; overflow-wrap: anywhere; }
</style>
