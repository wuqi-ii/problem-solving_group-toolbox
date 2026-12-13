<script setup lang="ts">
import {
  Bell,
  Briefcase,
  ChatLineRound,
  Collection,
  DataBoard,
  DocumentChecked,
  FolderOpened,
  MagicStick,
  Menu as MenuIcon,
  Promotion,
  Search,
  SwitchButton,
} from '@element-plus/icons-vue'
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { RouterLink, RouterView, useRoute, useRouter } from 'vue-router'
import { logout } from '@/api/auth'
import { unreadCount } from '@/api/notifications'
import { listGroups, type GroupView } from '@/api/groups'
import { useSessionStore } from '@/stores/session'
import { avatarInitial, avatarStyle } from '@/utils/ui'

const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const unread = ref(0)
const groups = ref<GroupView[]>([])
const mobileMenuVisible = ref(false)

const activeGroupId = computed({
  get: () => route.name === 'groups' ? '' : session.activeGroupId ?? '',
  set: (value: string) => {
    session.switchGroup(value || null)
    if (value && route.path.startsWith('/groups')) {
      void router.push({ name: 'group-detail', params: { groupId: value } })
    }
  },
})

const isGroupScopedPage = computed(() => route.name === 'group-detail' || ['/tasks', '/files', '/collaboration'].includes(route.path))

type NavItem = {
  path: string
  label: string
  icon: typeof DataBoard
  badge?: boolean
  tag?: string
}

const navGroups: Array<{ label: string; items: NavItem[] }> = [
  {
    label: '工作空间',
    items: [
      { path: '/', label: '个人工作台', icon: DataBoard },
    ],
  },
  {
    label: '小组协作',
    items: [
      { path: '/tasks', label: '任务与成果', icon: Briefcase },
      { path: '/files', label: '共享资料库', icon: FolderOpened },
      { path: '/collaboration', label: '讨论与公告', icon: ChatLineRound },
      { path: '/groups', label: '小组与成员', icon: Collection },
    ],
  },
  {
    label: '效率工具',
    items: [
      { path: '/transfer', label: '临时文件中转', icon: Promotion },
      { path: '/notifications', label: '通知中心', icon: Bell, badge: true },
      { path: '/search', label: '统一搜索', icon: Search },
    ],
  },
  {
    label: '系统与安全',
    items: [
      { path: '/audit', label: '操作记录', icon: DocumentChecked },
      { path: '/agent', label: 'AI 协作助手', icon: MagicStick, tag: '预留' },
    ],
  },
]

function isNavActive(path: string) {
  if (path === '/') return route.path === '/'
  return route.path === path || route.path.startsWith(`${path}/`)
}

async function refreshUnread() {
  try {
    unread.value = await unreadCount()
  } catch {
    /* 页面仍可正常使用 */
  }
}

async function refreshGroups() {
  try {
    groups.value = await listGroups()
    if (!groups.value.some(group => group.id === session.activeGroupId)) {
      session.switchGroup(groups.value[0]?.id ?? null)
    }
  } catch {
    /* 子页面会显示具体错误 */
  }
}

onMounted(() => {
  refreshUnread()
  refreshGroups()
  window.addEventListener('notifications-changed', refreshUnread)
  window.addEventListener('groups-changed', refreshGroups)
})

onBeforeUnmount(() => {
  window.removeEventListener('notifications-changed', refreshUnread)
  window.removeEventListener('groups-changed', refreshGroups)
})

async function signOut() {
  try {
    await logout()
  } catch {
    /* 本地令牌仍需清除 */
  }
  session.clearAuth()
  await router.replace('/login')
}
</script>

