<script setup lang="ts">
import GroupDraft from '@/components/GroupDraft.vue'
import { useRoute } from 'vue-router'
import { computed, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Promotion, Top } from '@element-plus/icons-vue'

import PageHeader from '@/components/PageHeader.vue'
import { avatarInitial, avatarStyle, formatDateTime24 } from '@/utils/ui'
import { listGroups, type GroupView } from '@/api/groups'
import {
  createAnnouncement, createDiscussion, deletePost, listAnnouncements, listDiscussions, setPostPinned,
  type CollaborationPostView,
} from '@/api/collaboration'
import { useSessionStore } from '@/stores/session'
import { apiErrorMessage, isDialogDismissal } from '@/api/errors'

const session = useSessionStore()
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

const discussions = ref<CollaborationPostView[]>([])
const announcements = ref<CollaborationPostView[]>([])
const activeTab = ref<'discussion' | 'announcement'>('discussion')
const content = ref('')
const loading = ref(false)
const initializing = ref(true)
const submitting = ref(false)
const activeGroupId = computed({
  get: () => session.activeGroupId ?? '',
  set: (value: string) => session.switchGroup(value || null),
})
const activeGroup = computed(() => groups.value.find(group => group.id === activeGroupId.value))
const canAnnounce = computed(() => activeGroup.value?.myRole === 'LEADER'
  || activeGroup.value?.myPermissions.includes('GROUP_ANNOUNCE'))
const visiblePosts = computed(() => {
  const posts = activeTab.value === 'discussion' ? discussions.value : announcements.value
  return focusedId.value ? posts.filter(post => post.id === focusedId.value) : posts
})
watch(() => route.query.tab, tab => {
  if (tab === 'discussion' || tab === 'announcement') activeTab.value = tab
}, { immediate: true })

async function initialize() {
  try {
    groups.value = await listGroups()
    selectLinkedGroup()
    if (!groups.value.some(group => group.id === activeGroupId.value)) {
      activeGroupId.value = groups.value[0]?.id ?? ''
    } else await loadPosts(activeGroupId.value)
  } catch { ElMessage.error('协作空间加载失败') }
  finally { initializing.value = false }
}

let loadVersion = 0

async function loadPosts(groupId: string) {
  if (groupId !== activeGroupId.value) return
  const version = ++loadVersion
  loading.value = Boolean(groupId)
  if (!groupId) return
  try {
    const result = await Promise.all([listDiscussions(groupId), listAnnouncements(groupId)])
    if (version !== loadVersion || groupId !== activeGroupId.value) return
    discussions.value = result[0]
    announcements.value = result[1]
  } catch {
    if (version === loadVersion && groupId === activeGroupId.value) ElMessage.error('讨论和公告加载失败')
  } finally {
    if (version === loadVersion && groupId === activeGroupId.value) loading.value = false
  }
}

async function publish() {
  if (!content.value.trim()) return ElMessage.warning('请输入内容')
  if (activeTab.value === 'announcement' && !canAnnounce.value) return
  const groupId = activeGroupId.value
  const tab = activeTab.value
  const draft = content.value
  submitting.value = true
  try {
    if (tab === 'discussion') await createDiscussion(groupId, draft)
    else await createAnnouncement(groupId, draft)
    if (activeGroupId.value === groupId && activeTab.value === tab && content.value === draft) content.value = ''
    await loadPosts(groupId)
    ElMessage.success(tab === 'discussion' ? '讨论已发布' : '公告已发布')
  } catch (error: unknown) { ElMessage.error(apiErrorMessage(error, '发布失败')) }
  finally { submitting.value = false }
}

async function togglePin(post: CollaborationPostView) {
  try {
    await setPostPinned(post.id, !post.pinned)
    await loadPosts(activeGroupId.value)
  } catch (error: unknown) { ElMessage.error(apiErrorMessage(error, '操作失败')) }
}

async function remove(post: CollaborationPostView) {
  try {
    await ElMessageBox.confirm('删除后其他成员将无法查看，确定继续吗？', '删除协作内容', { type: 'warning' })
    await deletePost(post.id)
    await loadPosts(activeGroupId.value)
    ElMessage.success('内容已删除')
  } catch (error: unknown) {
    if (!isDialogDismissal(error)) ElMessage.error(apiErrorMessage(error, '删除失败'))
  }
}

