<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Check, Refresh } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import { apiErrorMessage } from '@/api/errors'
import { listNotifications, markAllNotificationsRead, markNotificationRead, type NotificationView } from '@/api/notifications'
import { formatDateTime24 } from '@/utils/ui'

const router = useRouter()
const items = ref<NotificationView[]>([])
const loading = ref(false)
const unreadTotal = computed(() => items.value.filter(i => !i.read).length)

async function refresh() {
  loading.value = true
  try {
    items.value = await listNotifications()
  } catch {
    ElMessage.error('通知加载失败')
  } finally {
    loading.value = false
  }
}

async function open(item: NotificationView) {
  try {
    if (item.targetPath && await router.push(item.targetPath)) return
    if (!item.read) {
      await markNotificationRead(item.id)
      item.read = true
      window.dispatchEvent(new Event('notifications-changed'))
    }
  } catch (error: unknown) {
    ElMessage.error(apiErrorMessage(error, '打开通知或更新已读状态失败'))
  }
}

async function readAll() {
  try {
    await markAllNotificationsRead()
    items.value.forEach(item => { item.read = true })
    window.dispatchEvent(new Event('notifications-changed'))
    ElMessage.success('已全部标为已读')
  } catch (error: unknown) {
    ElMessage.error(apiErrorMessage(error, '更新已读状态失败'))
  }
}

onMounted(refresh)
</script>

<template>
  <PageHeader
    title="通知中心"
    subtitle="任务指派、成果提交与审核结果、小组公告会集中出现在这里"
  >
    <template #badge>
      <span v-if="unreadTotal" class="tt-pill tt-pill--brand">{{ unreadTotal }} 条未读</span>
      <span v-else class="tt-pill">全部已读</span>
    </template>
    <template #actions>
      <el-button :icon="Refresh" :loading="loading" @click="refresh">刷新</el-button>
      <el-button type="primary" plain :icon="Check" :disabled="!unreadTotal" @click="readAll">全部已读</el-button>
    </template>
  </PageHeader>

  <el-skeleton v-if="loading && !items.length" :rows="5" animated />
  <div v-else-if="!items.length" class="tt-surface">
    <el-empty description="暂时没有通知" />
  </div>
  <div v-else class="notification-list">
    <button
      v-for="item in items"
      :key="item.id"
      type="button"
      class="notification-item"
      :class="{ unread: !item.read }"
      @click="open(item)"
    >
      <span class="notification-dot" aria-hidden="true" />
      <div>
        <strong>{{ item.title }}</strong>
        <p>{{ item.content }}</p>
        <small>{{ formatDateTime24(item.createdAt) }}</small>
      </div>
      <span v-if="!item.read" class="tt-pill tt-pill--brand">未读</span>
      <el-icon v-else style="color: var(--tt-text-muted); margin-top: 2px" aria-label="已读"><Check /></el-icon>
    </button>
  </div>
</template>
