<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowRight, Search } from '@element-plus/icons-vue'

import PageHeader from '@/components/PageHeader.vue'
import { listGroups, type GroupView } from '@/api/groups'
import { listTasks } from '@/api/tasks'
import { listFiles } from '@/api/files'
import { listAnnouncements, listDiscussions } from '@/api/collaboration'
import { useSessionStore } from '@/stores/session'

type SearchType = '任务' | '文件' | '讨论' | '公告'
interface SearchItem {
  id: string
  type: SearchType
  title: string
  detail: string
  content?: string
  tab?: string
  groupId: string
  path: string
}

const router = useRouter()
const session = useSessionStore()
const groups = ref<GroupView[]>([])
const items = ref<SearchItem[]>([])
const keyword = ref('')
const typeFilter = ref<'' | SearchType>('')
const loading = ref(false)
const searchTypes: SearchType[] = ['任务', '文件', '讨论', '公告']

const typeTagMap: Record<SearchType, 'primary' | 'success' | 'info' | 'warning'> = {
  任务: 'primary',
  文件: 'success',
  讨论: 'info',
  公告: 'warning',
}

const queryMatched = computed(() => {
  const query = keyword.value.trim().toLowerCase()
  return items.value.filter(item => !query || `${item.title} ${item.detail} ${item.content ?? ''}`.toLowerCase().includes(query))
})

const typeCounts = computed(() => {
  const counts: Record<string, number> = { '': queryMatched.value.length }
  for (const t of searchTypes) counts[t] = queryMatched.value.filter(i => i.type === t).length
  return counts
})

const results = computed(() =>
  typeFilter.value ? queryMatched.value.filter(item => item.type === typeFilter.value) : queryMatched.value,
)

function groupName(id: string) {
  return groups.value.find(group => group.id === id)?.name ?? '未知小组'
}

onMounted(async () => {
  loading.value = true
  try {
    groups.value = await listGroups()
    const bundles = await Promise.all(groups.value.map(async group => {
      const [tasks, files, discussions, announcements] = await Promise.all([
        listTasks(group.id), listFiles(group.id), listDiscussions(group.id), listAnnouncements(group.id),
      ])
      return [
        ...tasks.map(task => ({ id: task.id, type: '任务' as const, title: task.title, detail: task.description ?? '', groupId: group.id, path: '/tasks' })),
        ...files.map(file => ({ id: file.id, type: '文件' as const, title: file.name, detail: `v${file.versionNo}`, groupId: group.id, path: '/files' })),
        ...discussions.map(post => ({ id: post.id, type: '讨论' as const, tab: 'discussion', content: post.content, title: post.content.slice(0, 60), detail: post.authorName, groupId: group.id, path: '/collaboration' })),
        ...announcements.map(post => ({ id: post.id, type: '公告' as const, tab: 'announcement', content: post.content, title: post.content.slice(0, 60), detail: post.authorName, groupId: group.id, path: '/collaboration' })),
      ]
    }))
    items.value = bundles.flat()
  } catch {
    ElMessage.error('统一搜索数据加载失败')
  } finally {
    loading.value = false
  }
})

async function open(item: SearchItem) {
  session.switchGroup(item.groupId)
  await router.push({ path: item.path, query: { group: item.groupId, item: item.id, tab: item.tab } })
}
</script>

<template>
  <PageHeader
    title="统一搜索"
    subtitle="跨小组快速检索当前账号有权访问的任务、共享资料、讨论与公告"
  />

  <div class="search-box-wrap">
    <el-input
      v-model="keyword"
      size="large"
      clearable
      :prefix-icon="Search"
      placeholder="输入关键词搜索任务、文件、讨论或公告…"
      aria-label="统一搜索关键词"
    />
  </div>

  <div class="tt-filter-bar">
    <div class="tt-filter-pills" role="tablist" aria-label="搜索类型筛选">
      <button
        type="button"
        class="tt-filter-pill"
        :class="{ 'is-active': typeFilter === '' }"
        @click="typeFilter = ''"
      >
        全部 <small>{{ typeCounts[''] }}</small>
      </button>
      <button
        v-for="t in searchTypes"
        :key="t"
        type="button"
        class="tt-filter-pill"
        :class="{ 'is-active': typeFilter === t }"
        @click="typeFilter = t"
      >
        {{ t }} <small>{{ typeCounts[t] }}</small>
      </button>
    </div>
  </div>

  <el-skeleton v-if="loading" :rows="6" animated />
  <div v-else-if="results.length === 0" class="tt-surface">
    <el-empty description="没有找到匹配内容" />
  </div>
  <section v-else class="search-results">
    <button
      v-for="item in results"
      :key="`${item.type}-${item.id}`"
      type="button"
      class="search-result-row"
      :aria-label="`打开${item.type}：${item.title}`"
      @click="open(item)"
    >
      <el-tag size="small" :type="typeTagMap[item.type]" effect="light">{{ item.type }}</el-tag>
      <div style="min-width: 0">
        <strong>{{ item.title }}</strong>
        <span>{{ groupName(item.groupId) }} · {{ item.detail || '无补充说明' }}</span>
      </div>
      <el-icon style="color: var(--tt-text-muted)"><ArrowRight /></el-icon>
    </button>
  </section>
</template>