watch(activeGroupId, groupId => {
  discussions.value = []
  announcements.value = []
  content.value = ''
  void loadPosts(groupId)
}, { flush: 'sync' })
watch(activeTab, () => { content.value = '' })
onMounted(initialize)
</script>

<template>
  <PageHeader
    title="讨论与公告"
    subtitle="集中记录小组讨论、决定和重要通知，按当前小组隔离展示"
  >
    <template #actions><GroupDraft v-if="activeGroup" :key="activeGroup.id" :group="activeGroup" discussion /></template>
    <template #badge>
      <span v-if="activeGroup" class="tt-pill tt-pill--brand">{{ activeGroup.name }}</span>
    </template>
  </PageHeader>

  <div v-if="!initializing && linkedGroupUnavailable" class="tt-alert-stack">
    <el-alert title="链接对应的小组已无法访问" type="warning" :closable="false" show-icon />
  </div>

  <div v-if="linkedItemId" class="tt-focus-bar">
    <span>当前正在查看定向定位的{{ activeTab === 'announcement' ? '公告' : '讨论' }}内容</span>
    <router-link :to="$route.path">返回完整列表</router-link>
  </div>

  <el-skeleton v-if="initializing" :rows="5" animated />
  <div v-else-if="groups.length === 0" class="tt-surface">
    <el-empty description="请先创建或加入小组" />
  </div>
  <template v-else>
    <div class="tt-filter-bar collaboration-tabs">
      <div class="tt-filter-pills" role="tablist" aria-label="讨论与公告切换">
        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'discussion'"
          class="tt-filter-pill"
          :class="{ 'is-active': activeTab === 'discussion' }"
          @click="activeTab = 'discussion'"
        >
          小组讨论 <small>{{ discussions.length }}</small>
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'announcement'"
          class="tt-filter-pill"
          :class="{ 'is-active': activeTab === 'announcement' }"
          @click="activeTab = 'announcement'"
        >
          重要公告 <small>{{ announcements.length }}</small>
        </button>
      </div>
    </div>

    <section v-if="activeTab === 'discussion' || canAnnounce" class="collaboration-editor">
      <el-input
        v-model="content"
        type="textarea"
        :rows="3"
        maxlength="2000"
        show-word-limit
        :placeholder="activeTab === 'discussion' ? '分享进展、问题或需要讨论的事项…' : '发布需要所有成员关注的公告…'"
        :aria-label="activeTab === 'discussion' ? '讨论内容' : '公告内容'"
      />
      <div class="collaboration-editor__foot">
        <span>{{ activeTab === 'announcement' ? '公告发布后会通知全部小组成员' : '小组成员均可参与讨论' }}</span>
        <el-button type="primary" :icon="Promotion" :loading="submitting" @click="publish">
          发布到 {{ activeGroup?.name }}
        </el-button>
      </div>
    </section>
    <div v-else class="tt-alert-stack">
      <el-alert type="info" :closable="false" show-icon title="你可以查看小组公告，但当前账号没有发布公告权限。" />
    </div>

    <el-skeleton v-if="loading" :rows="5" animated />
    <div v-else-if="visiblePosts.length === 0" class="tt-surface">
      <el-empty :description="focusedId ? '该内容不存在或已无法访问' : activeTab === 'discussion' ? '还没有讨论内容' : '还没有公告'" />
    </div>
    <section v-else class="collaboration-list">
      <article v-for="post in visiblePosts" :key="post.id" class="collaboration-post" :class="{ pinned: post.pinned }">
        <header>
          <div class="post-author">
            <span class="tt-avatar" :style="avatarStyle(post.createdBy)">
              {{ avatarInitial(post.authorName) }}
            </span>
            <div>
              <strong>
                <router-link :to="{ name: 'member-profile', params: { groupId: post.groupId, userId: post.createdBy } }">
                  {{ post.authorName }}
                </router-link>
              </strong>
              <span>{{ formatDateTime24(post.createdAt) }}</span>
            </div>
          </div>
          <span v-if="post.pinned" class="tt-pill tt-pill--warning">置顶</span>
        </header>
        <p>{{ post.content }}</p>
        <footer v-if="post.canPin || post.canDelete">
          <el-button v-if="post.canPin" size="small" text :icon="Top" @click="togglePin(post)">
            {{ post.pinned ? '取消置顶' : '置顶' }}
          </el-button>
          <el-button v-if="post.canDelete" size="small" text type="danger" :icon="Delete" @click="remove(post)">
            删除
          </el-button>
        </footer>
      </article>
    </section>
  </template>
</template>
