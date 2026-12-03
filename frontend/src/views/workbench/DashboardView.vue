<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  Collection,
  DocumentChecked,
  FolderOpened,
  Promotion,
} from '@element-plus/icons-vue'

import { listGroups, type GroupView } from '@/api/groups'
import { listTasks, type TaskStatus, type TaskView } from '@/api/tasks'
import { listFiles } from '@/api/files'
import { unreadCount } from '@/api/notifications'
import { getSystemHealth } from '@/api/system'
import { useSessionStore } from '@/stores/session'
import { formatShortDue } from '@/utils/ui'

const session = useSessionStore()
const router = useRouter()
const backendStatus = ref<'checking' | 'up' | 'down'>('checking')
const groups = ref<GroupView[]>([])
const tasks = ref<TaskView[]>([])
const fileCount = ref(0)
const unread = ref(0)
const loading = ref(true)
const loadFailed = ref(false)

const filters = ['全部任务', '我的待办', '待我审核'] as const
const filter = ref<typeof filters[number]>('全部任务')
const visibleTasks = computed(() => tasks.value.filter(task => {
  if (filter.value === '我的待办') return task.canSubmit || task.canFinalize
  if (filter.value === '待我审核') return task.canReview
  return true
}))
const pageSize = ref(6)
function selectFilter(value: typeof filters[number]) {
  filter.value = value
  pageSize.value = 6
}

const statusText: Record<TaskStatus, string> = {
  OPEN: '已发布',
  IN_PROGRESS: '进行中',
  SUBMITTED: '待审核',
  NEEDS_CHANGES: '需修改',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
}
const statusType: Record<TaskStatus, 'info' | 'primary' | 'warning' | 'danger' | 'success'> = {
  OPEN: 'info',
  IN_PROGRESS: 'primary',
  SUBMITTED: 'warning',
  NEEDS_CHANGES: 'danger',
  COMPLETED: 'success',
  CANCELLED: 'info',
}

function groupName(groupId: string) {
  return groups.value.find(group => group.id === groupId)?.name ?? '未知小组'
}

function openGroupWorkspace(groupId: string) {
  session.switchGroup(groupId)
  router.push('/tasks')
}

async function loadAll() {
  tasks.value = []
  fileCount.value = 0
  if (groups.value.length === 0) return
  const [taskGroups, fileGroups] = await Promise.all([
      Promise.all(groups.value.map(group => listTasks(group.id))),
      Promise.all(groups.value.map(group => listFiles(group.id))),
    ])
  tasks.value = taskGroups.flat()
  fileCount.value = fileGroups.reduce((sum, files) => sum + files.length, 0)
}

async function refresh() {
  loading.value = true
  loadFailed.value = false
  try {
    const [health, groupData, unreadData] = await Promise.all([getSystemHealth(), listGroups(), unreadCount()])
    backendStatus.value = health.status === 'UP' ? 'up' : 'down'
    groups.value = groupData
    if (!groups.value.some(group => group.id === session.activeGroupId)) {
      session.switchGroup(groups.value[0]?.id ?? null)
    }
    unread.value = unreadData
    await loadAll()
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

onMounted(refresh)
</script>

<template>
  <header class="studio-masthead">
    <div>
      <h2>你好，{{ session.user?.nickname ?? '同学' }}。</h2>
      <p v-if="loading">正在读取工作台…</p>
      <p v-else-if="loadFailed">工作台数据暂时不可用</p>
      <p v-else-if="groups.length">{{ groups.length }} 个小组 · {{ tasks.length }} 项任务 · {{ fileCount }} 份共享资料</p>
      <p v-else>从创建或加入一个小组开始。</p>
      <router-link to="/notifications">通知中心{{ unread ? '（' + unread + ' 条未读）' : '' }} ↗</router-link>
      <small v-if="backendStatus === 'down'">工作台连接异常，请刷新重试</small>
    </div>
    <img class="studio-art" src="@/assets/team-studio.webp" alt="">
  </header>
  <div class="wb-grid studio-columns">
    <section class="studio-agenda">
      <h3>任务清单</h3>
      <div class="agenda-filters" aria-label="筛选任务">
        <button v-for="item in filters" :key="item" type="button" :aria-pressed="filter === item" @click="selectFilter(item)">{{ item }}</button>
      </div>
      <el-skeleton v-if="loading" :rows="3" animated />
      <el-result v-else-if="loadFailed" title="工作台加载失败"><template #extra><el-button @click="refresh">重新加载</el-button></template></el-result>
      <el-empty v-else-if="groups.length === 0" description="请先创建或加入小组">
        <el-button type="primary" size="small" @click="router.push('/groups')">前往小组管理</el-button>
      </el-empty>
      <el-empty v-else-if="visibleTasks.length === 0" :description="filter === '全部任务' ? '小组还没有发布任务' : '当前没有需要你处理的任务'" />
      <div v-else>
        <button
          v-for="task in visibleTasks.slice(0, pageSize)"
          :key="task.id"
          type="button"
          class="wb-task-row"
          @click="router.push({ path: '/tasks', query: { group: task.groupId, item: task.id } })"
        >
          <div class="wb-task-row__main">
            <strong>{{ task.title }}</strong>
            <span>
              {{ groupName(task.groupId) }} · 执行人：{{ task.assignees.map(item => item.nickname).join('、') || '未指派' }}
              <template v-if="task.dueAt"> · 截止 {{ formatShortDue(task.dueAt) }}</template>
            </span>
          </div>
          <div style="display: flex; align-items: center; gap: 6px; flex-shrink: 0">
            <el-tag v-if="task.canReview" size="small" type="warning">待审</el-tag>
            <el-tag size="small" :type="task.overdue ? 'danger' : statusType[task.status]">
              {{ task.overdue ? '已逾期' : statusText[task.status] }}
            </el-tag>
          </div>
        </button>
      </div>
      <el-button v-if="visibleTasks.length > pageSize" text @click="pageSize += 6">显示更多任务</el-button>
    </section>

    <aside class="studio-directory">
      <div class="wb-panel-head">
        <h3>快捷入口</h3>
      </div>
      <div class="wb-quick-grid">
        <button type="button" class="wb-quick-btn" @click="router.push('/groups')">
          <el-icon><Collection /></el-icon><span>小组与邀请</span>
        </button>
        <button type="button" class="wb-quick-btn" @click="router.push('/files')">
          <el-icon><FolderOpened /></el-icon><span>共享资料库</span>
        </button>
        <button type="button" class="wb-quick-btn" @click="router.push('/transfer')">
          <el-icon><Promotion /></el-icon><span>临时传文件</span>
        </button>
        <button type="button" class="wb-quick-btn" @click="router.push('/audit')">
          <el-icon><DocumentChecked /></el-icon><span>操作记录</span>
        </button>
      </div>

      <div v-if="groups.length" class="wb-group-mini">
        <div class="wb-group-mini__title">我的协作小组（点击切换并查看任务）</div>
        <button
          v-for="group in groups"
          :key="group.id"
          type="button"
          class="wb-group-item"
          :class="{ 'is-current': group.id === session.activeGroupId }"
          @click="openGroupWorkspace(group.id)"
        >
          <span style="overflow: hidden; text-overflow: ellipsis; white-space: nowrap">{{ group.name }}</span>
          <el-tag size="small" :type="group.myRole === 'LEADER' ? 'success' : 'info'" effect="plain">
            {{ group.myRole === 'LEADER' ? '组长' : '成员' }}
          </el-tag>
        </button>
      </div>
    </aside>
  </div>
</template>