<template>
  <div class="app-shell">
    <aside class="sidebar" aria-label="主导航">
      <div class="brand">
        <div class="brand-mark">协</div>
        <div class="brand-text">
          <strong>小组协作工具箱</strong>
          <span>Team Workspace</span>
        </div>
      </div>

      <button type="button" class="sidebar-search-btn" aria-label="前往统一搜索" @click="router.push('/search')">
        <span><el-icon><Search /></el-icon>搜索任务、资料…</span>
        <kbd>搜索</kbd>
      </button>

      <nav class="nav-sections">
        <div v-for="section in navGroups" :key="section.label" class="nav-group">
          <div class="nav-group-label">{{ section.label }}</div>
          <RouterLink
            v-for="item in section.items"
            :key="item.path"
            :to="item.path"
            class="nav-link"
            :class="{ 'is-active': isNavActive(item.path) }"
            :title="item.label"
          >
            <el-icon><component :is="item.icon" /></el-icon>
            <span class="nav-link__text">{{ item.label }}</span>
            <span v-if="item.badge && unread" class="nav-badge">{{ unread > 99 ? '99+' : unread }}</span>
            <span v-if="item.tag" class="nav-tag-muted">{{ item.tag }}</span>
          </RouterLink>
        </div>
      </nav>

      <div v-if="session.user" class="sidebar-account">
        <div class="tt-avatar" :style="avatarStyle(session.user.id)">
          {{ avatarInitial(session.user.nickname) }}
        </div>
        <div class="sidebar-account__info" :title="`${session.user.nickname}（${session.user.account}）`">
          <strong>{{ session.user.nickname }}</strong>
          <span>@{{ session.user.account }}</span>
        </div>
        <button type="button" class="topbar-icon-btn" title="退出登录" aria-label="退出登录" @click="signOut">
          <el-icon><SwitchButton /></el-icon>
        </button>
      </div>
    </aside>

    <div class="main-shell">
      <header class="topbar">
        <div class="topbar-left">
          <el-button
            class="mobile-menu-button"
            text
            :icon="MenuIcon"
            aria-label="打开导航菜单"
            @click="mobileMenuVisible = true"
          />
          <h1 class="topbar-title">{{ route.meta.title }}</h1>
          <span v-if="isGroupScopedPage" class="tt-pill tt-pill--brand">按当前小组显示</span>
          <span v-else class="tt-pill">全局视图</span>
        </div>

        <div class="topbar-right">
          <div class="group-switcher">
            <span class="group-switcher__label">当前小组</span>
            <el-select
              v-model="activeGroupId"
              size="small"
              :placeholder="groups.length ? '选择小组查看详情' : '暂无小组'"
              aria-label="切换当前小组"
              :disabled="groups.length === 0"
            >
              <el-option v-for="group in groups" :key="group.id" :label="group.name" :value="group.id" />
            </el-select>
          </div>

          <button type="button" class="topbar-icon-btn" aria-label="统一搜索" title="统一搜索" @click="router.push('/search')">
            <el-icon><Search /></el-icon>
          </button>

          <button type="button" class="topbar-icon-btn" aria-label="通知中心" title="通知中心" @click="router.push('/notifications')">
            <el-icon><Bell /></el-icon>
            <span v-if="unread" class="topbar-icon-dot" />
          </button>

          <div v-if="session.user" class="topbar-user-chip" :title="`${session.user.nickname}（${session.user.account}）`">
            <div class="tt-avatar tt-avatar--sm" :style="avatarStyle(session.user.id)">
              {{ avatarInitial(session.user.nickname) }}
            </div>
            <span>{{ session.user.nickname }}（{{ session.user.account }}）</span>
          </div>

          <el-button class="topbar-logout-desktop" text size="small" @click="signOut">退出</el-button>
        </div>
      </header>

      <main class="content">
        <RouterView :key="route.path" />
      </main>
    </div>

    <el-drawer
      v-model="mobileMenuVisible"
      direction="ltr"
      size="268px"
      :with-header="false"
      class="mobile-nav-drawer"
    >
      <div class="brand">
        <div class="brand-mark">协</div>
        <div class="brand-text" style="display: block">
          <strong>小组协作工具箱</strong>
          <span>Team Workspace</span>
        </div>
      </div>

      <nav class="nav-sections" @click="mobileMenuVisible = false">
        <div v-for="section in navGroups" :key="section.label" class="nav-group">
          <div class="nav-group-label" style="display: block">{{ section.label }}</div>
          <RouterLink
            v-for="item in section.items"
            :key="item.path"
            :to="item.path"
            class="nav-link"
            style="justify-content: flex-start; padding: 9px 10px"
            :class="{ 'is-active': isNavActive(item.path) }"
          >
            <el-icon><component :is="item.icon" /></el-icon>
            <span class="nav-link__text" style="display: inline">{{ item.label }}</span>
            <span v-if="item.badge && unread" class="nav-badge" style="display: inline-flex">{{ unread > 99 ? '99+' : unread }}</span>
            <span v-if="item.tag" class="nav-tag-muted" style="display: inline">{{ item.tag }}</span>
          </RouterLink>
        </div>
      </nav>

      <div v-if="session.user" class="sidebar-account" style="flex-direction: row; padding: 12px 14px">
        <div class="tt-avatar" :style="avatarStyle(session.user.id)">
          {{ avatarInitial(session.user.nickname) }}
        </div>
        <div class="sidebar-account__info" style="display: block">
          <strong>{{ session.user.nickname }}</strong>
          <span>@{{ session.user.account }}</span>
        </div>
        <el-button text type="danger" size="small" @click="signOut">退出</el-button>
      </div>
    </el-drawer>
  </div>
</template>
