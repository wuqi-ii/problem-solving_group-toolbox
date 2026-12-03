<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import PageHeader from '@/components/PageHeader.vue'
import { listAuditLogs, type AuditLogView } from '@/api/audit'
import { formatDateTime24 } from '@/utils/ui'

const loading = ref(false)
const logs = ref<AuditLogView[]>([])

function operationName(item: AuditLogView) {
  const map: Record<string, string> = { POST: '新增/执行', PATCH: '修改', PUT: '更新', DELETE: '删除' }
  return map[item.method] ?? item.method
}

function targetName(path: string) {
  const rules: Array<[RegExp, string]> = [
    [/\/auth\//, '账号会话'], [/\/invitations/, '小组邀请码'], [/\/permissions/, '成员权限'],
    [/\/members/, '小组成员'], [/\/task-results/, '任务成果归档'], [/\/tasks\/.+\/reviews/, '任务审核'],
    [/\/tasks\/.+\/submissions/, '任务成果提交'], [/\/tasks/, '任务'], [/\/files/, '共享资料'],
    [/\/transfers|\/pickup/, '临时文件中转'], [/\/device-items/, '跨设备内容'],
    [/\/announcements/, '公告'], [/\/discussions|\/comments/, '讨论与留言'], [/\/notifications/, '通知'],
    [/\/groups/, '小组'],
  ]
  return rules.find(([pattern]) => pattern.test(path))?.[1] ?? '系统操作'
}

function displayIp(ip: string) {
  return /^(172\.|10\.|192\.168\.)/.test(ip) ? `${ip}（代理/内网）` : ip
}

async function load() {
  loading.value = true
  try { logs.value = await listAuditLogs() }
  catch { ElMessage.error('操作记录加载失败') }
  finally { loading.value = false }
}

onMounted(load)
</script>

<template>
  <PageHeader
    title="我的操作记录"
    subtitle="展示最近 100 条写操作，便于追溯与核对重要变更"
  >
    <template #badge>
      <span class="tt-pill">{{ logs.length }} 条</span>
    </template>
    <template #actions>
      <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
    </template>
  </PageHeader>

  <el-skeleton v-if="loading && !logs.length" :rows="6" animated />
  <div v-else-if="!logs.length" class="tt-surface">
    <el-empty description="暂无操作记录" />
  </div>
  <template v-else>
    <div class="file-table-wrap desktop-member-table">
      <el-table v-loading="loading" :data="logs" empty-text="暂无操作记录">
        <el-table-column label="时间" min-width="175">
          <template #default="scope">{{ formatDateTime24(scope.row.occurredAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="110">
          <template #default="scope">
            <el-tag size="small" effect="plain">{{ operationName(scope.row) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="业务对象" min-width="180">
          <template #default="scope">
            <span :title="scope.row.path" style="font-weight: 500">{{ targetName(scope.row.path) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="结果" width="95">
          <template #default="scope">
            <span class="tt-pill" :class="scope.row.responseStatus < 400 ? 'tt-pill--success' : 'tt-pill--danger'">
              {{ scope.row.responseStatus }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="来源 IP" min-width="190">
          <template #default="scope">
            <span class="muted">{{ displayIp(scope.row.clientIp) }}</span>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <div class="mobile-member-list">
      <article v-for="item in logs" :key="item.id" class="mobile-member-card">
        <div class="mobile-member-card__top">
          <strong style="font-size: 14px">{{ targetName(item.path) }}</strong>
          <span class="tt-pill" :class="item.responseStatus < 400 ? 'tt-pill--success' : 'tt-pill--danger'">
            {{ item.responseStatus }}
          </span>
        </div>
        <div style="display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-bottom: 6px">
          <el-tag size="small" effect="plain">{{ operationName(item) }}</el-tag>
          <span class="muted">{{ formatDateTime24(item.occurredAt) }}</span>
        </div>
        <div class="muted">来源：{{ displayIp(item.clientIp) }}</div>
      </article>
    </div>
  </template>
</template>
